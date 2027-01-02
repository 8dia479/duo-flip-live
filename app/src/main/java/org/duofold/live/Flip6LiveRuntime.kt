package org.duofold.live

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.IBinder
import android.os.SystemClock
import android.view.Choreographer

/** Flip 6 runtime: HAL hinge samples plus a capture-only binder. Display state changes only through the user-switchable dual-panel option. */
internal class Flip6LiveRuntime(context: Context) {
    private val appContext = context.applicationContext
    private val estimator = FlipSamsungHingeEstimator()
    private val sensorManager = appContext.getSystemService(SensorManager::class.java)
    private val hingeSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)
    private var source: FlipSamsungAngleSource? = null
    private var sensorRegistered = false
    @Volatile private var lastAndroidSensorAtMs = 0L
    private var halSuppressedByAndroidSensor = false
    private val grade = FlipPublicSensorGrade()
    private var reportedFine = false
    private var lastHalAtMs = 0L
    private var lastEstimate = Float.NaN
    private var halFramePosted = false

    private val hingeListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val raw = event.values.firstOrNull() ?: return
            if (!raw.isFinite() || raw !in 0f..180f) return
            source?.setPolling(true)
            source?.updatePanelAngle(raw)
            val fine = grade.add(raw, event.timestamp)
            if (fine != reportedFine) {
                reportedFine = fine
                RecoveryLog.add("Flip public hinge sensor is fine-grained; using it directly")
            }
            val now = SystemClock.elapsedRealtime()
            // A sensor that only reports postures such as 0/90/180 must not override the HAL.
            if (!fine && lastHalAtMs > 0L && now - lastHalAtMs <= HAL_ACTIVE_MS) return
            LiveAngles.coarseSensor = !fine
            lastAndroidSensorAtMs = if (fine) now else 0L
            halSuppressedByAndroidSensor = fine
            // TYPE_HINGE_ANGLE is already the system's fused physical hinge
            // reading. Do not run it through the HAL spike-confirmation estimator:
            // that estimator intentionally waits for a second sample on large
            // jumps, which makes a fast clamshell close visibly trail by a poll.
            // The renderer applies its own short, bounded frame interpolation.
            LiveAngles.publishExternalAngle(raw)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    /** HAL samples are roughly 10 degrees apart; evaluate the estimate on every display frame. */
    private val halFrame = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            halFramePosted = false
            if (source == null || halSuppressedByAndroidSensor) return
            publishEstimate()
            if (SystemClock.elapsedRealtime() - lastHalAtMs <= HAL_ACTIVE_MS) postHalFrame()
        }
    }

    private fun postHalFrame() {
        if (halFramePosted) return
        halFramePosted = true
        Choreographer.getInstance().postFrameCallback(halFrame)
    }

    private fun publishEstimate() {
        val value = estimator.estimate(SystemClock.elapsedRealtimeNanos())
        // Unchanged values are not republished, so a resting hinge still ages out normally.
        if (!value.isFinite() || (lastEstimate.isFinite() && kotlin.math.abs(value - lastEstimate) < .02f)) return
        lastEstimate = value
        LiveAngles.publishExternalAngle(value)
    }

    fun start() {
        if (source != null) return
        estimator.reset()
        lastAndroidSensorAtMs = 0L
        halSuppressedByAndroidSensor = false
        val next = FlipSamsungAngleSource(
            appContext,
            onReading = { reading ->
                val sensorAge = SystemClock.elapsedRealtime() - lastAndroidSensorAtMs
                if (lastAndroidSensorAtMs == 0L || sensorAge > ANDROID_SENSOR_GRACE_MS) {
                    if (halSuppressedByAndroidSensor) {
                        estimator.reset()
                        halSuppressedByAndroidSensor = false
                    }
                    estimator.add(reading.angle, reading.timestampNanos, reading.source)
                    lastHalAtMs = SystemClock.elapsedRealtime()
                    LiveAngles.coarseSensor = false
                    lastEstimate = Float.NaN
                    publishEstimate()
                    postHalFrame()
                }
            },
            onStatus = { message ->
                if (!LiveAngles.fresh()) LiveAngles.status = message
            },
            onDiagnostics = { message -> LiveAngles.handoffStatus = message },
            onCaptureBinder = { binder: IBinder -> LiveAngles.setExternalCaptureBinder(binder) },
            panelControl = appContext.getSharedPreferences("standalone", 0).getBoolean("flip_dual_panels", true)
        )
        source = next
        next.start()
        val sensor = hingeSensor
        sensorRegistered = sensor != null && sensorManager?.registerListener(
            hingeListener, sensor, SensorManager.SENSOR_DELAY_GAME
        ) == true
        LiveAngles.readerDiagnostics = if (sensorRegistered) {
            "Android TYPE_HINGE_ANGLE active; Samsung HAL retained as fallback"
        } else if (sensor == null) {
            "Android TYPE_HINGE_ANGLE unavailable; using Samsung HAL log reader"
        } else {
            "Android TYPE_HINGE_ANGLE registration failed; using Samsung HAL log reader"
        }
        RecoveryLog.add(LiveAngles.readerDiagnostics)
    }

    /** Stay connected while asleep so unfolding is noticed at once. */
    fun setAsleep(asleep: Boolean) { source?.setPolling(!asleep) }

    fun reconnectShizuku(reason: String) {
        source?.reconnectNow(reason)
    }

    private companion object {
        const val ANDROID_SENSOR_GRACE_MS = 1_500L
        const val HAL_ACTIVE_MS = 1_500L
    }

    fun stop(message: String) {
        if (sensorRegistered) sensorManager?.unregisterListener(hingeListener)
        sensorRegistered = false
        Choreographer.getInstance().removeFrameCallback(halFrame)
        halFramePosted = false
        lastHalAtMs = 0L
        lastEstimate = Float.NaN
        LiveAngles.coarseSensor = false
        lastAndroidSensorAtMs = 0L
        halSuppressedByAndroidSensor = false
        val previous = source
        source = null
        previous?.stop()
        estimator.reset()
        LiveAngles.setExternalCaptureBinder(null)
        LiveAngles.clearExternalAngle(message)
    }
}
