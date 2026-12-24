package com.example.engine

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.sqrt

data class FieldSensorSnapshot(
    val isActive: Boolean = false,
    val hasHardwareSensors: Boolean = false,
    val hasRealSample: Boolean = false,
    val magneticMicroTesla: Float = 0f,
    val pressureHpa: Float = 0f,
    val lightLux: Float = 0f,
    val accelMagnitude: Float = 0f,
    val gyroMagnitude: Float = 0f,
    val proximityCm: Float = 0f,
    val normalizedEnergy: Float = 0f, // strictly 0 until real hardware events arrive
    val availableSensorsLabel: String = "Standby"
)

/**
 * Zero-permission full hardware sensor bridge (Magnetometer, Barometer, Ambient Light,
 * Accelerometer, Gyroscope, Proximity). Emits strictly real hardware telemetry via SENSOR_DELAY_UI.
 */
class FieldSensorBridge(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val magSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
    private val pressSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_PRESSURE)
    private val lightSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_LIGHT)
    private val accelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyroSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val proxSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_PROXIMITY)

    private val _snapshot = MutableStateFlow(FieldSensorSnapshot())
    val snapshot: StateFlow<FieldSensorSnapshot> = _snapshot.asStateFlow()

    private var lastMag = 0f
    private var lastPress = 0f
    private var lastLight = 0f
    private var lastAccel = 0f
    private var lastGyro = 0f
    private var lastProx = 0f

    fun start() {
        val sm = sensorManager
        val names = mutableListOf<String>()
        if (sm != null) {
            listOf(
                magSensor to "Mag",
                pressSensor to "Baro",
                lightSensor to "Light",
                accelSensor to "Accel",
                gyroSensor to "Gyro",
                proxSensor to "Prox"
            ).forEach { (sensor, label) ->
                if (sensor != null) {
                    sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
                    names += label
                }
            }
        }
        val available = names.isNotEmpty()
        _snapshot.value = _snapshot.value.copy(
            isActive = true,
            hasHardwareSensors = available,
            availableSensorsLabel = if (available) names.joinToString(" · ") else "No hardware sensors detected"
        )
    }

    fun stop() {
        runCatching { sensorManager?.unregisterListener(this) }
        _snapshot.value = _snapshot.value.copy(isActive = false, normalizedEnergy = 0f, hasRealSample = false)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return
        val x = event.values.getOrNull(0) ?: 0f
        val y = event.values.getOrNull(1) ?: 0f
        val z = event.values.getOrNull(2) ?: 0f
        when (event.sensor.type) {
            Sensor.TYPE_MAGNETIC_FIELD -> lastMag = sqrt(x * x + y * y + z * z)
            Sensor.TYPE_PRESSURE -> lastPress = x
            Sensor.TYPE_LIGHT -> lastLight = x
            Sensor.TYPE_ACCELEROMETER -> lastAccel = sqrt(x * x + y * y + z * z)
            Sensor.TYPE_GYROSCOPE -> lastGyro = sqrt(x * x + y * y + z * z)
            Sensor.TYPE_PROXIMITY -> lastProx = x
        }
        val magNorm = if (lastMag > 0f) ((lastMag - 25f) / 95f).coerceIn(0f, 1f) else 0f
        val lightNorm = if (lastLight > 0f) (lastLight / 1200f).coerceIn(0f, 1f) else 0f
        val motionNorm = if (lastAccel > 0f) (abs(lastAccel - 9.81f) / 8f).coerceIn(0f, 1f) else 0f
        val gyroNorm = (lastGyro / 4.5f).coerceIn(0f, 1f)
        val energy = (magNorm * 0.38f + lightNorm * 0.22f + motionNorm * 0.25f + gyroNorm * 0.15f).coerceIn(0f, 1f)
        _snapshot.value = _snapshot.value.copy(
            hasRealSample = true,
            magneticMicroTesla = lastMag,
            pressureHpa = lastPress,
            lightLux = lastLight,
            accelMagnitude = lastAccel,
            gyroMagnitude = lastGyro,
            proximityCm = lastProx,
            normalizedEnergy = energy
        )
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
