package com.thatone.vision

import kotlin.math.hypot

data class UnitPoint(val x: Double, val y: Double) {
    fun inBounds(): Boolean = x in 0.0..1.0 && y in 0.0..1.0
    fun distanceTo(other: UnitPoint): Double = hypot(x - other.x, y - other.y)
}

enum class TrackingState { Searching, Matched, Uncertain, Ambiguous, Lost }

enum class Rejection { Features, Geometry, LocalSupport, Appearance, Context, OutsideView, Anchor, Ambiguity }

sealed interface FrameMatch {
    data class Accepted(val point: UnitPoint) : FrameMatch
    data class Rejected(val reason: Rejection) : FrameMatch
}

data class TrackingDisplay(
    val state: TrackingState = TrackingState.Searching,
    val point: UnitPoint? = null,
)

class TrackingGate {
    private var previous: UnitPoint? = null
    private var consecutive = 0
    private var misses = 0
    private var hasMatched = false
    private var lastFrameAt: Long? = null
    private var display = TrackingDisplay()

    fun update(result: FrameMatch, observedAt: Long, now: Long = observedAt): TrackingDisplay {
        current(now)
        if (now - observedAt !in 0 until MAX_AGE_MS ||
            lastFrameAt?.let { observedAt <= it } == true
        ) return display
        lastFrameAt = observedAt
        val point = (result as? FrameMatch.Accepted)?.point?.takeIf(UnitPoint::inBounds)
        if (point == null) {
            previous = null
            consecutive = 0
            misses++
            val hasEvidence = result is FrameMatch.Rejected && result.reason != Rejection.Features
            display = TrackingDisplay(
                when {
                    result is FrameMatch.Rejected && result.reason == Rejection.Ambiguity -> TrackingState.Ambiguous
                    hasMatched && misses >= LOSS_FRAMES -> TrackingState.Lost
                    hasMatched || hasEvidence -> TrackingState.Uncertain
                    else -> TrackingState.Searching
                },
            )
            return display
        }

        val stable = previous?.distanceTo(point)?.let { it <= MAX_STEP } == true
        consecutive = if (stable) consecutive + 1 else 1
        previous = point
        misses = 0
        display = if (consecutive >= LOCK_FRAMES) {
            hasMatched = true
            TrackingDisplay(TrackingState.Matched, point)
        } else {
            TrackingDisplay(TrackingState.Uncertain)
        }
        return display
    }

    fun current(now: Long): TrackingDisplay {
        val observedAt = lastFrameAt ?: return display
        if (now - observedAt >= MAX_AGE_MS) {
            lastFrameAt = null
            previous = null
            consecutive = 0
            misses = 0
            display = TrackingDisplay(if (hasMatched) TrackingState.Lost else TrackingState.Searching)
        }
        return display
    }

    private companion object {
        const val MAX_STEP = 0.09
        const val LOCK_FRAMES = 3
        const val LOSS_FRAMES = 4
        const val MAX_AGE_MS = 500L
    }
}
