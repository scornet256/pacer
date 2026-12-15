package net.simoncor.pacer.sensors

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager

data class SensorCheck(val name: String, val present: Boolean)

// What the phone offers for tracking; shown on the Run tab until tracking exists.
fun sensorReport(context: Context): List<SensorCheck> {
    val sensors = context.getSystemService(SensorManager::class.java)
    val pm = context.packageManager
    fun has(type: Int) = sensors?.getDefaultSensor(type) != null
    return listOf(
        SensorCheck("GPS", pm.hasSystemFeature(PackageManager.FEATURE_LOCATION_GPS)),
        SensorCheck("Step detector", has(Sensor.TYPE_STEP_DETECTOR)),
        SensorCheck("Step counter", has(Sensor.TYPE_STEP_COUNTER)),
        SensorCheck("Accelerometer", has(Sensor.TYPE_ACCELEROMETER)),
        SensorCheck("Gyroscope", has(Sensor.TYPE_GYROSCOPE)),
        SensorCheck("Barometer", has(Sensor.TYPE_PRESSURE)),
    )
}
