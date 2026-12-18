package com.thatone.vision

import org.opencv.calib3d.Calib3d
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.hypot

internal data class Correspondence(val reference: Point, val live: Point)

/** Matches from outside the selected neighborhood must independently locate it. */
internal class SceneVerification(
    image: Mat,
    private val center: Point,
    private val radius: Double,
    private val patch: SamplePatch,
    private val context: SamplePatch.Context,
    private val adaptive: Boolean,
    private val flow: VerifiedFlow?,
    private val supports: (Point, List<Point>) -> Boolean,
) {
    private val blurredPatches = if (adaptive) {
        listOf(Size(7.0, 1.0), Size(1.0, 7.0), Size(5.0, 5.0)).mapNotNull { kernel ->
            val smoothed = Mat()
            try {
                Imgproc.blur(image, smoothed, kernel)
                SamplePatch.create(smoothed, center, radius * 0.06)
            } finally {
                smoothed.release()
            }
        }
    } else emptyList()

    fun verify(frame: Mat, pairs: List<Correspondence>): FrameMatch {
        val result = verifyFrame(frame, pairs)
        if (result is FrameMatch.Rejected) flow?.reset()
        return result
    }

    private fun verifyFrame(frame: Mat, pairs: List<Correspondence>): FrameMatch {
        val outside = pairs.filter { distance(it.reference, center) >= radius * 0.28 }
        val neighborhood = pairs.filter { distance(it.reference, center) < radius * 0.25 }
        val scene = fit(outside, minimum = 14)?.takeIf(::supportedScene)
            ?: return FrameMatch.Rejected(if (pairs.size < 14) Rejection.Features else Rejection.Anchor)
        val anchored = scene.warp.project(center)
        val tolerance = maxOf(5.0, minOf(frame.cols(), frame.rows()) * 0.028)
        val competitor = fit(outside - scene.inliers.toSet(), minimum = maxOf(14, scene.inliers.size / 2))
        if (competitor != null && supportedScene(competitor) &&
            distance(anchored, competitor.warp.project(center)) > tolerance
        ) return FrameMatch.Rejected(Rejection.Ambiguity)

        val localMinimum = if (adaptive) 7 else 14
        val local = fit(neighborhood, minimum = localMinimum)?.takeIf {
            it.inliers.size >= neighborhood.size * 0.60 &&
                patch.hasPlausibleWarp(it.warp) && supports(center, it.inliers.map(Correspondence::reference))
        }
        if (local != null && distance(anchored, local.warp.project(center)) > tolerance) {
            return FrameMatch.Rejected(Rejection.Ambiguity)
        }

        val anchoredLocal = if (adaptive) neighborhood.filter {
            distance(scene.warp.project(it.reference), it.live) <= 3.0
        } else emptyList()
        val sampler = GraySampler(frame)
        val verified = local ?: if (anchoredLocal.size >= 5 &&
            supports(center, anchoredLocal.map(Correspondence::reference))) {
            Fit(scene.warp, anchoredLocal)
        } else null
        val candidate = verified ?: flow?.follow(frame)?.takeIf {
            supports(center, it.inliers.map(Correspondence::reference))
        }
            ?: return FrameMatch.Rejected(Rejection.LocalSupport)
        val projected = candidate.warp.project(center)
        if (!patch.hasPlausibleWarp(candidate.warp) || distance(anchored, projected) > tolerance) {
            return FrameMatch.Rejected(Rejection.Ambiguity)
        }
        val point = UnitPoint(projected.x / frame.cols(), projected.y / frame.rows())
        if (!point.inBounds()) return FrameMatch.Rejected(Rejection.OutsideView)
        val sharp = patch.agreesWith(sampler, candidate.warp, stricter = true)
        val compatibleBlur = !sharp && verified != null &&
            patch.agreesWith(sampler, candidate.warp, stricter = false) &&
            blurredPatches.any { it.agreesWith(sampler, candidate.warp, centerThreshold = 0.86, surroundThreshold = 0.66) }
        if (!sharp && !compatibleBlur) return FrameMatch.Rejected(Rejection.Appearance)
        // The anchor can supply context when the point-local transform does not explain a second depth plane.
        if (!context.agreesWith(sampler, candidate.warp) &&
            (!adaptive || !context.agreesWith(sampler, scene.warp))
        ) return FrameMatch.Rejected(Rejection.Context)
        if (verified != null) flow?.seed(frame, verified.inliers)
        return FrameMatch.Accepted(point)
    }

    private fun supportedScene(fit: Fit): Boolean {
        if (!patch.hasPlausibleWarp(fit.warp)) return false
        val points = fit.inliers.map(Correspondence::reference)
        val live = fit.inliers.map(Correspondence::live)
        return quadrants(points, center) >= 3 && quadrants(live, fit.warp.project(center)) >= 3 &&
            supports(center, points)
    }

    private fun quadrants(points: List<Point>, origin: Point): Int =
        points.map { (if (it.x < origin.x) 0 else 1) + (if (it.y < origin.y) 0 else 2) }.distinct().size
}

internal data class Fit(val warp: Homography, val inliers: List<Correspondence>)

internal fun fit(pairs: List<Correspondence>, minimum: Int): Fit? {
    if (pairs.size < minimum) return null
    val source = MatOfPoint2f(*pairs.map(Correspondence::reference).toTypedArray())
    val target = MatOfPoint2f(*pairs.map(Correspondence::live).toTypedArray())
    val mask = Mat()
    try {
        val matrix = Calib3d.findHomography(source, target, Calib3d.RANSAC, 3.0, mask, 900, 0.995)
        try {
            if (matrix.empty()) return null
            val coefficients = DoubleArray(9)
            matrix.get(0, 0, coefficients)
            val warp = Homography(coefficients)
            val flags = ByteArray(pairs.size)
            mask.get(0, 0, flags)
            val inliers = pairs.filterIndexed { index, _ -> flags[index].toInt() != 0 }
            if (inliers.size < minimum) return null
            val errors = inliers.map { distance(warp.project(it.reference), it.live) }.sorted()
            return if (errors[errors.size / 2] <= 2.4) Fit(warp, inliers) else null
        } finally {
            matrix.release()
        }
    } finally {
        source.release()
        target.release()
        mask.release()
    }
}

private fun distance(a: Point, b: Point): Double = hypot(a.x - b.x, a.y - b.y)
