package com.thatone.vision

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.random.Random

internal const val SHELF_WIDTH = 640
internal const val SHELF_HEIGHT = 480

internal enum class ShelfCase {
    Steady, Oblique, Dark, Bright, MotionBlur, Partial, Reacquire, Parallax, Rearranged,
    Missing, Similar, DuplicateMoved, WrongShelf, Hidden, IdenticalReplacement, BothCopies;

    val isDetectableNegative get() = this in Missing..Hidden
}

/**
 * Purpose-built renderings. No photography, external textures, real brands or personal data.
 * Each seed builds its own props, typography, colors and shelf layout.
 */
internal class ShelfFixture(private val seed: Int, private val alternate: Boolean = false) {
    private val x = if (alternate) 225f + seed % 99 else 300f + seed % 43
    private val y = if (alternate) 205f + seed % 37 else 221f + seed % 17
    val selection = UnitPoint(x.toDouble() / SHELF_WIDTH, y.toDouble() / SHELF_HEIGHT)

    fun reference(): Mat = render(ShelfCase.Steady, 0, isReference = true).first

    fun render(case: ShelfCase, frame: Int, isReference: Boolean = false): Pair<Mat, UnitPoint?> {
        val bitmap = Bitmap.createBitmap(SHELF_WIDTH, SHELF_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val sceneSeed = if (case == ShelfCase.WrongShelf) seed + 1239 else seed
        val random = Random(sceneSeed)
        val step = if (isReference || case == ShelfCase.IdenticalReplacement) 0f
        else if (alternate) frame * 0.5f else frame.toFloat()
        val matrix = Matrix()
        val corners = floatArrayOf(0f, 0f, 640f, 0f, 640f, 480f, 0f, 480f)
        val moved = if (case == ShelfCase.Oblique) {
            floatArrayOf(74f, 19f + step * 2, 587f, 77f, 631f, 408f, 28f, 462f - step)
        } else corners.mapIndexed { index, coordinate ->
            coordinate + if (index % 2 == 0) step * 3 else -step * 1.5f
        }.toFloatArray()
        check(matrix.setPolyToPoly(corners, 0, moved, 0, 4))
        canvas.save()
        canvas.concat(matrix)
        fun fill(left: Float, top: Float, right: Float, bottom: Float, color: Int) {
            paint.color = color
            canvas.drawRect(left, top, right, bottom, paint)
        }
        fun shade() = Color.rgb(random.nextInt(65, 211), random.nextInt(72, 208), random.nextInt(72, 208))
        paint.shader = LinearGradient(0f, 0f, 640f, 480f, shade(), Color.rgb(50, 44, 39), Shader.TileMode.CLAMP)
        canvas.drawRect(-40f, -40f, 700f, 540f, paint)
        paint.shader = null
        val shelves = if (alternate) listOf(119f, 330f, 431f) else listOf(143f, 326f, 473f)
        for (level in shelves) {
            fill(-32f, level - 6, 680f, level + 17, Color.rgb(93, 67, 46))
            fill(-32f, level - 6, 680f, level - 1, Color.rgb(172, 129, 86))
            repeat(22) {
                val a = random.nextInt(-10, 630).toFloat()
                val b = level + random.nextInt(1, 15)
                fill(a, b, a + random.nextInt(8, 80), b + 1, shade())
            }
        }
        for (level in shelves.map { it - if (it == 473f) 5 else 4 }) {
            var left = 18f
            repeat(12) { slot ->
                val width = if (alternate) random.nextInt(25, 66).toFloat() else random.nextInt(22, 56).toFloat()
                val height = random.nextInt(59, 128).toFloat()
                val top = level - height
                val color = shade()
                if (level != shelves[1] - 4 || left + width < x - 82 || left > x + 82) {
                    fill(left + 5, top + 7, left + width + 9, level, Color.rgb(54, 49, 43))
                    if ((slot + sceneSeed) % 4 == 0) {
                        fill(left + width / 3, top, left + width * 0.68f, top + height * 0.36f, color)
                        paint.color = color
                        canvas.drawRoundRect(left, top + height * 0.3f, left + width, level, 10f, 10f, paint)
                        fill(left + 4, level - 39, left + width - 4, level - 13, Color.rgb(226, 209, 169))
                    } else {
                        fill(left, top, left + width, level, color)
                        fill(left + width - 4, top + 2, left + width, level - 1, Color.rgb(210, 193, 155))
                        canvas.save()
                        canvas.rotate(-90f, left + 14, level - 11)
                        paint.color = Color.rgb(244, 238, 222)
                        paint.textSize = 11f
                        canvas.drawText(listOf("FIELD NOTES", "OBJECTS", "ATLAS", "STUDIO")[slot % 4],
                            left + 14, level - 11, paint)
                        canvas.restore()
                    }
                }
                left += width + random.nextInt(4, 18)
            }
        }
        fun carton(cx: Float, cy: Float, labelSeed: Int, altered: Boolean = false) {
            val label = Random(labelSeed)
            fill(cx - 78, cy - 64, cx + 81, cy + 93, Color.rgb(82, 58, 42))
            fill(cx - 74, cy - 66, cx + 72, cy + 86, Color.rgb(173, 131, 86))
            fill(cx - 67, cy - 53, cx + 60, cy + 66, Color.rgb(216, 202, 168))
            fill(cx - 58, cy - 43, cx + 53, cy - 16, Color.rgb(53, 62, 64))
            paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            paint.textSize = 16f
            paint.color = Color.WHITE
            canvas.drawText(listOf("NORTH", "CEDAR", "ORCHARD", "WINTER")[labelSeed % 4], cx - 54, cy - 24, paint)
            paint.color = Color.rgb(45, 46, 49)
            paint.textSize = 14f
            canvas.drawText(if (altered) "BLEND #6" else "BATCH #" + (labelSeed % 79), cx - 47, cy + 9, paint)
            repeat(20) {
                val offset = label.nextInt(-54, 53)
                val top = cy + label.nextInt(18, 42)
                fill(cx + offset, top, cx + offset + label.nextInt(1, 4), cy + 54, Color.rgb(48, 45, 42))
            }
            paint.typeface = Typeface.DEFAULT
        }
        carton(if (alternate) 105f else 128f, if (alternate) 221f else 228f, sceneSeed + 2)
        val duplicate = case == ShelfCase.DuplicateMoved || case == ShelfCase.BothCopies
        carton(if (alternate) 465f + seed % 77 else 521f, if (alternate) 218f + seed % 23 else 232f,
            if (duplicate) seed else sceneSeed + 1)
        val targetX = if (case == ShelfCase.Rearranged) 422f else x
        val targetY = if (case == ShelfCase.Rearranged) y - 23 else y
        if (case != ShelfCase.Missing && case != ShelfCase.DuplicateMoved) {
            carton(targetX, targetY, sceneSeed, altered = case == ShelfCase.Similar)
        }
        if (case == ShelfCase.Parallax || case == ShelfCase.Partial) {
            val near = if (case == ShelfCase.Parallax) x - 166f + step * 8 else x + 27f + step
            fill(near, y - 74, near + 73, y + 103, Color.rgb(38, 64, 58))
            fill(near + 8, y - 12, near + 67, y + 86, Color.rgb(183, 211, 168))
        }
        val blocked = case == ShelfCase.Hidden || case == ShelfCase.Reacquire && frame in 4..7
        if (blocked) fill(x - 55, y - 56, x + 55, y + 56, Color.rgb(74, 83, 88))
        canvas.restore()

        val rgba = Mat()
        val gray = Mat()
        try {
            Utils.bitmapToMat(bitmap, rgba)
            Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
            when (case) {
                ShelfCase.Dark -> gray.convertTo(gray, -1, 0.33 - 0.025 * step, 8.0)
                ShelfCase.Bright -> gray.convertTo(gray, -1, 1.5, 24.0)
                ShelfCase.MotionBlur -> Imgproc.blur(gray, gray, Size(5.0 + step * 2, 1.0))
                else -> Unit
            }
            val projected = floatArrayOf(targetX, targetY)
            matrix.mapPoints(projected)
            val point = if (case.isDetectableNegative || blocked || case == ShelfCase.IdenticalReplacement) null
            else UnitPoint(projected[0].toDouble() / SHELF_WIDTH, projected[1].toDouble() / SHELF_HEIGHT)
            return gray to point
        } catch (error: Exception) {
            gray.release()
            throw error
        } finally {
            bitmap.recycle()
            rgba.release()
        }
    }
}
