package com.lucky.multilock

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

// FEATURE 3: Flip-to-Hide & Proximity Panic Sensor Manager
class SensorPanicManager(private val context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val proximitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY)
    private val accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var isRegistered = false

    // Start listening to Flip-down & Proximity cover events
    fun startListening() {
        if (isRegistered) return
        proximitySensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
        accelerometer?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
        isRegistered = true
    }

    // Stop listening when screen is inactive
    fun stopListening() {
        if (!isRegistered) return
        sensorManager.unregisterListener(this)
        isRegistered = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        val type = event.sensor.type

        // Proximity sensor covered (Hand placed close over phone)
        if (type == Sensor.TYPE_PROXIMITY) {
            val distance = event.values[0]
            val maxRange = event.sensor.maximumRange
            if (distance < maxRange && distance < 2.0f) {
                // Trigger instant panic lock!
                PanicBus.trigger()
            }
        }

        // Flip-to-hide: Phone turned upside down / face down (Z axis gravity negative)
        if (type == Sensor.TYPE_ACCELEROMETER) {
            val zAxis = event.values[2]
            if (zAxis < -8.5f) {
                // Phone placed face down -> Trigger instant panic lock!
                PanicBus.trigger()
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
