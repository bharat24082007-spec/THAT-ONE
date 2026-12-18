package com.thatone.vision

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.calib3d.Calib3d
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDMatch
import org.opencv.core.MatOfInt
import org.opencv.core.MatOfKeyPoint
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.features2d.BFMatcher
import org.opencv.features2d.AKAZE
import org.opencv.features2d.ORB
import org.opencv.features2d.SIFT
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class FeatureMethod(internal val norm: Int, internal val ratio: Float, internal val maxDistance: Float) {
    ORB(Core.NORM_HAMMING, 0.78f, 66f),
    ORB_CONTRAST(Core.NORM_HAMMING, 0.78f, 66f),
    ORB_CONTEXT(Core.NORM_HAMMING, 0.78f, 66f),
    AKAZE(Core.NORM_HAMMING, 0.78f, Float.POSITIVE_INFINITY),
    SIFT(Core.NORM_L2, 0.78f, Float.POSITIVE_INFINITY),
    ORB_ANCHORED(Core.NORM_HAMMING, 0.78f, 66f),
    ORB_ANCHORED_ADAPTIVE(Core.NORM_HAMMING, 0.78f, 66f),
    ORB_ANCHORED_FLOW(Core.NORM_HAMMING, 0.78f, 66f),
    ORB_DISTRIBUTED(Core.NORM_HAMMING, 0.78f, 66f);

    internal val sceneAnchored get() = this == ORB_ANCHORED || this == ORB_ANCHORED_ADAPTIVE ||
        this == ORB_ANCHORED_FLOW || this == ORB_DISTRIBUTED
}

val LIVE_MATCHER = FeatureMethod.ORB_ANCHORED_ADAPTIVE

/** Owned by a single analysis thread. All public matching coordinates refer to upright images. */
class Relocator(private val method: FeatureMethod = FeatureMethod.ORB) : AutoCloseable {
    private val detector = when (method) {
        FeatureMethod.ORB, FeatureMethod.ORB_CONTRAST, FeatureMethod.ORB_CONTEXT,
        FeatureMethod.ORB_ANCHORED, FeatureMethod.ORB_ANCHORED_ADAPTIVE, FeatureMethod.ORB_ANCHORED_FLOW -> ORB.create(1400)
        FeatureMethod.ORB_DISTRIBUTED -> ORB.create(2800)
        FeatureMethod.AKAZE -> AKAZE.create().apply { maxPoints = 1400 }
        FeatureMethod.SIFT -> SIFT.create(1400)
    }
    private val matcher = BFMatcher.create(method.norm, false)
    private val contrast = if (method.sceneAnchored || method == FeatureMethod.ORB_CONTRAST || method == FeatureMethod.ORB_CONTEXT) {
        Imgproc.createCLAHE(2.5, Size(8.0, 8.0))
    } else null
    private var reference: Reference? = null
    private val flow = if (method == FeatureMethod.ORB_ANCHORED_FLOW) VerifiedFlow() else null

    fun prepare(bitmap: Bitmap, selection: UnitPoint): Boolean {
        val rgba = Mat()
        val gray = Mat()
        return try {
            Utils.bitmapToMat(bitmap, rgba)
            Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
            prepare(gray, selection)
        } finally {
            rgba.release()
            gray.release()
        }
    }

    fun prepare(gray: Mat, selection: UnitPoint): Boolean {
        require(selection.inBounds())
        resetTracking()
        reference?.features?.close()
        reference = null
        val image = workingImage(gray)
        val mask = if (method.sceneAnchored) Mat() else Mat.zeros(image.size(), CvType.CV_8UC1)
        try {
            val center = Point(selection.x * image.cols(), selection.y * image.rows())
            val shortEdge = min(image.cols(), image.rows())
            val patch = SamplePatch.create(image, center, shortEdge * 0.06) ?: return false
            val context = if (method == FeatureMethod.ORB_CONTEXT || method.sceneAnchored) {
                SamplePatch.context(image, center, shortEdge * 0.21) ?: return false
            } else null
            if (!method.sceneAnchored) {
                Imgproc.circle(mask, center, (shortEdge * 0.28).roundToInt(), Scalar(255.0), -1)
            }
            val scene = if (method.sceneAnchored) {
                SceneVerification(image, center, shortEdge.toDouble(), patch, checkNotNull(context),
                    method != FeatureMethod.ORB_ANCHORED, flow, ::hasSupportAround)
            } else null
            val features = features(image, mask)
            val localCount = features.points.count { hypot(it.x - center.x, it.y - center.y) <= shortEdge * 0.25 }
            if (features.points.size < MIN_INLIERS || method.sceneAnchored && localCount < 7) {
                features.close()
                return false
            }
            reference = Reference(features, center, shortEdge * 0.21, patch, context, scene)
            return true
        } finally {
            mask.release()
            image.release()
        }
    }

    fun match(gray: Mat): FrameMatch {
        val ref = reference ?: return FrameMatch.Rejected(Rejection.Features)
        val frame = workingImage(gray)
        val mask = Mat()
        try {
            return features(frame, mask).use { live ->
                val pairs = if (live.points.size < MIN_INLIERS) emptyList() else {
                    val forward = ratioMatches(ref.features.descriptors, live.descriptors)
                    if (forward.size < MIN_INLIERS) emptyList() else {
                        val reverse = ratioMatches(live.descriptors, ref.features.descriptors)
                        forward.mapNotNull { (a, b) ->
                            if (reverse[b] == a) Correspondence(ref.features.points[a], live.points[b]) else null
                        }
                    }
                }
                if (ref.scene != null) ref.scene.verify(frame, pairs)
                else if (pairs.size < MIN_INLIERS) FrameMatch.Rejected(Rejection.Features)
                else align(ref, frame, pairs.map(Correspondence::reference), pairs.map(Correspondence::live))
            }
        } finally {
            mask.release()
            frame.release()
        }
    }

    private fun align(ref: Reference, frame: Mat, source: List<Point>, target: List<Point>): FrameMatch {
        val input = MatOfPoint2f(*source.toTypedArray())
        val output = MatOfPoint2f(*target.toTypedArray())
        val inlierMask = Mat()
        try {
            val matrix = Calib3d.findHomography(input, output, Calib3d.RANSAC, 3.0, inlierMask, 1500, 0.995)
            try {
                if (matrix.empty()) return FrameMatch.Rejected(Rejection.Geometry)
                val coefficients = DoubleArray(9)
                matrix.get(0, 0, coefficients)
                val warp = Homography(coefficients)
                val labels = ByteArray(source.size)
                inlierMask.get(0, 0, labels)
                val inliers = source.indices.filter { labels[it].toInt() != 0 }
                if (inliers.size < MIN_INLIERS || inliers.size < source.size * 0.6) {
                    return FrameMatch.Rejected(Rejection.Geometry)
                }
                val errors = inliers.map { index ->
                    val p = warp.project(source[index])
                    hypot(p.x - target[index].x, p.y - target[index].y)
                }.sorted()
                if (!(errors[errors.size / 2] <= 2.4) || !ref.patch.hasPlausibleWarp(warp)) {
                    return FrameMatch.Rejected(Rejection.Geometry)
                }
                val center = warp.project(ref.center)
                val point = UnitPoint(center.x / frame.cols(), center.y / frame.rows())
                if (!point.inBounds()) return FrameMatch.Rejected(Rejection.OutsideView)
                val local = inliers.map(source::get).filter {
                    hypot(it.x - ref.center.x, it.y - ref.center.y) <= ref.supportRadius
                }
                if (local.size < 7 || !hasSupportAround(ref.center, local)) {
                    return FrameMatch.Rejected(Rejection.LocalSupport)
                }
                val sampler = GraySampler(frame)
                if (!ref.patch.agreesWith(sampler, warp, stricter = ref.context != null)) {
                    return FrameMatch.Rejected(Rejection.Appearance)
                }
                if (ref.context?.agreesWith(sampler, warp) == false) return FrameMatch.Rejected(Rejection.Context)
                return FrameMatch.Accepted(point)
            } finally {
                matrix.release()
            }
        } finally {
            input.release()
            output.release()
            inlierMask.release()
        }
    }

    private fun features(image: Mat, mask: Mat): Features {
        val points = MatOfKeyPoint()
        val descriptors = Mat()
        try {
            if (method == FeatureMethod.ORB_DISTRIBUTED) {
                detector.detect(image, points, mask)
                // Dense repeated texture must not consume the keypoint budget for the rest of the scene.
                val gridSize = 5
                val cellCount = IntArray(gridSize * gridSize)
                val spaced = points.toList().sortedByDescending { it.response }.filter {
                    val x = (it.pt.x * gridSize / image.cols()).toInt().coerceIn(0, gridSize - 1)
                    val y = (it.pt.y * gridSize / image.rows()).toInt().coerceIn(0, gridSize - 1)
                    cellCount[y * gridSize + x]++ < 75
                }
                points.fromList(spaced)
                detector.compute(image, points, descriptors)
            } else {
                detector.detectAndCompute(image, mask, points, descriptors)
            }
            return Features(points.toArray().map { it.pt }, descriptors)
        } catch (error: Exception) {
            descriptors.release()
            throw error
        } finally {
            points.release()
        }
    }

    private fun ratioMatches(query: Mat, train: Mat): Map<Int, Int> {
        val results = ArrayList<MatOfDMatch>()
        try {
            matcher.knnMatch(query, train, results, 2)
            return buildMap {
                for (result in results) {
                    val neighbors = result.toArray()
                    if (neighbors.size == 2 && neighbors[0].distance <= method.maxDistance &&
                        neighbors[0].distance < method.ratio * neighbors[1].distance
                    ) {
                        put(neighbors[0].queryIdx, neighbors[0].trainIdx)
                    }
                }
            }
        } finally {
            results.forEach(Mat::release)
        }
    }

    override fun close() {
        resetTracking()
        reference?.features?.close()
        reference = null
        detector.clear()
        matcher.clear()
        contrast?.collectGarbage()
        contrast?.clear()
    }

    fun resetTracking() {
        flow?.reset()
    }

    private fun workingImage(gray: Mat): Mat {
        val bounded = boundedGray(gray)
        val equalizer = contrast ?: return bounded
        val normalized = Mat()
        try {
            equalizer.apply(bounded, normalized)
            return normalized
        } catch (error: Exception) {
            normalized.release()
            throw error
        } finally {
            bounded.release()
        }
    }

    private data class Features(val points: List<Point>, val descriptors: Mat) : AutoCloseable {
        override fun close() = descriptors.release()
    }

    private data class Reference(
        val features: Features,
        val center: Point,
        val supportRadius: Double,
        val patch: SamplePatch,
        val context: SamplePatch.Context?,
        val scene: SceneVerification?,
    )

    private companion object {
        const val MIN_INLIERS = 14
        const val LONG_EDGE = 768

        fun boundedGray(gray: Mat): Mat {
            require(!gray.empty() && gray.type() == CvType.CV_8UC1)
            val factor = LONG_EDGE.toDouble() / maxOf(gray.rows(), gray.cols())
            if (factor >= 1) return gray.submat(0, gray.rows(), 0, gray.cols())
            return Mat().also { Imgproc.resize(gray, it, Size(), factor, factor, Imgproc.INTER_AREA) }
        }

        fun hasSupportAround(center: Point, points: List<Point>): Boolean {
            val cloud = MatOfPoint(*points.toTypedArray())
            val hull = MatOfInt()
            val contour = MatOfPoint2f()
            try {
                Imgproc.convexHull(cloud, hull)
                val polygon = hull.toArray().map(points::get)
                if (polygon.size < 3) return false
                contour.fromList(polygon)
                return abs(Imgproc.contourArea(contour)) >= 80 &&
                    Imgproc.pointPolygonTest(contour, center, true) >= -3
            } finally {
                cloud.release()
                hull.release()
                contour.release()
            }
        }
    }
}

internal class Homography(private val h: DoubleArray) {
    fun divisor(p: Point): Double = h[6] * p.x + h[7] * p.y + h[8]

    fun project(p: Point): Point {
        val w = divisor(p)
        return Point((h[0] * p.x + h[1] * p.y + h[2]) / w, (h[3] * p.x + h[4] * p.y + h[5]) / w)
    }
}

/** A center tile plus four surrounding tiles, compared after projection into the live image. */
internal class SamplePatch private constructor(
    private val center: Point,
    private val radius: Double,
    private val tiles: List<Tile?>,
) {
    fun hasPlausibleWarp(warp: Homography): Boolean {
        val corners = listOf(
            Point(center.x - radius, center.y - radius),
            Point(center.x + radius, center.y - radius),
            Point(center.x + radius, center.y + radius),
            Point(center.x - radius, center.y + radius),
        )
        val originW = warp.divisor(center)
        if (!originW.isFinite() || originW == 0.0 ||
            corners.any { warp.divisor(it) / originW !in 0.45..1.7 }
        ) return false
        val projected = corners.map(warp::project)
        val edges = projected.indices.map { i ->
            val a = projected[i]
            val b = projected[(i + 1) % 4]
            Point(b.x - a.x, b.y - a.y)
        }
        val lengths = edges.map { hypot(it.x, it.y) }
        return lengths.all { it in radius * 0.65..radius * 6.0 } &&
            lengths.max() <= 3.0 * lengths.min() &&
            edges.indices.all { i ->
                val a = edges[i]
                val b = edges[(i + 1) % 4]
                a.x * b.y - a.y * b.x > 0.15 * lengths[i] * lengths[(i + 1) % 4]
            }
    }

    fun agreesWith(sampler: GraySampler, warp: Homography, stricter: Boolean): Boolean =
        agreesWith(sampler, warp, if (stricter) 0.78 else 0.65, 0.55)

    fun agreesWith(sampler: GraySampler, warp: Homography, centerThreshold: Double, surroundThreshold: Double): Boolean {
        val correlations = tiles.map { tile -> tile?.correlation(sampler, warp) ?: 0.0 }
        return correlations.first() >= centerThreshold && correlations.drop(1).count { it >= surroundThreshold } >= 2
    }

    internal class Context(private val tiles: List<Tile>) {
        fun agreesWith(sampler: GraySampler, warp: Homography): Boolean =
            tiles.count { it.correlation(sampler, warp) >= 0.62 } >= 2
    }

    internal class Tile(private val points: List<Point>, private val reference: DoubleArray) {
        fun correlation(sampler: GraySampler, warp: Homography): Double {
            val candidate = DoubleArray(points.size) { index ->
                sampler.sample(warp.project(points[index])) ?: return 0.0
            }
            val mean = candidate.average()
            val variance = candidate.sumOf { (it - mean) * (it - mean) }
            if (variance < candidate.size * MIN_STDDEV * MIN_STDDEV) return 0.0
            return candidate.indices.sumOf { (candidate[it] - mean) * reference[it] } / sqrt(variance)
        }
    }

    companion object {
        private const val MIN_STDDEV = 8.0

        fun create(gray: Mat, center: Point, radius: Double): SamplePatch? {
            if (radius < 8 || center.x - radius < 0 || center.y - radius < 0 ||
                center.x + radius >= gray.cols() - 1 || center.y + radius >= gray.rows() - 1
            ) return null
            val sampler = GraySampler(gray)
            val offsets = listOf(0.0 to 0.0, -0.55 to -0.55, 0.55 to -0.55, 0.55 to 0.55, -0.55 to 0.55)
            val tiles = offsets.map { (dx, dy) ->
                tile(sampler, Point(center.x + dx * radius, center.y + dy * radius), radius)
            }
            return if (tiles.first() != null && tiles.drop(1).count { it != null } >= 2) {
                SamplePatch(center, radius, tiles)
            } else null
        }

        fun context(gray: Mat, center: Point, radius: Double): Context? {
            val sampler = GraySampler(gray)
            val tiles = List(8) { i ->
                val angle = i * Math.PI / 4
                Point(center.x + radius * kotlin.math.cos(angle), center.y + radius * kotlin.math.sin(angle))
            }.mapNotNull { tile(sampler, it, radius * 0.45) }
            return if (tiles.size >= 2) Context(tiles) else null
        }

        private fun tile(sampler: GraySampler, center: Point, radius: Double): Tile? {
            val points = List(81) { i ->
                Point(center.x + radius * 0.1 * (i % 9 - 4), center.y + radius * 0.1 * (i / 9 - 4))
            }
            val values = points.map { sampler.sample(it) ?: return null }
            val mean = values.average()
            val variance = values.sumOf { (it - mean) * (it - mean) }
            if (variance < values.size * MIN_STDDEV * MIN_STDDEV) return null
            return Tile(points, DoubleArray(values.size) { (values[it] - mean) / sqrt(variance) })
        }
    }
}

internal class GraySampler(gray: Mat) {
    private val width = gray.cols()
    private val height = gray.rows()
    private val bytes = ByteArray(width * height).also { gray.get(0, 0, it) }

    fun sample(point: Point): Double? {
        if (point.x !in 0.0..(width - 2.0) || point.y !in 0.0..(height - 2.0)) return null
        val x = point.x.toInt()
        val y = point.y.toInt()
        val dx = point.x - x
        val dy = point.y - y
        val i = y * width + x
        val top = value(i) * (1 - dx) + value(i + 1) * dx
        val bottom = value(i + width) * (1 - dx) + value(i + width + 1) * dx
        return top * (1 - dy) + bottom * dy
    }

    private fun value(index: Int): Int = bytes[index].toInt() and 0xff
}
