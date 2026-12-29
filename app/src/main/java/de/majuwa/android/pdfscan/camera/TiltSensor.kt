package de.majuwa.android.pdfscan.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import de.majuwa.android.pdfscan.imaging.tiltDegrees
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** How far the phone is from level. */
class TiltSensor(
    private val context: Context,
) {
    /** In degrees, while collected. Empty on a device without the sensor. */
    fun degrees(): Flow<Double> =
        callbackFlow {
            val manager = context.getSystemService(SensorManager::class.java)
            val gravity = manager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            if (gravity == null) {
                close()
                return@callbackFlow
            }
            val listener =
                object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent) {
                        val (x, y, z) = event.values
                        tiltDegrees(x.toDouble(), y.toDouble(), z.toDouble())?.let { trySend(it) }
                    }

                    override fun onAccuracyChanged(
                        sensor: Sensor,
                        accuracy: Int,
                    ) = Unit
                }
            manager.registerListener(listener, gravity, SensorManager.SENSOR_DELAY_UI)
            awaitClose { manager.unregisterListener(listener) }
        }
}
