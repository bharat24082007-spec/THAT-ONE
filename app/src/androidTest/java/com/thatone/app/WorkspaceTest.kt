package com.thatone.app

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.lifecycle.ViewModelProvider
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkspaceTest {
    @Test fun launchesHomeAndRequiresAReferenceBeforeLocating() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertTrue(activity.window.decorView.isShown)
                val model = ViewModelProvider(activity)[ReferenceModel::class.java]
                assertEquals(Workspace(), model.workspace.value)
                model.openCamera(Page.Locate)
                assertEquals(Page.Home, model.workspace.value.page)
            }
        }
    }

    @Test fun referenceDecodeAppliesOrientation() {
        val source = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.RED)
        source.setPixel(6, 4, Color.GREEN)
        val output = ByteArrayOutputStream()
        source.compress(Bitmap.CompressFormat.PNG, 100, output)
        source.recycle()
        val rotated = decodeReference({ ByteArrayInputStream(output.toByteArray()) }, 90)
        try {
            assertEquals(20, rotated.width)
            assertEquals(40, rotated.height)
            assertEquals(Color.GREEN, rotated.getPixel(15, 6))
        } finally {
            rotated.recycle()
        }
    }
}
