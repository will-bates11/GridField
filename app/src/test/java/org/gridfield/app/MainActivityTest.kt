package org.gridfield.app

import android.os.Looper
import android.widget.EditText
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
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
}