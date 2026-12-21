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
 * Prefers Sensor.TYPE_STEP_DETECTOR and gracefully falls back to a peak-filtered accelerometer
 * so it still works when ACTIVITY_RECOGNITION isn't granted or a device lacks a step sensor.
 */
class StepTracker(
    context: Context,
    private val onStepChanged: (count: Int, usingFallback: Boolean) -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private var activeSensor: Sensor? = null
    private var usingFallback = false
    private var running = false
    private var stepCount = 0

    // Accelerometer fallback state
    private var gravity = 9.81f
    private var lastStepTimestampMs = 0L

    fun start(preferDetector: Boolean) {
        if (running) return
        val detector = if (preferDetector) {
            sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
        } else {
            null
        }
        if (detector != null) {
            activeSensor = detector
            usingFallback = false
            running = sensorManager.registerListener(this, detector, SensorManager.SENSOR_DELAY_UI)
        }
        if (!running) {
            val accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            if (accel != null) {
                activeSensor = accel
                usingFallback = true
                running = sensorManager.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME)
            }
        }
        onStepChanged(stepCount, usingFallback)
    }

    fun stop() {
        if (running) {
            sensorManager.unregisterListener(this)
            running = false
            activeSensor = null
        }
    }

    fun reset() {
        stepCount = 0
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
                val x = event.values[0]
                val y = event.values[1]
                val z = event.values[2]
                val magnitude = sqrt(x * x + y * y + z * z)
                gravity = gravity * 0.85f + magnitude * 0.15f
                val delta = abs(magnitude - gravity)
                val now = System.currentTimeMillis()
                if (delta > 2.4f && now - lastStepTimestampMs > 360L) {
                    lastStepTimestampMs = now
                    stepCount += 1
                    onStepChanged(stepCount, true)
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
