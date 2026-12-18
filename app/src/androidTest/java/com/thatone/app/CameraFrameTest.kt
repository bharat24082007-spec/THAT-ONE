package com.thatone.app

import android.graphics.Rect
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.opencv.android.OpenCVLoader

@RunWith(AndroidJUnit4::class)
class CameraFrameTest {
    @Test fun cameraCropHonorsPaddingOffsetAndRotationWithEitherBufferType() {
        assertTrue(OpenCVLoader.initLocal())
        // Four RGBA pixels with four padding bytes per row, plus a nonzero plane offset.
        val rowStride = 20
        val prefix = 3
        val rgba = ByteArray(prefix + 3 * rowStride) { -1 }
        for (row in 0 until 3) for (col in 0 until 4) {
            val start = prefix + row * rowStride + col * 4
            for (channel in 0 until 3) rgba[start + channel] = (row * 20 + col * 3).toByte()
        }
        CameraFrame().use { reader ->
            for (buffer in listOf(ByteBuffer.wrap(rgba), ByteBuffer.allocateDirect(rgba.size).apply { put(rgba) })) {
                buffer.position(prefix)
                val mat = reader.gray(buffer, rowStride, 4, Rect(1, 0, 3, 3), 90)
                val values = ByteArray(6).also { mat.get(0, 0, it) }
                assertEquals(2, mat.rows())
                assertEquals(3, mat.cols())
                assertArrayEquals(byteArrayOf(43, 23, 3, 46, 26, 6), values)
                assertEquals(prefix, buffer.position())
            }
        }
    }

    @Test fun measureDirectAndPackedConversionOnTheSamePortraitCrop() {
        assertTrue(OpenCVLoader.initLocal())
        val width = 1280
        val height = 960
        val size = width * height * 4
        val direct = ByteBuffer.allocateDirect(size)
        val packed = ByteBuffer.allocate(size)
        val crop = Rect(0, 160, width, 800)
        CameraFrame().use { reader ->
            repeat(12) {
                reader.gray(direct, width * 4, 4, crop, 90)
                reader.gray(packed, width * 4, 4, crop, 90)
            }
            val times = List(2) { ArrayList<Long>(60) }
            val buffers = listOf(direct, packed)
            repeat(60) { index ->
                for (offset in 0..1) {
                    val buffer = (index + offset) % 2
                    val start = System.nanoTime()
                    reader.gray(buffers[buffer], width * 4, 4, crop, 90)
                    times[buffer].add((System.nanoTime() - start) / 1_000)
                }
            }
            for ((index, samples) in times.withIndex()) {
                val ordered = samples.sorted()
                val path = if (index == 0) "direct" else "packed"
                Log.i("ThatOneConvert", "$path,${ordered.size},${ordered[29]},${ordered[56]}")
            }
        }
    }
}
