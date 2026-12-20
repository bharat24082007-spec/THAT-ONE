package com.thatone.app

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.thatone.vision.UnitPoint
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProductFlowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun referenceIsAccessibleAndRestoresThroughRotationBackgroundAndDeletion() {
        val context = instrumentation.targetContext
        val store = ReferenceStore(context)
        val shares = ShareStore(context)
        val priorReference = store.read()
        val priorShare = shares.read()
        val point = UnitPoint(.42, .58)
        val bitmap = Bitmap.createBitmap(320, 480, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.BLUE)
        try {
            shares.write(null)
            store.write(SavedReference(UUID.randomUUID(), bitmap, point))
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                val heading = waitFor { it.text?.toString() == "Point selected" }
                if (Build.VERSION.SDK_INT >= 28) assertTrue(heading.isHeading)
                assertPhoto()
                val find = waitFor { it.text?.toString() == "Find point" }
                val control = clickable(find)
                val bounds = Rect().apply { control.getBoundsInScreen(this) }
                assertTrue("Find point has a 48 dp touch target", bounds.height() >= 48 * context.resources.displayMetrics.density)

                scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
                val deadline = SystemClock.uptimeMillis() + 10_000
                do {
                    var landscape = false
                    scenario.onActivity { landscape = it.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
                    if (landscape) break
                    check(SystemClock.uptimeMillis() < deadline) { "Landscape configuration did not arrive" }
                    SystemClock.sleep(100)
                } while (true)
                scenario.moveToState(Lifecycle.State.CREATED)
                scenario.moveToState(Lifecycle.State.RESUMED)
                scenario.recreate()
                assertPhoto()
                val saved = checkNotNull(store.read())
                assertEquals(point, saved.selection)
                saved.bitmap.recycle()

                if (Build.VERSION.SDK_INT >= 30) {
                    movePointRight(waitFor { it.stateDescription?.toString() == "Point 42 percent from left, 58 percent from top" })
                    waitFor { it.text?.toString() == "Use more even light and take another photo." }
                    val rejected = waitFor { it.stateDescription?.toString() == "Attempted point 46 percent from left, 58 percent from top" }
                    movePointRight(rejected)
                    waitFor { it.stateDescription?.toString() == "Attempted point 50 percent from left, 58 percent from top" }
                }

                click("Delete photo")
                waitFor { it.text?.toString() == "Delete saved photo?" }
                click("Delete")
                waitFor { it.text?.toString() == "Show me exactly where." }
                assertNull(store.read())
            }
        } finally {
            bitmap.recycle()
            if (priorReference == null) store.delete() else {
                store.write(priorReference)
                priorReference.bitmap.recycle()
            }
            shares.write(priorShare)
        }
    }

    private fun assertPhoto() {
        val photo = waitFor { it.contentDescription?.startsWith("Reference photo") == true }
        if (Build.VERSION.SDK_INT >= 30) {
            assertEquals("Point 42 percent from left, 58 percent from top", photo.stateDescription?.toString())
        }
        assertTrue(photo.actionList.any { it.label?.toString() == "Select center" })
        for (direction in listOf("left", "right", "up", "down")) {
            assertTrue(photo.actionList.any { it.label?.toString() == "Move point " + direction })
        }
    }

    private fun movePointRight(photo: AccessibilityNodeInfo) {
        val action = photo.actionList.single { it.label?.toString() == "Move point right" }
        assertTrue(photo.performAction(action.id))
    }

    private fun click(text: String) {
        assertTrue(clickable(waitFor { it.text?.toString() == text }).performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun clickable(node: AccessibilityNodeInfo): AccessibilityNodeInfo =
        generateSequence(node) { it.parent }.first { it.isClickable }

    private fun waitFor(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
        fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (predicate(node)) return node
            for (index in 0 until node.childCount) {
                val child = node.getChild(index) ?: continue
                find(child)?.let { return it }
            }
            return null
        }
        val deadline = SystemClock.uptimeMillis() + 8_000
        while (SystemClock.uptimeMillis() < deadline) {
            instrumentation.uiAutomation.rootInActiveWindow?.let { find(it) }?.let { return it }
            SystemClock.sleep(100)
        }
        error("Expected accessibility node was missing")
    }
}
