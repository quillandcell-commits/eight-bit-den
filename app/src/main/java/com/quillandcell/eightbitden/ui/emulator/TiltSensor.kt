package com.quillandcell.eightbitden.ui.emulator

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.quillandcell.eightbitden.input.TiltDpad

/** While [enabled], tilting the phone presses the D-pad ([onMask] gets PadBits; 0 when off). */
@Composable
fun TiltDpadEffect(enabled: Boolean, onMask: (Int) -> Unit) {
    val context = LocalContext.current
    val currentOnMask by rememberUpdatedState(onMask)
    DisposableEffect(enabled) {
        if (!enabled) {
            currentOnMask(0)
            return@DisposableEffect onDispose { }
        }
        val sensors = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sensors?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val tilt = TiltDpad()
        @Suppress("DEPRECATION")
        val display = (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay
        var last = -1
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val rotation = when (display?.rotation) {
                    Surface.ROTATION_90 -> 1
                    Surface.ROTATION_180 -> 2
                    Surface.ROTATION_270 -> 3
                    else -> 0
                }
                val (gx, gy) = TiltDpad.toScreen(event.values[0], event.values[1], rotation)
                val mask = tilt.update(gx, gy)
                if (mask != last) {
                    last = mask
                    currentOnMask(mask)
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (sensor != null) sensors?.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        onDispose {
            sensors?.unregisterListener(listener)
            currentOnMask(0)
        }
    }
}
