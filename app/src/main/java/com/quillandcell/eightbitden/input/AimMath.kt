package com.quillandcell.eightbitden.input

import kotlin.math.roundToInt

/** Touch -> Zapper / mouse maths (pure, unit-tested). */
object AimMath {
    private const val POINTER_MAX = 0x7FFF

    /**
     * Zapper aim for a touch at fraction ([u], [v]) of the picture as shown (0..1). FCEUmm's
     * touchscreen Zapper maps pointer units straight onto the visible (cropped) picture.
     */
    fun zapperPoint(u: Float, v: Float): Pair<Int, Int> = toPointer(u.coerceIn(0f, 1f)) to toPointer(v.coerceIn(0f, 1f))

    /**
     * Super Scope aim for a touch at fraction ([u], [v]) of the picture (0..1). The core maps
     * pointer units to a 256 x 224 picture; with overscan shown the picture has [lines] = 239
     * lines, the extra ones split above and below, so take them out first.
     */
    fun scopePoint(u: Float, v: Float, lines: Int): Pair<Int, Int> {
        val x = u.coerceIn(0f, 1f)
        val y = ((v * lines - (lines - 224) / 2f) / 224f).coerceIn(0f, 1f)
        return toPointer(x) to toPointer(y)
    }

    private fun toPointer(f: Float): Int = (f * (2 * POINTER_MAX) - POINTER_MAX).roundToInt().coerceIn(-POINTER_MAX, POINTER_MAX)
}

/**
 * Turns finger movement (screen pixels) into SNES mouse counts: sliding across the whole
 * picture moves the mouse [countsAcrossPicture] counts. Keeps fractions so slow drags still move.
 */
class MouseTracker(private val countsAcrossPicture: Float = 256f) {
    private var restX = 0f
    private var restY = 0f

    fun move(dxPx: Float, dyPx: Float, pictureWidthPx: Float): Pair<Int, Int> {
        if (pictureWidthPx <= 0f) return 0 to 0
        val scale = countsAcrossPicture / pictureWidthPx
        restX += dxPx * scale
        restY += dyPx * scale
        val ix = restX.toInt()
        val iy = restY.toInt()
        restX -= ix
        restY -= iy
        return ix to iy
    }

    fun reset() { restX = 0f; restY = 0f }
}
