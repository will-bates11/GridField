package org.gridfield.app

import android.os.Looper
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.gridfield.app.map.DrawTool
import org.gridfield.app.map.MissionOverlay
import org.junit.Test
import org.junit.runner.RunWith
import org.osmdroid.views.MapView
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * Starts the real activity so that a library or framework change that breaks
 * startup fails here. Rendering and gestures still need a device.
 */
@RunWith(RobolectricTestRunner::class)
class MainActivityTest {
    private fun <T> find(root: android.view.View, type: Class<T>): List<T> = buildList {
        if (type.isInstance(root)) add(type.cast(root)!!)
        if (root is android.view.ViewGroup) for (i in 0 until root.childCount) addAll(find(root.getChildAt(i), type))
    }

    @Test
    fun startsResumesAndShutsDown() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(Lifecycle.State.RESUMED, activity.lifecycle.currentState)

        val content = activity.findViewById<android.view.View>(android.R.id.content)
        assertEquals(1, find(content, MapView::class.java).size)
        assertNotNull(activity.findViewById<EditText>(R.id.mgrs_search))
        val labels = find(content, TextView::class.java).map { it.text.toString() }
        assertTrue(labels.containsAll(listOf("GridField", "Points", "Layers", "Go", "3D", "CENTER", "GPS")))
        // No location permission has been granted in a fresh install.
        assertTrue("Enable location" in labels)

        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(Lifecycle.State.DESTROYED, activity.lifecycle.currentState)
    }

    @Test
    fun invalidSearchShowsAnErrorAndValidSearchClearsIt() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val content = activity.findViewById<android.view.View>(android.R.id.content)
        val search = activity.findViewById<EditText>(R.id.mgrs_search)
        val go = find(content, TextView::class.java).first { it.text.toString() == "Go" }
        fun error() = find(content, TextView::class.java).firstOrNull {
            it.isShown && it.text.startsWith("Enter a valid MGRS reference")
        }

        search.setText("not a grid")
        go.performClick()
        assertNotNull(error())

        search.setText("31u dq 48251 11932")
        go.performClick()
        assertEquals(null, error())
        assertEquals("31U DQ 48251 11932", search.text.toString())
        controller.pause().stop().destroy()
    }

    @Test
    fun missionToolbarExpandsAndSelectsADrawingTool() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val content = activity.findViewById<android.view.View>(android.R.id.content)
        fun button(description: String) = find(content, ImageButton::class.java)
            .first { it.contentDescription == description }
        fun shown(text: String) = find(content, TextView::class.java).any { it.isShown && it.text.startsWith(text) }
        val overlay = find(content, MapView::class.java).single().overlays.filterIsInstance<MissionOverlay>().single()

        assertEquals(android.view.View.GONE, button("Draw a line").visibility)
        button("Mission drawing tools").performClick()
        val tools = listOf("Place a military symbol", "Draw a line", "Draw an arrow", "Draw an area",
            "Add a text label", "Delete the selected item", "Missions and layer visibility")
        tools.forEach { assertEquals(it, android.view.View.VISIBLE, button(it).visibility) }
        // Touch targets are at least 44dp.
        val minimum = (44 * activity.resources.displayMetrics.density).toInt()
        tools.forEach { assertTrue(it, button(it).layoutParams.width >= minimum && button(it).layoutParams.height >= minimum) }

        button("Draw a line").performClick()
        assertEquals(DrawTool.LINE, overlay.tool)
        assertTrue(shown("Line: tap the map to add points."))
        button("Draw a line").performClick()
        assertEquals(DrawTool.NONE, overlay.tool)

        button("Draw an area").performClick()
        button("Hide mission drawing tools").performClick()
        assertEquals(DrawTool.NONE, overlay.tool)
        assertEquals(android.view.View.GONE, button("Draw a line").visibility)
        controller.pause().stop().destroy()
    }
}
