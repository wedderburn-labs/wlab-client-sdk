package org.traccar.client

import kotlin.concurrent.Volatile

/** Whether the phone has ever sent a motion report since the process started. */
class MotionReports {
    @Volatile
    var heard = false
}

/**
 * WLAB: judges stillness from the fixes themselves, for a phone that never sends motion reports.
 *
 * microG, which stands in for Google services on some Huawei phones, answers "success" to a motion request and then
 * sends nothing. Tracking never paused there: a phone lying still all night sent a position every 5 s (22 Dec 2026).
 *
 * It never pauses tracking. Such a phone has no motion report and no geofence to wake it again, so location keeps
 * running and only what is sent thins out: one position when it goes still, then one every heartbeat interval. The
 * first fix that shows movement goes through at once. After any motion report this steps aside for good.
 */
class StillFilter(
    config: Config,
    private val reports: MotionReports,
) : PositionProcessor {

    private val location = config.location
    private val radius = location.movingRadius
    private val on = location.stopDetection && location.heartbeatIntervalSeconds > 0

    private var anchor: Position? = null
    private var still = false
    private var lastSent = 0L

    override suspend fun process(position: Position): Position? {
        val latitude = position.latitude
        val longitude = position.longitude
        if (!on || position.heartbeat || latitude == null || longitude == null) return position
        if (reports.heard) {
            anchor = null
            still = false
            return position
        }
        val from = anchor
        if (from == null || position.time < from.time || showsMovement(from, position, radius)) {
            if (still) Log.log("Moving again, seen from the fixes")
            anchor = position
            still = false
            return position
        }
        if (position.time - from.time < location.stopTimeoutSeconds * 1000L) return position
        if (still && position.time - lastSent < location.heartbeatIntervalSeconds * 1000L) return null
        if (!still) Log.log("Still, seen from the fixes: no motion reports on this phone")
        still = true
        lastSent = position.time
        return position.copy(moving = false)
    }
}
