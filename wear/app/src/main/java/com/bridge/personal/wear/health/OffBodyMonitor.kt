package com.bridge.personal.wear.health

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * Hardware Off-Body detector (Exynos W1000 Sensor Hub).
 * Runs with zero optical LED usage and debounces brief strap shifts by 3 seconds.
 */
class OffBodyMonitor(
    context: Context,
    private val onOffWristChanged: (Boolean) -> Unit
) : SensorEventListener {

    companion object {
        private const val TAG = "OffBodyMonitor"
        private const val OFF_WRIST_DEBOUNCE_MS = 3_000L
    }

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val offBodySensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_LOW_LATENCY_OFFBODY_DETECT)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    var isOnWrist: Boolean = true
        private set

    @Volatile
    var isSensorSupported: Boolean = offBodySensor != null
        private set

    private var offWristDebounceRunnable: Runnable? = null

    fun start() {
        val sensor = offBodySensor
        if (sensor == null) {
            isSensorSupported = false
            isOnWrist = true
            Log.i(TAG, "TYPE_LOW_LATENCY_OFFBODY_DETECT not available; defaulting to on-wrist")
            return
        }
        isSensorSupported = true
        sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        Log.i(TAG, "Hardware Off-Body monitor started")
    }

    fun stop() {
        offWristDebounceRunnable?.let { mainHandler.removeCallbacks(it) }
        offWristDebounceRunnable = null
        if (offBodySensor != null) {
            runCatching { sensorManager.unregisterListener(this) }
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val value = event.values.firstOrNull() ?: return
        val onWristNow = value >= 1.0f
        if (onWristNow) {
            offWristDebounceRunnable?.let { mainHandler.removeCallbacks(it) }
            offWristDebounceRunnable = null
            if (!isOnWrist) {
                isOnWrist = true
                Log.i(TAG, "Watch ON WRIST")
                mainHandler.post { onOffWristChanged(true) }
            }
        } else {
            if (isOnWrist && offWristDebounceRunnable == null) {
                val r = Runnable {
                    offWristDebounceRunnable = null
                    if (isOnWrist) {
                        isOnWrist = false
                        Log.i(TAG, "Watch OFF WRIST (debounced)")
                        onOffWristChanged(false)
                    }
                }
                offWristDebounceRunnable = r
                mainHandler.postDelayed(r, OFF_WRIST_DEBOUNCE_MS)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
