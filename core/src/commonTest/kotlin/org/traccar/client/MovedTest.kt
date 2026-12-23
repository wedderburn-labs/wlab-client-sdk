package org.traccar.client

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MovedTest {

    @Test
    fun aPreciseFixFarEnoughAwayCounts() {
        // About 330 m north.
        assertTrue(movedBeyond(-30.0, 22.0, -29.997, 22.0, 10.0, 100))
    }

    @Test
    fun aCoarseFixOnlyCountsOnceItsErrorIsTakenOff() {
        assertFalse(movedBeyond(-30.0, 22.0, -29.997, 22.0, 500.0, 100))
        assertTrue(movedBeyond(-30.0, 22.0, -29.982, 22.0, 1000.0, 100))
    }

    @Test
    fun stayingPutDoesNotCount() {
        assertFalse(movedBeyond(-30.0, 22.0, -30.0001, 22.0001, 65.0, 100))
    }
}
