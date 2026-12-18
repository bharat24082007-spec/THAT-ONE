package com.thatone.vision

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.opencv.android.OpenCVLoader
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.hypot
import kotlin.random.Random

@RunWith(AndroidJUnit4::class)
class RelocatorBenchmark {
    private val selected = UnitPoint(0.5, 0.5)
    private val center = Point(WIDTH / 2.0, HEIGHT / 2.0)

    @Before fun loadOpenCv() {
        assertTrue(OpenCVLoader.initLocal())
    }

    @Test fun nativeMatcherAcceptsIdentityAndRejectsAnUnrelatedImage() {
        val reference = scene(13)
        val unrelated = scene(19)
        val flat = Mat(HEIGHT, WIDTH, CvType.CV_8UC1, Scalar(120.0))
        try {
            Relocator().use { relocator ->
                assertTrue(relocator.prepare(reference, selected))
                val result = relocator.match(reference)
                assertTrue(result is FrameMatch.Accepted)
                assertTrue(checkNotNull(error((result as FrameMatch.Accepted).point, center)) <= 1.0)
                assertTrue(relocator.match(unrelated) is FrameMatch.Rejected)
                assertTrue(relocator.match(flat) is FrameMatch.Rejected)
                assertFalse(relocator.prepare(flat, selected))
            }
        } finally {
            reference.release()
            unrelated.release()
            flat.release()
        }
    }

    @Test fun syntheticEvaluation() {
        val method = FeatureMethod.valueOf(InstrumentationRegistry.getArguments().getString("syntheticMethod", "ORB"))
        Log.i(
            TAG,
            "version,scenario,seed,index,visible,match,rejection,error_px,state,marker,marker_error_px," +
                "matcher_us,truth_x,truth_y,marker_x,marker_y",
        )
        for (seed in listOf(13, 29, 61)) {
            val ref = scene(seed)
            try {
                Relocator(method).use { relocator ->
                    assertTrue(relocator.prepare(ref, selected))
                    repeat(6) { relocator.match(ref) }
                    for (scenario in Scenario.entries) {
                        val gate = TrackingGate()
                        repeat(8) { index ->
                            val (frame, expected) = frame(ref, scenario, seed, index)
                            try {
                                Core.setRNGSeed(seed + index)
                                val start = System.nanoTime()
                                val result = relocator.match(frame)
                                val micros = (System.nanoTime() - start) / 1000
                                val display = gate.update(result, index * 100L)
                                val candidate = (result as? FrameMatch.Accepted)?.point
                                val rejection = (result as? FrameMatch.Rejected)?.reason
                                val fields = listOf(
                                    "1", scenario, seed, index, expected != null, candidate != null,
                                    rejection ?: "", error(candidate, expected) ?: "", display.state,
                                    display.point != null, error(display.point, expected) ?: "", micros,
                                    expected?.x ?: "", expected?.y ?: "",
                                    display.point?.x?.times(WIDTH) ?: "", display.point?.y?.times(HEIGHT) ?: "",
                                )
                                Log.i(TAG, fields.joinToString(","))
                                if (scenario == Scenario.Identity) {
                                    assertTrue("identity must localize", checkNotNull(error(candidate, expected)) <= 2.0)
                                }
                            } finally {
                                frame.release()
                            }
                        }
                    }
                }
            } finally {
                ref.release()
            }
        }
    }

    @Test fun clipsHideMarkerOnOcclusionAndReacquire() {
        val ref = scene(13)
        val hidden = ref.clone()
        Imgproc.rectangle(hidden, Point(center.x - 43, center.y - 43), Point(center.x + 43, center.y + 43), Scalar(120.0), -1)
        try {
            Relocator().use { relocator ->
                assertTrue(relocator.prepare(ref, selected))
                val gate = TrackingGate()
                val states = (0 until 14).map { i ->
                    val result = relocator.match(if (i in 4..8) hidden else ref)
                    gate.update(result, 100L * i)
                }
                assertEquals(TrackingState.Matched, states[3].state)
                assertEquals(TrackingDisplay(TrackingState.Uncertain), states[4])
                assertEquals(TrackingDisplay(TrackingState.Lost), states[7])
                assertEquals(TrackingState.Matched, states[11].state)
            }
        } finally {
            ref.release()
            hidden.release()
        }
    }

    private fun frame(ref: Mat, scenario: Scenario, seed: Int, index: Int): Pair<Mat, Point?> {
        when (scenario) {
            Scenario.WrongReference -> return scene(seed + 202) to null
            Scenario.LowTexture -> return Mat(HEIGHT, WIDTH, CvType.CV_8UC1, Scalar(125.0)) to null
            // A different instance occupies the same pose and produces identical pixels.
            Scenario.IndistinguishableReplacement -> return ref.clone() to null
            Scenario.SimilarReplacement, Scenario.DuplicateReplacement, Scenario.Rearranged, Scenario.TwoIdentical -> {
                val frame = ref.clone()
                val patch = Rect(center.x.toInt() - 77, center.y.toInt() - 77, 154, 154)
                val destination = Rect(463, 84, 154, 154)
                val other = scene(seed + 99)
                try {
                    when (scenario) {
                        Scenario.SimilarReplacement -> {
                            copyRegion(other, patch, frame, patch)
                            copyRegion(ref, patch, frame, destination)
                            val part = frame.submat(destination)
                            try {
                                // Small label change on a visually similar substitute elsewhere in the scene.
                                Imgproc.line(part, Point(64.0, 66.0), Point(95.0, 85.0), Scalar(175.0), 6)
                            } finally { part.release() }
                        }
                        Scenario.DuplicateReplacement -> {
                            copyRegion(other, patch, frame, patch)
                            copyRegion(ref, patch, frame, destination)
                        }
                        Scenario.Rearranged -> {
                            copyRegion(other, patch, frame, patch)
                            copyRegion(ref, patch, frame, destination)
                            return frame to Point(destination.x + 77.0, destination.y + 77.0)
                        }
                        Scenario.TwoIdentical -> {
                            copyRegion(ref, patch, frame, destination)
                            return frame to center
                        }
                    }
                } finally {
                    other.release()
                }
                return frame to null
            }
            else -> Unit
        }

        val shift = if (scenario == Scenario.Identity) 0.0 else index * 1.6 - 5
        val zoom = when (scenario) {
            Scenario.Near -> 1.3 + index * 0.035
            Scenario.Far -> 0.73 - index * 0.015
            else -> 1.0
        }
        val angle = if (scenario == Scenario.Rotation) 18.0 + index * 7 else 0.0
        val quad = arrayOf(
            Point(0.0, 0.0), Point(WIDTH.toDouble(), 0.0),
            Point(WIDTH.toDouble(), HEIGHT.toDouble()), Point(0.0, HEIGHT.toDouble()),
        )
        val affine = Imgproc.getRotationMatrix2D(center, angle, zoom)
        val values = DoubleArray(6)
        affine.get(0, 0, values)
        affine.release()
        val transformed = quad.map { p ->
            Point(
                values[0] * p.x + values[1] * p.y + values[2] + shift,
                values[3] * p.x + values[4] * p.y + values[5] + shift / 2,
            )
        }
        if (scenario == Scenario.Viewpoint) {
            transformed[1].x -= 70 + index * 5.0
            transformed[1].y += 40 + index * 3.0
            transformed[2].x -= 28
            transformed[2].y -= 85 + index * 4.0
        }
        val source = MatOfPoint2f(*quad)
        val dest = MatOfPoint2f(*transformed.toTypedArray())
        val h = Imgproc.getPerspectiveTransform(source, dest)
        val result = Mat()
        try {
            Imgproc.warpPerspective(ref, result, h, ref.size(), Imgproc.INTER_LINEAR, Core.BORDER_CONSTANT, Scalar(50.0))
            val coefficients = DoubleArray(9)
            h.get(0, 0, coefficients)
            val w = coefficients[6] * center.x + coefficients[7] * center.y + coefficients[8]
            val expected = Point(
                (coefficients[0] * center.x + coefficients[1] * center.y + coefficients[2]) / w,
                (coefficients[3] * center.x + coefficients[4] * center.y + coefficients[5]) / w,
            )
            when (scenario) {
                Scenario.Dim -> result.convertTo(result, CvType.CV_8UC1, 0.55 - index * 0.03, 18.0)
                Scenario.Bright -> result.convertTo(result, CvType.CV_8UC1, 1.05 + index * 0.07, 32.0)
                Scenario.PartialOcclusion -> Imgproc.rectangle(
                    result, Point(expected.x + 10, expected.y - 40), Point(expected.x + 44, expected.y + 34), Scalar(103.0), -1,
                )
                Scenario.Missing -> {
                    val fill = scene(seed + 171)
                    try {
                        val hole = Rect(expected.x.toInt() - 46, expected.y.toInt() - 46, 92, 92)
                        copyRegion(fill, hole, result, hole)
                    } finally { fill.release() }
                    return result to null
                }
                else -> Unit
            }
            return result to expected
        } finally {
            source.release()
            dest.release()
            h.release()
        }
    }

    private fun copyRegion(from: Mat, source: Rect, to: Mat, target: Rect) {
        val a = from.submat(source)
        val b = to.submat(target)
        try { a.copyTo(b) } finally { a.release(); b.release() }
    }

    private fun scene(seed: Int): Mat {
        val random = Random(seed)
        val image = Mat(HEIGHT, WIDTH, CvType.CV_8UC1, Scalar(104.0))
        repeat(850) {
            val x = random.nextInt(WIDTH)
            val y = random.nextInt(HEIGHT)
            val shade = Scalar(random.nextInt(20, 239).toDouble())
            val point = Point(x.toDouble(), y.toDouble())
            if (it % 3 == 0) {
                Imgproc.rectangle(image, point, Point(x + random.nextDouble(3.0, 28.0), y + random.nextDouble(3.0, 21.0)), shade, -1)
            } else {
                Imgproc.circle(image, point, random.nextInt(2, 11), shade, if (it % 3 == 1) -1 else 2, Imgproc.LINE_AA)
            }
        }
        Imgproc.GaussianBlur(image, image, Size(3.0, 3.0), 0.6)
        return image
    }

    private fun error(actual: UnitPoint?, expected: Point?): Double? {
        if (actual == null || expected == null) return null
        return hypot(actual.x * WIDTH - expected.x, actual.y * HEIGHT - expected.y)
    }

    private enum class Scenario {
        Identity, Near, Far, Viewpoint, Rotation, Dim, Bright, PartialOcclusion,
        TwoIdentical, SimilarReplacement, DuplicateReplacement, IndistinguishableReplacement,
        Rearranged, Missing, WrongReference, LowTexture,
    }

    private companion object {
        const val WIDTH = 640
        const val HEIGHT = 480
        const val TAG = "ThatOneBench"
    }
}
