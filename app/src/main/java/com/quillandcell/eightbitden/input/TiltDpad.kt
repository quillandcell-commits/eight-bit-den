package com.quillandcell.eightbitden.input

import kotlin.math.abs

/**
 * Tilt the phone to steer: the accelerometer's sideways and forward tilt become D-pad presses.
 * Pure Kotlin (unit-tested); the Android sensor glue lives in ui/emulator/TiltSensor.kt.
 *
 * Works in screen coordinates (x = right, y = down on the current orientation), relative to a
 * neutral pose captured when tilt starts (however the player is holding the phone), with a
 * dead zone and hysteresis so a direction doesn't flicker at the edge.
 */
class TiltDpad(
    /** Tilt (m/s² of gravity along the axis) needed to press a direction. ~2.5 ≈ 15°. */
    private val pressAt: Float = 2.5f,
    /** Tilt below which a pressed direction lets go again. */
    private val releaseAt: Float = 1.6f,
) {
    private var neutralX = Float.NaN
    private var neutralY = Float.NaN
    private var mask = 0

    /** Forget the neutral pose; the next reading becomes "level". */
    fun recalibrate() {
        neutralX = Float.NaN
        neutralY = Float.NaN
        mask = 0
    }

    /**
     * [gx], [gy]: tilt in screen coordinates: positive gx = right edge dipped, positive gy =
     * bottom edge dipped (top tipped up). Returns PadBits (tip the top away = UP, like a marble game).
     */
    fun update(gx: Float, gy: Float): Int {
        if (neutralX.isNaN()) {
            neutralX = gx
            neutralY = gy
        }
        val dx = gx - neutralX
        val dy = gy - neutralY
        mask = axis(dx, PadBits.RIGHT, PadBits.LEFT, mask)
        mask = axis(dy, PadBits.DOWN, PadBits.UP, mask)
        return mask
    }

    private fun axis(d: Float, positive: Int, negative: Int, current: Int): Int {
        var m = current and (positive or negative).inv()
        val held = current and (positive or negative)
        val threshold = if (held != 0) releaseAt else pressAt
        if (abs(d) >= threshold) m = m or (if (d > 0) positive else negative)
        return m
    }

    companion object {
        /**
         * Device-frame accelerometer (x right, y up the phone in portrait) to screen
         * coordinates for a display [rotation] (0, 1 = 90°, 2 = 180°, 3 = 270°).
         * Gravity reads +y when the phone stands upright, so "bottom towards the player" is -y.
         */
        fun toScreen(ax: Float, ay: Float, rotation: Int): Pair<Float, Float> = when (rotation and 3) {
            0 -> -ax to ay
            1 -> ay to -ax
            2 -> ax to -ay
            else -> -ay to ax
        }
    }
}
