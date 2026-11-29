package org.traccar.reactnative

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import com.facebook.react.bridge.ReadableMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.traccar.client.Accuracy
import org.traccar.client.BatchConfig
import org.traccar.client.Config
import org.traccar.client.LocationConfig
import org.traccar.client.NotificationConfig
import org.traccar.client.requestPosition
import org.traccar.client.sharedTracker
import org.traccar.client.startTracking

class TraccarClientSdkModule(
    private val reactContext: ReactApplicationContext,
) : ReactContextBaseJavaModule(reactContext) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun getName() = "TraccarClientSdk"

    override fun invalidate() {
        scope.cancel()
        super.invalidate()
    }

    @ReactMethod
    fun initTracker(config: ReadableMap, promise: Promise) = scope.resolve(promise) {
        sharedTracker(parseConfig(config))
        null
    }

    @ReactMethod
    fun setConfig(config: ReadableMap, promise: Promise) = scope.resolve(promise) {
        sharedTracker()!!.updateConfig(parseConfig(config))
        null
    }

    @ReactMethod
    fun start(promise: Promise) = scope.resolve(promise) {
        sharedTracker()!!.startTracking(reactContext)
        null
    }

    @ReactMethod
    fun stop(promise: Promise) = scope.resolve(promise) {
        sharedTracker()?.stop()
        null
    }

    @ReactMethod
    fun requestPosition(alarm: String?, promise: Promise) = scope.resolve(promise) {
        sharedTracker()?.requestPosition(reactContext, alarm) ?: false
    }

    @ReactMethod
    fun queuePosition(alarm: String?, extras: ReadableMap?, promise: Promise) = scope.resolve(promise) {
        sharedTracker()!!.queuePosition(alarm, parseExtras(extras))
    }

    @ReactMethod
    fun getQueueStatus(promise: Promise) = scope.resolve(promise) {
        val status = sharedTracker()!!.queueStatus()
        Arguments.createMap().apply {
            putInt("queued", status.queued)
            putInt("rejected", status.rejected)
            putInt("queuedAlarms", status.queuedAlarms)
            putInt("rejectedAlarms", status.rejectedAlarms)
        }
    }

    @ReactMethod
    fun isTracking(promise: Promise) = scope.resolve(promise) {
        sharedTracker()?.state?.value?.enabled ?: false
    }

    @ReactMethod
    fun getLogs(promise: Promise) = scope.resolve(promise) {
        val logs = sharedTracker()?.getLogs().orEmpty()
        Arguments.createArray().apply {
            logs.forEach { entry ->
                pushMap(
                    Arguments.createMap().apply {
                        putDouble("time", entry.time.toDouble())
                        putString("message", entry.message)
                    },
                )
            }
        }
    }

    /** Android's own record of why this app's processes ended, newest first. Empty before Android 11. */
    @ReactMethod
    fun getExitReasons(promise: Promise) = scope.resolve(promise) {
        Arguments.createArray().apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val manager = reactContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                manager.getHistoricalProcessExitReasons(null, 0, EXIT_REASONS).forEach { info ->
                    pushMap(
                        Arguments.createMap().apply {
                            putDouble("time", info.timestamp.toDouble())
                            putString("reason", exitReasonName(info.reason))
                            putString("description", info.description)
                            putString("process", info.processName)
                            putInt("importance", info.importance)
                            putInt("status", info.status)
                        },
                    )
                }
            }
        }
    }

    @ReactMethod
    fun clearLogs(promise: Promise) = scope.resolve(promise) {
        sharedTracker()?.clearLogs()
        null
    }

    private fun CoroutineScope.resolve(promise: Promise, block: suspend () -> Any?) {
        launch {
            try {
                promise.resolve(block())
            } catch (e: Throwable) {
                promise.reject(e::class.simpleName ?: "error", e.message, e)
            }
        }
    }

    private fun parseExtras(extras: ReadableMap?): Map<String, String> =
        extras?.toHashMap().orEmpty().mapNotNull { (key, value) -> (value as? String)?.let { key to it } }.toMap()

    @Suppress("UNCHECKED_CAST")
    private fun parseConfig(config: ReadableMap): Config {
        val location = config.getMap("location")!!
        val notification = config.getMap("notification")!!
        val batch = config.getMap("batch")!!
        return Config(
            serverUrl = config.getString("serverUrl")!!,
            headers = config.getMap("headers")?.toHashMap() as? Map<String, String> ?: emptyMap(),
            deviceId = config.getString("deviceId")!!,
            location = LocationConfig(
                accuracy = Accuracy.valueOf(location.getString("accuracy")!!),
                distanceMeters = location.getInt("distanceMeters"),
                intervalSeconds = location.getInt("intervalSeconds"),
                angleDegrees = location.getInt("angleDegrees"),
                stopDetection = location.getBoolean("stopDetection"),
                stopTimeoutSeconds = location.getInt("stopTimeoutSeconds"),
                stationaryRadiusMeters = location.getInt("stationaryRadiusMeters"),
                heartbeatIntervalSeconds = location.getInt("heartbeatIntervalSeconds"),
            ),
            wakeLock = config.getBoolean("wakeLock"),
            buffer = config.getBoolean("buffer"),
            preferPlatformProviders = config.getBoolean("preferPlatformProviders"),
            notification = NotificationConfig(text = notification.getString("text")!!),
            batch = BatchConfig(
                enabled = batch.getBoolean("enabled"),
                maxPositions = batch.getInt("maxPositions"),
                maxBytes = batch.getInt("maxBytes"),
                flushSeconds = batch.getInt("flushSeconds"),
                jitterSeconds = batch.getInt("jitterSeconds"),
            ),
        )
    }
}

private const val EXIT_REASONS = 10

/** The names Android's documentation uses, so a log reads without a lookup table. */
internal fun exitReasonName(reason: Int): String = when (reason) {
    ApplicationExitInfo.REASON_EXIT_SELF -> "exit_self"
    ApplicationExitInfo.REASON_SIGNALED -> "signaled"
    ApplicationExitInfo.REASON_LOW_MEMORY -> "low_memory"
    ApplicationExitInfo.REASON_CRASH -> "crash"
    ApplicationExitInfo.REASON_CRASH_NATIVE -> "crash_native"
    ApplicationExitInfo.REASON_ANR -> "anr"
    ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "initialization_failure"
    ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "permission_change"
    ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "excessive_resource_usage"
    ApplicationExitInfo.REASON_USER_REQUESTED -> "user_requested"
    ApplicationExitInfo.REASON_USER_STOPPED -> "user_stopped"
    ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "dependency_died"
    ApplicationExitInfo.REASON_OTHER -> "other"
    ApplicationExitInfo.REASON_FREEZER -> "freezer"
    ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE -> "package_state_change"
    ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "package_updated"
    else -> "unknown_$reason"
}
