package com.thatone.app

import com.thatone.vision.UnitPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CameraGeometryTest {
    @Test fun mapsAsymmetricCropAfterClockwiseRotation() {
        val cropRotations = listOf(
            0 to UnitPoint(0.4, 0.3),
            90 to UnitPoint(0.7, 0.4),
            180 to UnitPoint(0.6, 0.7),
            270 to UnitPoint(0.3, 0.6),
        )
        val uprightCoordinates = listOf(
            UnitPoint(0.3, 0.3),
            UnitPoint(0.7, 0.3),
            UnitPoint(0.7, 0.7),
            UnitPoint(0.3, 0.7),
        )
        for (index in cropRotations.indices) {
            val (degrees, expected) = cropRotations[index]
            val actual = toPreviewPoint(uprightCoordinates[index], degrees, 800, 600, 80, 60, 400, 400)
            assertNotNull(actual)
            assertEquals(expected.x, checkNotNull(actual).x, 1e-6)
            assertEquals(expected.y, actual.y, 1e-6)
        }
    }

    @Test fun rejectsASelectionOutsideTheVisibleCrop() {
        assertNull(toPreviewPoint(UnitPoint(0.96, 0.04), 90, 800, 600, 80, 60, 400, 400))
    }
}
