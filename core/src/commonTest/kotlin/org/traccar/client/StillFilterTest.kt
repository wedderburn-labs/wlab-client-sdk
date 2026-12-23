package org.traccar.client

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

class StillFilterTest {

    // The app's own settings.
    private val config = Config(
        serverUrl = "https://example.test",
        deviceId = "d",
        location = LocationConfig(
            accuracy = Accuracy.HIGH,
            distanceMeters = 30,
            intervalSeconds = 15,
            angleDegrees = 30,
            stopTimeoutSeconds = 120,
            heartbeatIntervalSeconds = 900,
        ),
    )
    private val reports = MotionReports()
    private val filter = StillFilter(config, reports)

    /** The two places the Huawei took turns between, all night, on 23 Dec 2026. */
    private fun network(second: Int) = Position(
        latitude = -30.0, longitude = 22.0, accuracy = 10.7, time = second * 1000L, speed = 0.0, bearing = 195.7,
    )
    private fun gps(second: Int) = Position(
        latitude = -29.99998104, longitude = 22.00000592, accuracy = 12.98, time = second * 1000L, speed = 0.0, bearing = 15.7,
    )
    private fun at(second: Int, metresNorth: Double, speed: Double? = null, accuracy: Double = 10.0) = Position(
        latitude = -30.0 + metresNorth / 111_195.0, longitude = 22.0, accuracy = accuracy, time = second * 1000L, speed = speed,
    )

    @Test
    fun aStillNightSendsOneEveryFifteenMinutes() = runTest {
        val sent = (0 until 8 * 3600 step 10).flatMap { listOf(network(it), gps(it)) }.mapNotNull { filter.process(it) }
        val afterStopping = sent.filter { it.time >= 120_000 }
        assertEquals(32, afterStopping.size)
        afterStopping.forEach { assertEquals(false, it.moving) }
        afterStopping.zipWithNext { a, b -> assertEquals(900_000L, b.time - a.time) }
    }

    @Test
    fun nothingIsHeldBackBeforeTheStopTimeout() = runTest {
        for (second in 0 until 120 step 10) assertNotNull(filter.process(network(second)))
    }

    private suspend fun goStill() {
        for (second in 0..300 step 10) filter.process(at(second, 0.0, 0.0))
        assertNull(filter.process(at(310, 0.0, 0.0)))
    }

    @Test
    fun ridingOffGoesThroughOnTheFirstFix() = runTest {
        goStill()
        val first = assertNotNull(filter.process(at(320, 8.0, 5.0)))
        assertNull(first.moving)
        assertNotNull(filter.process(at(330, 60.0, 5.0)))
    }

    @Test
    fun movingWithoutASpeedIsSeenFromTheDistance() = runTest {
        goStill()
        assertNull(filter.process(at(320, 35.0)))
        assertNotNull(filter.process(at(330, 45.0)))
    }

    @Test
    fun aRiderWithOnlyRoughFixesIsNotHidden() = runTest {
        goStill()
        assertNotNull(filter.process(at(320, 100.0, accuracy = 2000.0)))
    }

    @Test
    fun aSlowWalkIsNeverStill() = runTest {
        // 0.6 m/s, uphill with a bike: 72 m in the stop timeout.
        for (second in 0..3600 step 10) {
            assertFalse(filter.process(at(second, second * 0.6))?.moving == false, "at $second s")
        }
    }

    @Test
    fun aPhoneThatSendsMotionReportsIsLeftAlone() = runTest {
        reports.heard = true
        for (second in 0..3600 step 10) assertNotNull(filter.process(network(second)))
    }

    @Test
    fun aFirstReportEndsIt() = runTest {
        goStill()
        reports.heard = true
        assertNotNull(filter.process(at(320, 0.0, 0.0)))
    }

    @Test
    fun aClockSetBackDoesNotSilenceIt() = runTest {
        goStill()
        assertNotNull(filter.process(at(1, 0.0, 0.0).copy(time = -5_000)))
    }

    @Test
    fun heartbeatsPass() = runTest {
        goStill()
        assertNotNull(filter.process(at(320, 0.0).copy(heartbeat = true)))
    }
}
