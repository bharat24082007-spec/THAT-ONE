package com.thatone.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackingGateTest {
    private val hit = FrameMatch.Accepted(UnitPoint(0.5, 0.5))
    private val miss = FrameMatch.Rejected(Rejection.Features)

    @Test fun locksOnlyAfterThreeFreshNearbyHitsAndHidesOnFirstMiss() {
        val gate = TrackingGate()
        assertEquals(TrackingState.Searching, gate.update(miss, 0).state)
        assertEquals(TrackingState.Uncertain, gate.update(hit, 80).state)
        assertNull(gate.update(hit, 160).point)
        assertEquals(TrackingDisplay(TrackingState.Matched, hit.point), gate.update(hit, 240))
        assertEquals(TrackingDisplay(TrackingState.Uncertain), gate.update(miss, 320))
        gate.update(miss, 400)
        gate.update(miss, 480)
        assertEquals(TrackingDisplay(TrackingState.Lost), gate.update(miss, 560))
        gate.update(hit, 640)
        gate.update(hit, 720)
        assertEquals(hit.point, gate.update(hit, 800).point)
    }

    @Test fun hidesAJumpAndWaitsForFreshConfirmation() {
        val gate = TrackingGate()
        repeat(3) { gate.update(hit, it * 80L) }
        val jump = FrameMatch.Accepted(UnitPoint(0.8, 0.5))
        assertEquals(TrackingDisplay(TrackingState.Uncertain), gate.update(jump, 240))
        assertNull(gate.update(jump, 320).point)
        assertEquals(jump.point, gate.update(jump, 400).point)
    }

    @Test fun expiresStaleFramesAndReacquiresFromScratch() {
        val gate = TrackingGate()
        repeat(3) { gate.update(hit, it * 80L) }
        assertEquals(hit.point, gate.current(659).point)
        assertEquals(TrackingDisplay(TrackingState.Lost), gate.current(660))
        assertNull(gate.update(hit, observedAt = 200, now = 700).point)
        assertEquals(TrackingState.Uncertain, gate.update(hit, 710).state)
    }

    @Test fun reportsWeakEvidenceBeforeFirstLockAndNeverShowsItsPosition() {
        val gate = TrackingGate()
        val weak = FrameMatch.Rejected(Rejection.Appearance)
        assertEquals(TrackingDisplay(TrackingState.Uncertain), gate.update(weak, 0))
        assertEquals(TrackingDisplay(TrackingState.Searching), gate.current(500))
    }

    @Test fun ambiguityClearsTheMarkerAndDiscardsOlderObservations() {
        val gate = TrackingGate()
        repeat(3) { gate.update(hit, it * 80L) }
        assertEquals(TrackingDisplay(TrackingState.Ambiguous), gate.update(FrameMatch.Rejected(Rejection.Ambiguity), 240))
        assertEquals(TrackingDisplay(TrackingState.Ambiguous), gate.update(hit, 200, now = 250))
        assertNull(gate.update(hit, 320).point)
        assertNull(gate.update(hit, 400).point)
        assertEquals(hit.point, gate.update(hit, 480).point)
    }
}
