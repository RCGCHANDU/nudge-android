package com.nudge.reminders.proof

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Counts steps for Step Proof.
 * Prefers Sensor.TYPE_STEP_DETECTOR and gracefully falls back to a time-normalized
 * peak-filtered accelerometer so it still works when ACTIVITY_RECOGNITION isn't granted
 * or a device lacks a hardware step sensor.
 */
class StepTracker(
    context: Context,
    private val onStepChanged: (count: Int, usingFallback: Boolean) -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private var activeSensor: Sensor? = null
    private var usingFallback = false
    private var running = false
    private var stepCount = 0

    // Accelerometer fallback state
    private var gravity = DEFAULT_GRAVITY
    private var gravityInitialized = false
    private var lastEventTimestampNs = 0L
    private var lastStepTimestampMs = 0L

    val isRunning: Boolean
        get() = running

    fun start(preferDetector: Boolean, initialCount: Int = 0) {
        if (running) return
        val manager = sensorManager
        resetInternalState(initialCount.coerceAtLeast(0))

        if (manager != null) {
            val detector = if (preferDetector) {
                manager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
            } else {
                null
            }
            if (detector != null) {
                val registered = manager.registerListener(this, detector, SensorManager.SENSOR_DELAY_UI)
                if (registered) {
                    activeSensor = detector
                    usingFallback = false
                    running = true
                }
            }
            if (!running) {
                val accel = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
                if (accel != null) {
                    val registered = manager.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME)
                    if (registered) {
                        activeSensor = accel
                        usingFallback = true
                        running = true
                    }
                }
            }
        }

        if (!running) {
            activeSensor = null
            usingFallback = true
        }
        onStepChanged(stepCount, usingFallback)
    }

    fun stop() {
        if (running) {
            sensorManager?.unregisterListener(this)
            running = false
            activeSensor = null
        }
        resetInternalState(0)
    }

    fun reset() {
        resetInternalState(0)
        onStepChanged(stepCount, usingFallback)
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_STEP_DETECTOR -> {
                if (event.values.isNotEmpty() && event.values[0] >= 1.0f) {
                    stepCount += 1
                    onStepChanged(stepCount, false)
                }
            }
            Sensor.TYPE_ACCELEROMETER -> {
                if (event.values.size < 3) return
                val x = event.values[0]
                val y = event.values[1]
                val z = event.values[2]
                val magnitude = sqrt(x * x + y * y + z * z)

                if (!gravityInitialized) {
                    gravity = magnitude
                    gravityInitialized = true
                    lastEventTimestampNs = event.timestamp
                    return
                }

                val rawDtSec = (event.timestamp - lastEventTimestampNs) / 1_000_000_000f
                lastEventTimestampNs = event.timestamp
                val dtSec = rawDtSec.coerceIn(MIN_DT_SEC, MAX_DT_SEC)

                // Time-normalized RC low-pass filter so cutoff (~0.35 Hz) is consistent at 50-200 Hz.
                val alpha = dtSec / (GRAVITY_TIME_CONSTANT_SEC + dtSec)
                gravity += alpha * (magnitude - gravity)

                val delta = abs(magnitude - gravity)
                val nowMs = event.timestamp / 1_000_000L
                val enoughTimeElapsed = lastStepTimestampMs == 0L ||
                    nowMs < lastStepTimestampMs ||
                    (nowMs - lastStepTimestampMs) > MIN_STEP_INTERVAL_MS

                if (delta > STEP_DELTA_THRESHOLD && enoughTimeElapsed) {
                    lastStepTimestampMs = nowMs
                    stepCount += 1
                    onStepChanged(stepCount, true)
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun resetInternalState(initialSteps: Int) {
        stepCount = initialSteps
        gravity = DEFAULT_GRAVITY
        gravityInitialized = false
        lastEventTimestampNs = 0L
        lastStepTimestampMs = 0L
    }

    private companion object {
        const val DEFAULT_GRAVITY = 9.81f
        const val GRAVITY_TIME_CONSTANT_SEC = 0.45f
        const val MIN_DT_SEC = 0.001f
        const val MAX_DT_SEC = 0.25f
        const val STEP_DELTA_THRESHOLD = 2.2f
        const val MIN_STEP_INTERVAL_MS = 380L
    }
}
