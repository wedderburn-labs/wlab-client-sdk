package org.traccar.client

import kotlin.concurrent.Volatile
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * WLAB: the wait between a "still" report and pausing, checked against the fixes.
 *
 * On 23 Dec 2026 a Samsung in a moving car was reported "still 96%" 7 s after tracking started. The wait ran out at
 * 40 km/h, tracking paused, and the rest of the drive to the stop was lost. Of that phone's 16 pauses in December,
 * the 2 that were wrong had fast fixes to the last second and the 14 that were right had none at all.
 *
 * So the wait counts from the report or from the last fix that shows movement, whichever is later. [onDoubted] is
 * called when a fix has put it off, to ask the phone for a newer report.
 */
internal class StopTimeout(
    private val scope: CoroutineScope,
    location: LocationConfig,
    positions: Flow<Position>,
    private val onDoubted: () -> Unit,
    private val timeSource: TimeSource = TimeSource.Monotonic,
    private val onStopped: suspend () -> Unit,
) {
    private val timeout = location.stopTimeoutSeconds.seconds
    private val radius = location.movingRadius

    private var anchor: Position? = null

    @Volatile
    private var lastMoved: TimeMark? = null

    @Volatile
    private var job: Job? = null

    init {
        scope.launch { positions.collect { seen(it) } }
    }

    fun still() {
        if (job?.isActive == true) return
        Log.log("Stop detection: arming ${timeout.inWholeSeconds}s timeout")
        val reported = timeSource.markNow()
        job = scope.launch {
            var wait = timeout
            while (wait.isPositive()) {
                delay(wait)
                val quiet = lastMoved?.elapsedNow()?.coerceAtMost(reported.elapsedNow()) ?: reported.elapsedNow()
                wait = timeout - quiet
                if (wait.isPositive()) {
                    Log.log("Stop detection: moving by the fixes, waiting ${wait.inWholeSeconds}s more")
                    onDoubted()
                }
            }
            onStopped()
        }
    }

    fun cancel() {
        if (job?.isActive == true) Log.log("Stop detection: cancelled")
        job?.cancel()
        job = null
    }

    private fun seen(position: Position) {
        if (position.latitude == null || position.longitude == null) return
        val from = anchor
        if (from == null) {
            anchor = position
            if ((position.speed ?: 0.0) >= MOVING_SPEED) lastMoved = timeSource.markNow()
        } else if (showsMovement(from, position, radius)) {
            anchor = position
            lastMoved = timeSource.markNow()
        }
    }
}
