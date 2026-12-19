package org.gridfield.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal enum class WaypointSymbol(val title: String) {
    PIN("Waypoint"),
    TRAILHEAD("Trailhead"),
    CAMP("Camp"),
    SHELTER("Shelter"),
    WATER("Water"),
    HAZARD("Hazard"),
    FIRST_AID("First aid"),
    PARKING("Parking"),
    VIEWPOINT("Viewpoint");

    companion object {
        fun read(name: String) = entries.firstOrNull { it.name == name } ?: PIN
    }
}

internal data class Waypoint(
    val id: String,
    val point: Coordinate,
    val title: String,
    val notes: String,
    val symbol: WaypointSymbol
)

internal class WaypointRepository(private val context: Context) {
    private val store = object : SQLiteOpenHelper(context, "waypoints.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """CREATE TABLE waypoints (
                    id TEXT NOT NULL UNIQUE,
                    latitude REAL NOT NULL,
                    longitude REAL NOT NULL,
                    title TEXT NOT NULL,
                    notes TEXT NOT NULL,
                    symbol TEXT NOT NULL
                )""".trimIndent()
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            error("Unsupported waypoint database version: $oldVersion → $newVersion")
        }
    }

    suspend fun list(): List<Waypoint> = withContext(Dispatchers.IO) {
        store.readableDatabase.rawQuery(
            "SELECT id, latitude, longitude, title, notes, symbol FROM waypoints ORDER BY rowid DESC",
            null
        ).use { rows ->
            buildList {
                while (rows.moveToNext()) {
                    add(Waypoint(rows.getString(0), Coordinate(rows.getDouble(1), rows.getDouble(2)),
                        rows.getString(3), rows.getString(4), WaypointSymbol.read(rows.getString(5))))
                }
            }
        }
    }

    suspend fun save(id: String?, point: Coordinate, title: String, notes: String, symbol: WaypointSymbol): Unit =
        withContext(Dispatchers.IO) {
            val values = ContentValues().apply {
                put("latitude", point.lat)
                put("longitude", point.lon)
                put("title", title.trim().take(80).ifBlank { symbol.title })
                put("notes", notes.trim().take(1000))
                put("symbol", symbol.name)
            }
            val db = store.writableDatabase
            if (id == null) {
                values.put("id", UUID.randomUUID().toString())
                db.insertOrThrow("waypoints", null, values)
            } else {
                check(db.update("waypoints", values, "id = ?", arrayOf(id)) == 1) { "Waypoint is missing." }
            }
        }

    /** Adds waypoints from a mission package, skipping any whose id is already stored. */
    suspend fun restore(waypoints: List<Waypoint>): Int = withContext(Dispatchers.IO) {
        val db = store.writableDatabase
        var added = 0
        db.beginTransaction()
        try {
            waypoints.forEach { waypoint ->
                val values = ContentValues().apply {
                    put("id", waypoint.id)
                    put("latitude", waypoint.point.lat)
                    put("longitude", waypoint.point.lon)
                    put("title", waypoint.title.trim().take(80).ifBlank { waypoint.symbol.title })
                    put("notes", waypoint.notes.trim().take(1000))
                    put("symbol", waypoint.symbol.name)
                }
                if (db.insertWithOnConflict("waypoints", null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1L) added++
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        added
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        store.writableDatabase.delete("waypoints", "id = ?", arrayOf(id))
    }

    suspend fun export(uri: Uri, waypoints: List<Waypoint>) = withContext(Dispatchers.IO) {
        val features = JSONArray()
        waypoints.forEach { waypoint ->
            val geometry = JSONObject().put("type", "Point")
                .put("coordinates", JSONArray().put(waypoint.point.lon).put(waypoint.point.lat))
            val properties = JSONObject().put("name", waypoint.title)
                .put("notes", waypoint.notes)
                .put("symbol", waypoint.symbol.name)
            features.put(JSONObject().put("type", "Feature").put("id", waypoint.id)
                .put("geometry", geometry).put("properties", properties))
        }
        val document = JSONObject().put("type", "FeatureCollection").put("features", features)
        val output = context.contentResolver.openOutputStream(uri, "wt") ?: error("Unable to open the export file.")
        output.bufferedWriter(Charsets.UTF_8).use { writer ->
            writer.write(document.toString(2))
            writer.newLine()
        }
    }

    fun close() = store.close()
}
