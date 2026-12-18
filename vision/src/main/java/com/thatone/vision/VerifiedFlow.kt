package com.thatone.vision

import org.opencv.core.Mat
import org.opencv.core.MatOfByte
import org.opencv.core.MatOfFloat
import org.opencv.core.MatOfPoint2f
import org.opencv.video.Video
import kotlin.math.hypot

/** A short-lived pose proposal. The current frame still has to pass the scene and appearance checks. */
internal class VerifiedFlow {
    private var keyframe: Mat? = null
    private var points: List<Correspondence> = emptyList()
    private var framesSinceSeed = 0

    fun seed(frame: Mat, accepted: List<Correspondence>) {
        reset()
        if (accepted.size < 8) return
        keyframe = frame.clone()
        points = accepted.take(48)
    }

    fun follow(frame: Mat): Fit? {
        val previous = keyframe ?: return null
        if (++framesSinceSeed > 2 || previous.size() != frame.size()) return null
        val input = MatOfPoint2f(*points.map(Correspondence::live).toTypedArray())
        val moved = MatOfPoint2f()
        val returned = MatOfPoint2f()
        val forward = MatOfByte()
        val backward = MatOfByte()
        val errors = MatOfFloat()
        try {
            Video.calcOpticalFlowPyrLK(previous, frame, input, moved, forward, errors)
            Video.calcOpticalFlowPyrLK(frame, previous, moved, returned, backward, errors)
            val movedPoints = moved.toArray()
            val returnPoints = returned.toArray()
            val went = forward.toArray()
            val cameBack = backward.toArray()
            val verified = points.indices.mapNotNull { index ->
                val source = points[index]
                val roundTrip = returnPoints[index]
                if (went[index].toInt() == 0 || cameBack[index].toInt() == 0 ||
                    hypot(roundTrip.x - source.live.x, roundTrip.y - source.live.y) > 1.0
                ) null else Correspondence(source.reference, movedPoints[index])
            }
            if (verified.size * 2 < points.size) return null
            return fit(verified, minimum = 8)
        } finally {
            input.release()
            moved.release()
            returned.release()
            forward.release()
            backward.release()
            errors.release()
        }
    }

    fun reset() {
        keyframe?.release()
        keyframe = null
        points = emptyList()
        framesSinceSeed = 0
    }
}
