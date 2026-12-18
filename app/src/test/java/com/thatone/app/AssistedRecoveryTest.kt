package com.thatone.app

import com.thatone.vision.UnitPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistedRecoveryTest {
    @Test fun selectedRegionStaysInsideUprightPortraitAndLandscapePhotos() {
        for ((width, height) in listOf(1600 to 900, 800 to 1600)) {
            for (point in listOf(UnitPoint(.5, .5), UnitPoint(.01, .99), UnitPoint(1.0, 0.0))) {
                val region = detailRegion(width, height, point)
                assertTrue(region.left >= 0 && region.left + region.width <= width)
                assertTrue(region.top >= 0 && region.top + region.height <= height)
                assertTrue(region.localPoint(point, width, height).inBounds())
            }
            val center = UnitPoint(.5, .5)
            val region = detailRegion(width, height, center)
            assertEquals(.5, region.localPoint(center, width, height).x, .005)
            assertEquals(.5, region.localPoint(center, width, height).y, .005)
        }
    }
}
