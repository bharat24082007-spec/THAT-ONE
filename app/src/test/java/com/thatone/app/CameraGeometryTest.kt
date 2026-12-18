package com.thatone.app

import com.thatone.vision.UnitPoint
import org.junit.Assert.assertEquals
import org.junit.Test

class CameraGeometryTest {
    @Test fun undoesEveryClockwiseBufferRotation() {
        val points = mapOf(
            0 to UnitPoint(0.25, 0.375),
            90 to UnitPoint(0.375, 0.75),
            180 to UnitPoint(0.75, 0.625),
            270 to UnitPoint(0.625, 0.25),
        )
        for ((rotation, expected) in points) {
            assertEquals(expected, rawPoint(UnitPoint(0.25, 0.375), rotation))
        }
    }
}
