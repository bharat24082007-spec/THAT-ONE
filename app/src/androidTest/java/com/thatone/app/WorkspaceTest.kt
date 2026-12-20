package com.thatone.app

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.thatone.vision.UnitPoint
import java.io.File
import java.util.UUID
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkspaceTest {
    @Test fun launchesHomeAndRequiresAReferenceBeforeLocating() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = ReferenceStore(context)
        val shares = ShareStore(context)
        val priorReference = store.read()
        val priorShare = shares.read()
        try {
            store.delete()
            shares.write(null)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    assertTrue(activity.window.decorView.isShown)
                    val model = ViewModelProvider(activity)[ReferenceModel::class.java]
                    model.openCamera(Page.Locate)
                    assertEquals(Page.Home, model.workspace.value.page)
                }
            }
        } finally {
            if (priorReference != null) {
                store.write(priorReference)
                priorReference.bitmap.recycle()
            }
            shares.write(priorShare)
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

    @Test fun importsAllEightJpegExifOrientations() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("exif-", ".jpg", context.cacheDir)
        val source = Bitmap.createBitmap(80, 64, Bitmap.Config.ARGB_8888)
        val colors = intArrayOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW)
        try {
            for (y in 0 until source.height) for (x in 0 until source.width) {
                source.setPixel(x, y, colors[y / 32 * 2 + x / 40])
            }
            val corners = listOf(
                listOf(0, 1, 2, 3), listOf(1, 0, 3, 2), listOf(3, 2, 1, 0), listOf(2, 3, 0, 1),
                listOf(0, 2, 1, 3), listOf(2, 0, 3, 1), listOf(3, 1, 2, 0), listOf(1, 3, 0, 2),
            )
            corners.forEachIndexed { index, expected ->
                file.outputStream().use { source.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                ExifInterface(file).apply {
                    setAttribute(ExifInterface.TAG_ORIENTATION, (index + 1).toString())
                    saveAttributes()
                }
                val bitmap = decodeImportedReference(file::inputStream)
                try {
                    assertEquals(if (index < 4) 80 else 64, bitmap.width)
                    for ((corner, colorIndex) in expected.withIndex()) {
                        val pixel = bitmap.getPixel(bitmap.width * (1 + 2 * (corner % 2)) / 4,
                            bitmap.height * (1 + 2 * (corner / 2)) / 4)
                        val color = colors[colorIndex]
                        assertTrue("EXIF ${index + 1}, corner $corner",
                            kotlin.math.abs(Color.red(pixel) - Color.red(color)) < 10 &&
                                kotlin.math.abs(Color.green(pixel) - Color.green(color)) < 10 &&
                                kotlin.math.abs(Color.blue(pixel) - Color.blue(color)) < 10)
                    }
                } finally {
                    bitmap.recycle()
                }
            }
        } finally {
            source.recycle()
            file.delete()
        }
    }

    @Test fun captureCropsInBufferCoordinatesBeforeRotating() {
        val source = Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888)
        source.setPixel(7, 9, Color.GREEN)
        val output = ByteArrayOutputStream()
        source.compress(Bitmap.CompressFormat.PNG, 100, output)
        source.recycle()
        val bitmap = decodeReference({ ByteArrayInputStream(output.toByteArray()) }, 90,
            crop = Rect(5, 4, 25, 14), bufferWidth = 40, bufferHeight = 30)
        try {
            assertEquals(10, bitmap.width)
            assertEquals(20, bitmap.height)
            assertEquals(Color.GREEN, bitmap.getPixel(4, 2))
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun mapsSensorCoordinatesIntoPortraitAndLandscapePreviews() {
        val frame = FrameGeometry(90, Rect(80, 60, 480, 460),
            Matrix().apply { setScale(0.5f, 0.5f) })
        val rotatedPreview = Matrix().apply {
            setValues(floatArrayOf(0f, -0.25f, 230f, 0.5f, 0f, -80f, 0f, 0f, 1f))
        }
        val landscapePreview = Matrix().apply { setTranslate(-160f, -120f) }
        val point = UnitPoint(0.7, 0.3)
        val portrait = checkNotNull(frame.toPreviewPoint(point, rotatedPreview, 200, 400))
        assertEquals(0.7, portrait.x, 1e-6)
        assertEquals(0.3, portrait.y, 1e-6)
        val landscape = checkNotNull(frame.toPreviewPoint(point, landscapePreview, 800, 800))
        assertEquals(0.3, landscape.x, 1e-6)
        assertEquals(0.3, landscape.y, 1e-6)
        val offscreen = Matrix().apply { setTranslate(900f, 0f) }
        assertNull(frame.toPreviewPoint(point, offscreen, 800, 800))
    }

    @Test fun aNewStoreRestoresTheReferenceIdAndPointUntilDeleted() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(base.cacheDir, UUID.randomUUID().toString()).apply { check(mkdir()) }
        val context = object : ContextWrapper(base) {
            override fun getNoBackupFilesDir(): File = directory
        }
        val store = ReferenceStore(context)
        val bitmap = Bitmap.createBitmap(24, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        try {
            val id = UUID.randomUUID()
            val point = UnitPoint(0.375, 0.8125)
            store.write(SavedReference(id, bitmap))
            store.write(SavedReference(id, bitmap, point))
            val restored = checkNotNull(ReferenceStore(context).read())
            assertEquals(id, restored.id)
            assertEquals(point, restored.selection)
            assertEquals(Color.BLUE, restored.bitmap.getPixel(0, 0))
            restored.bitmap.recycle()
            store.delete()
            assertNull(ReferenceStore(context).read())
        } finally {
            bitmap.recycle()
            store.delete()
            directory.delete()
        }
    }

    @Test fun pendingRevocationSurvivesTheSenderProcess() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(base.cacheDir, UUID.randomUUID().toString()).apply { check(mkdir()) }
        val context = object : ContextWrapper(base) {
            override fun getNoBackupFilesDir(): File = directory
        }
        val store = ShareStore(context)
        val original = ShareSession.create(UUID.randomUUID(), "fixture-setup-key")
        try {
            store.write(original)
            assertEquals(original, ShareStore(context).read())
            val revoked = original.copy(revoking = true, link = null)
            store.write(revoked)
            assertEquals(revoked, ShareStore(context).read())
            store.write(null)
            assertNull(ShareStore(context).read())
        } finally {
            store.write(null)
            directory.delete()
        }
    }
}
