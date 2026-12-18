package com.thatone.app

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.thatone.vision.UnitPoint
import kotlin.math.roundToInt

internal data class ReferenceRegion(val left: Int, val top: Int, val width: Int, val height: Int) {
    fun localPoint(point: UnitPoint, fullWidth: Int, fullHeight: Int) =
        UnitPoint((point.x * fullWidth - left) / width, (point.y * fullHeight - top) / height)
}

internal fun detailRegion(width: Int, height: Int, point: UnitPoint): ReferenceRegion {
    val side = (minOf(width, height) * .34).roundToInt().coerceAtLeast(1)
    val left = (point.x * width - side / 2.0).roundToInt().coerceIn(0, width - side)
    val top = (point.y * height - side / 2.0).roundToInt().coerceIn(0, height - side)
    return ReferenceRegion(left, top, side, side)
}

@Composable
internal fun AssistedRecovery(
    bitmap: Bitmap,
    selected: UnitPoint,
    onAutomatic: () -> Unit,
    modifier: Modifier = Modifier,
    cameraError: String? = null,
    compact: Boolean = false,
) {
    Surface(modifier, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(if (compact) 8.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)) {
            Text("Compare with photo", style = MaterialTheme.typography.titleMedium)
            Text(if (compact) "Line up the live view. Rings mark the saved photo only."
                else "Use the surroundings to line up the live view. The ring marks the saved photo only.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (cameraError != null) {
                Text(cameraError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReferenceTile(bitmap, selected, ReferenceRegion(0, 0, bitmap.width, bitmap.height),
                    "Reference photo", compact, Modifier.weight(1f))
                ReferenceTile(bitmap, selected, detailRegion(bitmap.width, bitmap.height, selected),
                    "Selected detail", compact, Modifier.weight(1f))
            }
            Button(onAutomatic, Modifier.fillMaxWidth()) { Text("Try automatic") }
        }
    }
}

@Composable
private fun ReferenceTile(
    bitmap: Bitmap,
    selected: UnitPoint,
    region: ReferenceRegion,
    label: String,
    compact: Boolean,
    modifier: Modifier,
) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val colors = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(Modifier.fillMaxWidth().height(if (compact) 48.dp else 86.dp).clip(RoundedCornerShape(9.dp))
            .background(colors.surfaceVariant)
            .semantics { contentDescription = "$label with saved point" }) {
            val scale = minOf(size.width / region.width, size.height / region.height)
            val width = (region.width * scale).roundToInt().coerceAtLeast(1)
            val height = (region.height * scale).roundToInt().coerceAtLeast(1)
            val left = ((size.width - width) / 2).roundToInt()
            val top = ((size.height - height) / 2).roundToInt()
            drawImage(image, srcOffset = IntOffset(region.left, region.top), srcSize = IntSize(region.width, region.height),
                dstOffset = IntOffset(left, top), dstSize = IntSize(width, height))
            val point = region.localPoint(selected, bitmap.width, bitmap.height)
            drawReticle(Offset((left + point.x * width).toFloat(), (top + point.y * height).toFloat()),
                (if (compact) 6.dp else 9.dp).toPx(), colors.primary)
        }
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}
