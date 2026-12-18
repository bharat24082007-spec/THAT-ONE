package com.thatone.app

import android.graphics.Rect
import com.thatone.vision.UnitPoint

/** Converts normalized coordinates in the rotated analysis buffer into the displayed crop. */
internal fun toPreviewPoint(
    upright: UnitPoint,
    rotation: Int,
    width: Int,
    height: Int,
    crop: Rect,
): UnitPoint? {
    return toPreviewPoint(upright, rotation, width, height, crop.left, crop.top, crop.width(), crop.height())
}

internal fun toPreviewPoint(
    upright: UnitPoint,
    rotation: Int,
    width: Int,
    height: Int,
    left: Int,
    top: Int,
    cropWidth: Int,
    cropHeight: Int,
): UnitPoint? {
    if (cropWidth <= 0 || cropHeight <= 0) return null
    val raw = rotatePoint(upright, (360 - rotation) % 360)
    val cropped = UnitPoint(
        (raw.x * width - left) / cropWidth,
        (raw.y * height - top) / cropHeight,
    )
    return rotatePoint(cropped, rotation).takeIf(UnitPoint::inBounds)
}

private fun rotatePoint(point: UnitPoint, degrees: Int): UnitPoint = when (degrees) {
    0 -> point
    90 -> UnitPoint(1 - point.y, point.x)
    180 -> UnitPoint(1 - point.x, 1 - point.y)
    270 -> UnitPoint(point.y, 1 - point.x)
    else -> error("Unsupported camera rotation")
}
