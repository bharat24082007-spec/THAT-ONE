package com.thatone.app

import com.thatone.vision.FrameMatch
import com.thatone.vision.TrackingDisplay
import com.thatone.vision.TrackingGate

/** The UI controls the mode. The camera worker only reads the current ticket. */
internal class CameraTracking {
    private var gate = TrackingGate()
    private var generation = 0L
    private var running = false
    private var assisted = false

    @Volatile
    var ticket: Long? = null
        private set

    fun setRunning(value: Boolean): TrackingDisplay {
        running = value
        return invalidate()
    }

    fun setAssisted(value: Boolean): TrackingDisplay {
        assisted = value
        return invalidate()
    }

    fun deliver(frameTicket: Long, match: FrameMatch, observedAt: Long, now: Long): TrackingDisplay? =
        if (frameTicket == ticket) gate.update(match, observedAt, now) else null

    fun current(now: Long): TrackingDisplay =
        if (ticket == null) TrackingDisplay() else gate.current(now)

    private fun invalidate(): TrackingDisplay {
        gate = TrackingGate()
        generation++
        ticket = generation.takeIf { running && !assisted }
        return TrackingDisplay()
    }
}
