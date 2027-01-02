package org.duofold.live

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.SystemClock
import android.util.Log
import rikka.shizuku.Shizuku

/** Reads Samsung's hinge-only sensor HAL log stream through an authorised Shizuku user service. */
internal class FlipSamsungAngleSource(
    context: Context,
    private val onReading: (Reading) -> Unit,
    private val onStatus: (String) -> Unit,
    private val onDiagnostics: (String) -> Unit,
    private val onCaptureBinder: (IBinder) -> Unit = {},
    /** Null for read-only screens; the live runtime passes the user's dual-panel choice. */
    private val panelControl: Boolean? = null,
) {
    data class Reading(
        val angle: Float,
        val timestampNanos: Long,
        val source: Int,
        val sequence: Long,
    ) {
        val sourceName: String
            get() = when (source) {
                FlipSensorHalParser.SOURCE_FOLDING -> "folding_angle"
                FlipSensorHalParser.SOURCE_LID -> "lid_angle_fusion"
                FlipSensorHalParser.SOURCE_SHUT -> "Hall device_mode"
                else -> "unknown"
            }
    }

    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var args: Shizuku.UserServiceArgs? = null
    private var binder: IBinder? = null
    private var binding = false
    @Volatile private var active = false
    @Volatile private var polling = true
    private var workerThread: HandlerThread? = null
    private var worker: Handler? = null
    private var lastSequence = 0L
    private var lastState = ""
    private var startedAtMs = 0L
    private var lastStatusAtMs = 0L
    private var lastDiagnostics = ""
    private var lastPanelState = ""
    private var reconnectAttempt = 0
    private var consecutiveReadFailures = 0
    @Volatile private var pendingPanelAngle = Float.NaN
    private val panelStateUpdate = Runnable { sendPanelStateAngle(pendingPanelAngle) }
    private val reconnect = Runnable {
        if (active && binder == null && !binding) connect()
    }
    private val timeout = Runnable {
        if (active && binding && binder == null) {
            releaseBinding(users.size <= 1)
            scheduleReconnect(appContext.getString(R.string.flip_hal_bind_timeout))
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            main.removeCallbacks(timeout)
            binding = false
            if (!active) {
                releaseBinding(users.isEmpty())
                return
            }
            binder = service
            reconnectAttempt = 0
            consecutiveReadFailures = 0
            ensureWorker()
            worker?.post {
                val started = transact(FlipSensorHalReader.CMD_START) != null
                val capture = if (started) requestCaptureBinder() else null
                main.post {
                    if (!active) return@post
                    if (capture != null) onCaptureBinder(capture)
                    onStatus(appContext.getString(
                        if (started) R.string.flip_hal_waiting else R.string.flip_hal_start_failed
                    ))
                    if (!started) disconnectAndRetry("Shizuku user service did not start")
                }
                if (started) {
                    panelControl?.let { sendPanelControl(service, it) }
                    if (pendingPanelAngle.isFinite()) sendPanelStateAngle(pendingPanelAngle)
                    worker?.post(poll)
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            main.post {
                if (!active) {
                    releaseBinding(users.isEmpty())
                    return@post
                }
                disconnectAndRetry(appContext.getString(R.string.flip_hal_disconnected))
            }
        }
    }

    private val poll = object : Runnable {
        override fun run() {
            if (!active || !polling || binder == null) return
            val result = transact(FlipSensorHalReader.CMD_READ)
            if (result == null) {
                consecutiveReadFailures++
                if (consecutiveReadFailures >= MAX_READ_FAILURES) {
                    main.post { if (active) disconnectAndRetry(appContext.getString(R.string.flip_hal_read_failed)) }
                } else {
                    main.post { if (active) onStatus(appContext.getString(R.string.flip_hal_read_failed)) }
                    worker?.postDelayed(this, POLL_INTERVAL_MS)
                }
                return
            }
            consecutiveReadFailures = 0
            val phase = result.getInt("coverPhase")
            if (phase != FlipCoverOrientation.phase) main.post {
                if (active && polling) FlipCoverOrientation.markPhase(phase, appContext
                    .getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(1)?.rotation ?: -1)
            }
            val diagnostics = buildString {
                append(result.getString("recentLines").orEmpty())
                val panelState = result.getString("panelState").orEmpty()
                if (panelState != lastPanelState) {
                    lastPanelState = panelState
                    RecoveryLog.add("Flip panel: $panelState")
                }
                if (panelState.isNotBlank()) {
                    if (isNotEmpty()) append('\n')
                    append("Panel state: ").append(panelState)
                }
            }
            if (diagnostics.isNotBlank() && diagnostics != lastDiagnostics) {
                lastDiagnostics = diagnostics
                main.post { if (active) onDiagnostics(diagnostics) }
            }
            val state = result.getString("state", "unknown")
            val logLines = result.getLong("logLines")
            val parsedLines = result.getLong("parsedLines")
            val staleLines = result.getLong("staleLines")
            val ageMs = result.getLong("ageMs", -1L)
            val nowMs = SystemClock.elapsedRealtime()
            val message = when {
                state.startsWith("reader error") -> appContext.getString(R.string.flip_hal_logcat_error)
                state == "log reader ended" -> appContext.getString(R.string.flip_hal_logcat_ended)
                parsedLines > 0L -> appContext.getString(
                    R.string.flip_hal_stats, parsedLines, logLines, ageMs.coerceAtLeast(0L)
                )
                logLines > 0L -> appContext.getString(
                    R.string.flip_hal_unparsed, logLines, staleLines
                )
                state == "listening" && nowMs - startedAtMs >= NO_LOG_NOTICE_MS ->
                    appContext.getString(R.string.flip_hal_no_lines)
                state == "listening" -> appContext.getString(R.string.flip_hal_waiting)
                else -> null
            }
            val stateChanged = state != lastState
            if (message != null && (stateChanged || nowMs - lastStatusAtMs >= STATUS_INTERVAL_MS)) {
                lastState = state
                lastStatusAtMs = nowMs
                main.post { if (active) onStatus(message) }
            }

            val sequence = result.getLong("sequence")
            val angle = result.getFloat("angle", Float.NaN)
            val timestamp = result.getLong("timestampNanos")
            val source = result.getInt("source", -1)
            if (sequence > lastSequence && angle.isFinite() && timestamp > 0L) {
                lastSequence = sequence
                val reading = Reading(angle, timestamp, source, sequence)
                main.post { if (active) onReading(reading) }
            }
            worker?.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    /** While the phone sleeps the shell-side reader keeps listening; only this app stops polling it. */
    fun setPolling(value: Boolean) {
        if (polling == value) return
        polling = value
        worker?.removeCallbacks(poll)
        if (value) worker?.post(poll) else main.post { FlipCoverOrientation.markPhase(FlipCoverCurtain.NORMAL) }
    }

    fun start() {
        if (active || binding) return
        active = true
        users.add(this)
        reconnectAttempt = 0
        consecutiveReadFailures = 0
        lastSequence = 0L
        lastState = ""
        lastDiagnostics = ""
        startedAtMs = SystemClock.elapsedRealtime()
        lastStatusAtMs = 0L
        connect()
    }

    private fun connect() {
        if (!active || binding || binder != null) return
        when {
            !runCatching { Shizuku.pingBinder() }.getOrDefault(false) -> {
                scheduleReconnect(appContext.getString(R.string.flip_hal_shizuku_off))
                return
            }
            runCatching { Shizuku.checkSelfPermission() }.getOrDefault(-1)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED -> {
                scheduleReconnect(appContext.getString(R.string.flip_hal_permission_needed))
                return
            }
        }
        binding = true
        onStatus(appContext.getString(R.string.flip_hal_connecting))
        val nextArgs = Shizuku.UserServiceArgs(
            ComponentName(appContext, FlipSensorHalReader::class.java)
        ).daemon(false).processNameSuffix("flip_sensor_hal")
            .debuggable(BuildConfig.DEBUG).version(BuildConfig.VERSION_CODE)
        args = nextArgs
        main.removeCallbacks(timeout)
        main.postDelayed(timeout, BIND_TIMEOUT_MS)
        try {
            Shizuku.bindUserService(nextArgs, connection)
        } catch (error: Exception) {
            main.removeCallbacks(timeout)
            releaseBinding(users.size <= 1)
            Log.w(TAG, "Could not bind Samsung hinge reader", error)
            scheduleReconnect(appContext.getString(R.string.flip_hal_bind_failed))
        }
    }

    private fun scheduleReconnect(message: String) {
        if (!active) return
        onStatus(message)
        main.removeCallbacks(timeout)
        main.removeCallbacks(reconnect)
        val delay = FlipReconnectPolicy.delayMs(reconnectAttempt++)
        RecoveryLog.add("Flip Shizuku reconnect scheduled in ${delay}ms: $message")
        main.postDelayed(reconnect, delay)
    }

    private fun disconnectAndRetry(message: String) {
        if (!active) return
        main.removeCallbacks(timeout)
        main.removeCallbacks(reconnect)
        releaseBinding(removeService = true)
        consecutiveReadFailures = 0
        scheduleReconnect(message)
    }

    /** Called when Shizuku's manager binder is received/dead; keep the public hinge sensor running. */
    fun reconnectNow(reason: String) {
        main.post { if (active) disconnectAndRetry(reason) }
    }

    /** Keeps the Shizuku device-state controller in sync with the public Android hinge sensor. */
    fun updatePanelAngle(angle: Float) {
        if (panelControl != true || !angle.isFinite() || angle !in 0f..180f) return
        pendingPanelAngle = angle
        val currentWorker = worker ?: return
        currentWorker.removeCallbacks(panelStateUpdate)
        currentWorker.post(panelStateUpdate)
    }

    private fun sendPanelStateAngle(angle: Float) {
        if (!angle.isFinite() || angle !in 0f..180f) return
        val remote = binder ?: return
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(FlipSensorHalReader.DESCRIPTOR)
            data.writeFloat(angle)
            if (!remote.transact(FlipSensorHalReader.CMD_UPDATE_PANEL_ANGLE, data, reply, 0)) return
            reply.readException()
        } catch (error: Exception) {
            Log.w(TAG, "Could not forward Android hinge sensor angle", error)
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    fun stop() {
        main.removeCallbacks(timeout)
        main.removeCallbacks(reconnect)
        active = false
        users.remove(this)
        worker?.removeCallbacks(poll)
        // Every screen and the live runtime share one Shizuku process. Only the last user may
        // remove it; removal makes the service restore the panel state before it exits.
        val last = users.isEmpty()
        val remote = binder
        if (!last && panelControl != null && remote != null) worker?.post { sendPanelControl(remote, false) }
        releaseBinding(last)
    }

    private fun sendPanelControl(remote: IBinder, enabled: Boolean) {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(FlipSensorHalReader.DESCRIPTOR)
            data.writeInt(if (enabled) 1 else 0)
            if (remote.transact(FlipSensorHalReader.CMD_SET_PANEL_CONTROL, data, reply, 0)) reply.readException()
        } catch (error: Exception) {
            Log.w(TAG, "Could not set dual-panel control", error)
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun ensureWorker() {
        if (worker != null) return
        val thread = HandlerThread("duo-flip-hal-poll")
        thread.start()
        workerThread = thread
        worker = Handler(thread.looper)
    }

    private fun requestCaptureBinder(): IBinder? {
        val remote = binder ?: return null
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(FlipSensorHalReader.DESCRIPTOR)
            if (!remote.transact(FlipSensorHalReader.CMD_CAPTURE_BINDER, data, reply, 0)) return null
            reply.readException()
            reply.readStrongBinder()
        } catch (error: Exception) {
            Log.w(TAG, "Could not obtain capture-only binder", error)
            null
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun transact(code: Int): Bundle? {
        val remote = binder ?: return null
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(FlipSensorHalReader.DESCRIPTOR)
            if (!remote.transact(code, data, reply, 0)) return null
            reply.readException()
            if (code == FlipSensorHalReader.CMD_READ) {
                @Suppress("DEPRECATION")
                reply.readBundle(FlipSamsungAngleSource::class.java.classLoader)
            } else Bundle()
        } catch (error: Exception) {
            Log.w(TAG, "Samsung hinge reader transaction $code failed", error)
            null
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    /** Without [removeService] the shared process keeps running for its other users. */
    private fun releaseBinding(removeService: Boolean) {
        main.post { FlipCoverOrientation.markPhase(FlipCoverCurtain.NORMAL) }
        val previousArgs = args
        args = null
        binder = null
        if (removeService && previousArgs != null) {
            runCatching { Shizuku.unbindUserService(previousArgs, connection, true) }
                .onFailure { Log.w(TAG, "Could not unbind Samsung hinge reader", it) }
        }
        workerThread?.quitSafely()
        workerThread = null
        worker = null
        binding = false
    }

    private companion object {
        /** Started sources in this process; main thread only. */
        val users = HashSet<FlipSamsungAngleSource>()
        const val TAG = "DuoFlipHinge"
        const val POLL_INTERVAL_MS = 20L
        const val BIND_TIMEOUT_MS = 10_000L
        const val NO_LOG_NOTICE_MS = 3_000L
        const val STATUS_INTERVAL_MS = 1_000L
        const val MAX_READ_FAILURES = 8
    }
}
