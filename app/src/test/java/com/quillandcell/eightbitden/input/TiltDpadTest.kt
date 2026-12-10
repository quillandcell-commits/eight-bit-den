package com.quillandcell.eightbitden.input

import org.junit.Assert.assertEquals
import org.junit.Test

class TiltDpadTest {
    @Test
    fun neutralPoseIsWhereverThePhoneWasHeld() {
        val t = TiltDpad()
        assertEquals(0, t.update(1.0f, 6.0f))           // held tilted: that's "level"
        assertEquals(0, t.update(2.0f, 6.5f))           // small moves: nothing
        assertEquals(PadBits.RIGHT, t.update(4.0f, 6.0f))
        assertEquals(PadBits.LEFT, t.update(-2.0f, 6.0f))
        assertEquals(PadBits.DOWN or PadBits.LEFT, t.update(-2.0f, 9.0f))
        assertEquals(PadBits.UP, t.update(1.0f, 3.0f))
    }

    @Test
    fun hysteresisStopsFlickerAtTheEdge() {
        val t = TiltDpad()
        t.update(0f, 0f)
        assertEquals(PadBits.RIGHT, t.update(2.6f, 0f))  // past 2.5: pressed
        assertEquals(PadBits.RIGHT, t.update(2.0f, 0f))  // between 1.6 and 2.5: stays pressed
        assertEquals(0, t.update(1.5f, 0f))             // below 1.6: released
        assertEquals(0, t.update(2.0f, 0f))             // between: stays released
    }

    @Test
    fun recalibrateAndScreenRotation() {
        val t = TiltDpad()
        t.update(0f, 0f)
        t.recalibrate()
        assertEquals(0, t.update(5f, 5f))
        // Phone flat, right edge dipped (device x reads negative) -> screen right in portrait.
        assertEquals(3f to 0.5f, TiltDpad.toScreen(-3f, 0.5f, 0))
        assertEquals(-1f to 2f, TiltDpad.toScreen(1f, 2f, 0))
        assertEquals(2f to -1f, TiltDpad.toScreen(1f, 2f, 1))
        assertEquals(1f to -2f, TiltDpad.toScreen(1f, 2f, 2))
        assertEquals(-2f to 1f, TiltDpad.toScreen(1f, 2f, 3))
    }
}
