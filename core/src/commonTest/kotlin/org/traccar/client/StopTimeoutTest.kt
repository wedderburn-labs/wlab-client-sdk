package org.traccar.client

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource

@OptIn(ExperimentalCoroutinesApi::class)
class StopTimeoutTest {

    // The app's own settings.
    private val location = LocationConfig(distanceMeters = 30, intervalSeconds = 15, stopTimeoutSeconds = 120)
    private val fixes = MutableSharedFlow<Position>(extraBufferCapacity = 8)
    private val stoppedAt = mutableListOf<Long>()
    private var doubts = 0

    private fun TestScope.stopTimeout() = StopTimeout(
        backgroundScope, location, fixes, onDoubted = { doubts++ }, timeSource = testTimeSource,
    ) { stoppedAt += testScheduler.currentTime / 1000 }.also { runCurrent() }

    private fun TestScope.fix(speed: Double?, metresNorth: Double = 0.0, accuracy: Double = 5.0) {
        fixes.tryEmit(
            Position(
                latitude = -30.0 + metresNorth / 111_195.0, longitude = 22.0, accuracy = accuracy,
                time = testScheduler.currentTime, speed = speed,
            ),
        )
        runCurrent()
    }

    private fun TestScope.pass(seconds: Int) {
        advanceTimeBy(seconds * 1000L)
        runCurrent()
    }

    @Test
    fun aPhoneLyingStillPausesOnTime() = runTest {
        val timeout = stopTimeout()
        fix(speed = 0.0)
        timeout.still()
        repeat(8) { pass(15); fix(speed = 0.2, metresNorth = it % 2 * 8.0) }
        assertEquals(listOf(120L), stoppedAt)
        assertEquals(0, doubts)
    }

    @Test
    fun noFixesAtAllPausesOnTime() = runTest {
        val timeout = stopTimeout()
        timeout.still()
        pass(119)
        assertEquals(emptyList(), stoppedAt)
        pass(1)
        assertEquals(listOf(120L), stoppedAt)
    }

    /** 23 Dec 2026: "still 96%" 7 s into the drive, 40 km/h when the wait ran out, parked about 110 s later. */
    @Test
    fun aFalseStillReportWhileDrivingDoesNotPauseUntilItHasStopped() = runTest {
        val timeout = stopTimeout()
        pass(7)
        timeout.still()
        var metres = 0.0
        repeat(228 / 3) { pass(3); metres += 33; fix(speed = 11.0, metresNorth = metres) }
        assertEquals(emptyList(), stoppedAt)
        assertEquals(1, doubts)
        repeat(60) { pass(3); fix(speed = 0.0, metresNorth = metres) }
        assertEquals(listOf(7L + 228 + 120), stoppedAt)
    }

    @Test
    fun movementShownOnlyByDistanceCounts() = runTest {
        val timeout = stopTimeout()
        fix(speed = null)
        timeout.still()
        pass(100)
        fix(speed = null, metresNorth = 60.0)
        pass(119)
        assertEquals(emptyList(), stoppedAt)
        pass(1)
        assertEquals(listOf(220L), stoppedAt)
    }

    @Test
    fun anImpreciseFixIsNotMovement() = runTest {
        val timeout = stopTimeout()
        fix(speed = null)
        timeout.still()
        pass(100)
        fix(speed = null, metresNorth = 60.0, accuracy = 45.0)
        pass(20)
        assertEquals(listOf(120L), stoppedAt)
    }

    @Test
    fun movementBeforeTheReportDoesNotHoldItUp() = runTest {
        val timeout = stopTimeout()
        fix(speed = 11.0)
        pass(60)
        timeout.still()
        pass(120)
        assertEquals(listOf(180L), stoppedAt)
        assertEquals(0, doubts)
    }

    @Test
    fun aMovingReportCancelsIt() = runTest {
        val timeout = stopTimeout()
        timeout.still()
        pass(60)
        timeout.cancel()
        pass(600)
        assertEquals(emptyList(), stoppedAt)
        timeout.still()
        pass(120)
        assertEquals(listOf(780L), stoppedAt)
    }
}
