package com.thatone.vision

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.min
import kotlin.math.roundToInt

enum class ReferenceIssue { Edge, Dark, Glare, Blur, Texture }

/** Heuristics on the selected neighborhood, measured at the matcher's approximate scale. */
fun assessReference(bitmap: Bitmap, point: UnitPoint): ReferenceIssue? {
    require(point.inBounds())
    val color = Mat()
    val gray = Mat()
    val scaled = Mat()
    try {
        Utils.bitmapToMat(bitmap, color)
        Imgproc.cvtColor(color, gray, Imgproc.COLOR_RGBA2GRAY)
        val scale = min(1.0, 768.0 / maxOf(gray.cols(), gray.rows()))
        Imgproc.resize(gray, scaled, Size(), scale, scale, Imgproc.INTER_AREA)
        val issue = assessNeighborhood(scaled, point)
        if (issue != null) return issue
        return Relocator(LIVE_MATCHER).use { if (it.prepare(scaled, point)) null else ReferenceIssue.Texture }
    } finally {
        scaled.release()
        gray.release()
        color.release()
    }
}

internal fun assessNeighborhood(gray: Mat, point: UnitPoint): ReferenceIssue? {
    val shortEdge = min(gray.rows(), gray.cols())
    val patchRadius = shortEdge * 0.06
    val x = point.x * gray.cols()
    val y = point.y * gray.rows()
    if (patchRadius < 8 || x - patchRadius < 0 || y - patchRadius < 0 ||
        x + patchRadius >= gray.cols() - 1 || y + patchRadius >= gray.rows() - 1
    ) return ReferenceIssue.Edge

    val radius = (shortEdge * 0.12).roundToInt()
    val roi = gray.submat(
        maxOf(0, y.toInt() - radius), min(gray.rows(), y.toInt() + radius + 1),
        maxOf(0, x.toInt() - radius), min(gray.cols(), x.toInt() + radius + 1),
    )
    try {
        val width = roi.cols()
        val height = roi.rows()
        val bytes = ByteArray(width * height)
        roi.get(0, 0, bytes)
        fun level(index: Int) = bytes[index].toInt() and 255
        val count = bytes.size
        val mean = bytes.indices.sumOf(::level).toDouble() / count
        if (mean < 36) return ReferenceIssue.Dark
        val nearWhite = bytes.indices.count { level(it) >= 251 }
        if (nearWhite > count * 0.48 && mean > 185) return ReferenceIssue.Glare
        val contrast = bytes.indices.sumOf {
            val centered = level(it) - mean
            centered * centered
        } / count
        if (contrast < 110) return ReferenceIssue.Texture

        var energy = 0.0
        for (row in 1 until height - 1) {
            for (column in 1 until width - 1) {
                val i = row * width + column
                val laplacian = 4 * level(i) - level(i - 1) - level(i + 1) - level(i - width) - level(i + width)
                energy += laplacian * laplacian
            }
        }
        return if (energy / ((height - 2) * (width - 2)) < 28) ReferenceIssue.Blur else null
    } finally {
        roi.release()
    }
}
