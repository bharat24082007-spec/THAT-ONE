package com.thatone.app

import android.graphics.Rect
import java.nio.ByteBuffer
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc

/** Converts a cropped CameraX RGBA plane on the camera worker. */
internal class CameraFrame : AutoCloseable {
    private val gray = Mat()
    private val rotated = Mat()
    private val packed = Mat()
    private var bytes = ByteArray(0)

    fun gray(plane: ByteBuffer, rowStride: Int, pixelStride: Int, crop: Rect, rotation: Int): Mat {
        require(pixelStride == 4 && crop.left >= 0 && crop.top >= 0 && crop.width() > 0 && crop.height() > 0)
        val width = crop.width()
        val height = crop.height()
        val rowBytes = width * pixelStride
        val start = plane.position() + crop.top * rowStride + crop.left * pixelStride
        val end = start + (height - 1) * rowStride + rowBytes
        require(crop.right * pixelStride <= rowStride && end <= plane.limit())
        val rows = plane.duplicate()
        if (plane.isDirect) {
            rows.position(start).limit(end)
            // This header borrows the camera plane only during conversion. The returned Mat owns its pixels.
            val rgba = Mat(height, width, CvType.CV_8UC4, rows.slice(), rowStride.toLong())
            try {
                Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
            } finally {
                rgba.release()
            }
        } else {
            if (bytes.size != height * rowBytes) bytes = ByteArray(height * rowBytes)
            repeat(height) { row ->
                rows.position(start + row * rowStride)
                rows.get(bytes, row * rowBytes, rowBytes)
            }
            packed.create(height, width, CvType.CV_8UC4)
            packed.put(0, 0, bytes)
            Imgproc.cvtColor(packed, gray, Imgproc.COLOR_RGBA2GRAY)
        }
        val turn = when (rotation) {
            0 -> return gray
            90 -> Core.ROTATE_90_CLOCKWISE
            180 -> Core.ROTATE_180
            270 -> Core.ROTATE_90_COUNTERCLOCKWISE
            else -> error("Unsupported camera rotation")
        }
        Core.rotate(gray, rotated, turn)
        return rotated
    }

    override fun close() {
        gray.release()
        rotated.release()
        packed.release()
    }
}
