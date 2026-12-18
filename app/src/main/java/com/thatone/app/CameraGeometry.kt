package com.thatone.app

import android.graphics.Matrix
import android.graphics.Rect
import com.thatone.vision.UnitPoint

/** The analyzer snapshots buffer geometry before closing its ImageProxy. */
internal data class FrameGeometry(
    val rotation: Int,
    val crop: Rect,
    val sensorToBuffer: Matrix,
) {
    fun toPreviewPoint(upright: UnitPoint, sensorToView: Matrix, viewWidth: Int, viewHeight: Int): UnitPoint? {
        if (!upright.inBounds()) return null
        val raw = rawPoint(upright, rotation)
        val xy = floatArrayOf(
            (crop.left + raw.x * crop.width()).toFloat(),
            (crop.top + raw.y * crop.height()).toFloat(),
        )
        val bufferToSensor = Matrix()
        if (!sensorToBuffer.invert(bufferToSensor) || viewWidth <= 0 || viewHeight <= 0) return null
        bufferToSensor.mapPoints(xy)
        sensorToView.mapPoints(xy)
        return UnitPoint(xy[0].toDouble() / viewWidth, xy[1].toDouble() / viewHeight)
            .takeIf(UnitPoint::inBounds)
    }
}

internal fun rawPoint(point: UnitPoint, rotation: Int): UnitPoint = when (rotation) {
    0 -> point
    90 -> UnitPoint(point.y, 1 - point.x)
    180 -> UnitPoint(1 - point.x, 1 - point.y)
    270 -> UnitPoint(1 - point.y, point.x)
    else -> error("Unsupported camera rotation")
}
