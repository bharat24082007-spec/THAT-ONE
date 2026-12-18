package com.thatone.app

import com.thatone.vision.FrameMatch
import com.thatone.vision.Rejection
import com.thatone.vision.TrackingDisplay
import com.thatone.vision.TrackingState
import com.thatone.vision.UnitPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CameraTrackingTest {
    private val point = UnitPoint(.42, .37)
    private val verdict = FrameMatch.Accepted(point)

    @Test fun assistedModeClearsTheLiveMarkerAndResumeRequiresThreeNewFrames() {
        val tracking = CameraTracking()
        tracking.setRunning(true)
        val first = checkNotNull(tracking.ticket)
        for (time in listOf(100L, 200L, 300L)) tracking.deliver(first, verdict, time, time)
        assertEquals(point, tracking.current(310).point)
        assertEquals(TrackingDisplay(), tracking.setAssisted(true))
        assertNull(tracking.ticket)
        assertNull(tracking.deliver(first, verdict, 320, 330))
        assertNull(tracking.current(340).point)

        tracking.setAssisted(false)
        val resumed = checkNotNull(tracking.ticket)
        assertNotEquals(first, resumed)
        assertNull(tracking.deliver(first, verdict, 350, 350))
        assertNull(tracking.deliver(resumed, verdict, 360, 360)?.point)
        assertNull(tracking.deliver(resumed, verdict, 440, 440)?.point)
        assertEquals(point, tracking.deliver(resumed, verdict, 520, 520)?.point)
    }

    @Test fun lifecycleStopRejectsInFlightResultsAndPreservesAssistedMode() {
        val tracking = CameraTracking()
        tracking.setRunning(true)
        val active = checkNotNull(tracking.ticket)
        tracking.setRunning(false)
        assertNull(tracking.deliver(active, verdict, 100, 101))
        tracking.setRunning(true)
        assertNotEquals(active, tracking.ticket)
        tracking.setAssisted(true)
        tracking.setRunning(false)
        tracking.setRunning(true)
        assertNull(tracking.ticket)
        assertEquals(TrackingDisplay(), tracking.current(101))
    }

    @Test fun staleEvidenceAndAmbiguityNeverReviveAMarker() {
        val tracking = CameraTracking()
        tracking.setRunning(true)
        val ticket = checkNotNull(tracking.ticket)
        for (time in listOf(100L, 200L, 300L)) tracking.deliver(ticket, verdict, time, time)
        assertEquals(TrackingState.Lost, tracking.current(800).state)
        assertNull(tracking.deliver(ticket, verdict, 350, 851)?.point)
        assertEquals(TrackingState.Ambiguous,
            tracking.deliver(ticket, FrameMatch.Rejected(Rejection.Ambiguity), 852, 852)?.state)
        assertNull(tracking.current(853).point)
    }
}
