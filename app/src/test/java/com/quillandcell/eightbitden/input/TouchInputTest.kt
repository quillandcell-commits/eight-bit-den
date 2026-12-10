package com.quillandcell.eightbitden.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class TouchInputTest {

    // ---------------------------------------------------------------- D-pad ------------------
    private fun dpadAt(angleDeg: Double, assist: Boolean, distance: Float = 60f): Int {
        val rad = Math.toRadians(angleDeg)
        return PadMath.dpad((cos(rad) * distance).toFloat(), (sin(rad) * distance).toFloat(), 75f, assist)
    }

    @Test
    fun dpadEightWays() {
        assertEquals(PadBits.RIGHT, dpadAt(0.0, false))
        assertEquals(PadBits.DOWN, dpadAt(90.0, false))
        assertEquals(PadBits.LEFT, dpadAt(180.0, false))
        assertEquals(PadBits.UP, dpadAt(270.0, false))
        assertEquals(PadBits.RIGHT or PadBits.DOWN, dpadAt(45.0, false))
        assertEquals(PadBits.LEFT or PadBits.UP, dpadAt(225.0, false))
        assertEquals(PadBits.RIGHT or PadBits.UP, dpadAt(-45.0, false))
    }

    @Test
    fun dpadDeadZoneInTheMiddle() {
        assertEquals(0, PadMath.dpad(5f, 5f, 75f, diagonalAssist = true))
    }

    @Test
    fun diagonalAssistWidensDiagonals() {
        // 20 degrees below "right": plain right without assist, down-right with assist.
        assertEquals(PadBits.RIGHT, dpadAt(20.0, assist = false))
        assertEquals(PadBits.RIGHT or PadBits.DOWN, dpadAt(20.0, assist = true))
        // Straight directions still work with assist.
        assertEquals(PadBits.RIGHT, dpadAt(10.0, assist = true))
        assertEquals(PadBits.UP, dpadAt(270.0 + 12, assist = true))
    }

    // ---------------------------------------------------------------- face buttons -----------
    private val w = 180f
    private val h = 150f

    /** Centre of [bit] relative to the face area's centre. */
    private fun at(bit: Int, turbo: Boolean): Pair<Float, Float> =
        PadMath.faceButtonCenters(w, h, turbo).first { it.first.bit == bit }.second

    @Test
    fun nesPadEachButtonOnItsOwn() {
        for (bit in listOf(PadBits.B, PadBits.A)) {
            val (x, y) = at(bit, turbo = false)
            assertEquals(bit, PadMath.face(x, y, w, h, turboRow = false))
        }
        assertEquals("far corner presses nothing", 0, PadMath.face(-w / 2, -h / 2, w, h, turboRow = false))
        assertEquals("plain pad: just B and A", 2, PadMath.faceButtons(false).size)
        val (bx, _) = at(PadBits.B, false)
        val (ax, _) = at(PadBits.A, false)
        assertTrue("B is on the left, A on the right, like the real pad", bx < ax)
    }

    @Test
    fun turboRowAddsTurboBAndTurboA() {
        assertEquals(4, PadMath.faceButtons(true).size)
        for (bit in listOf(PadBits.B, PadBits.A, PadBits.TURBO_B, PadBits.TURBO_A)) {
            val (x, y) = at(bit, turbo = true)
            assertEquals(bit, PadMath.face(x, y, w, h, turboRow = true))
        }
    }

    @Test
    fun rollZoneBetweenBAndAPressesBoth() {
        val (ax, ay) = at(PadBits.A, false)
        val (bx, by) = at(PadBits.B, false)
        assertEquals(PadBits.A or PadBits.B, PadMath.face((ax + bx) / 2, (ay + by) / 2, w, h, false))
    }

    // ---------------------------------------------------------------- resolver ----------------
    private fun geometry(layout: TouchLayout = TouchLayout.LANDSCAPE_DEFAULT) =
        TouchGeometry(2400f, 1080f, density = 2.75f, layout = layout)

    @Test
    fun thumbRollsFromBToBPlusAToA() {
        val g = geometry()
        val face = g.box(ControlId.FACE)!!
        val r = TouchResolver(g)
        fun pos(bit: Int) = PadMath.faceButtonCenters(face.width, face.height, false).first { it.first.bit == bit }.second
        val (bx, by) = pos(PadBits.B)
        val (cx, cy) = pos(PadBits.A)
        val s1 = r.update(listOf(TouchPoint(1, face.centerX + bx, face.centerY + by)))
        assertEquals(PadBits.B, s1.buttons)
        assertTrue(ControlId.FACE in s1.newlyPressed)
        val s2 = r.update(listOf(TouchPoint(1, face.centerX + (bx + cx) / 2, face.centerY + (by + cy) / 2)))
        assertEquals(PadBits.B or PadBits.A, s2.buttons)
        assertTrue("rolling onto A should tick", ControlId.FACE in s2.newlyPressed)
        val s3 = r.update(listOf(TouchPoint(1, face.centerX + cx, face.centerY + cy)))
        assertEquals(PadBits.A, s3.buttons)
        assertEquals(0, r.update(emptyList()).buttons)
    }

    @Test
    fun turboResolverAndSelectButton() {
        val g = geometry()
        val face = g.box(ControlId.FACE)!!
        val select = g.box(ControlId.SELECT)!!
        val r = TouchResolver(g, turboRow = true)
        val (tx, ty) = PadMath.faceButtonCenters(face.width, face.height, true).first { it.first.bit == PadBits.TURBO_A }.second
        val s = r.update(listOf(TouchPoint(1, face.centerX + tx, face.centerY + ty), TouchPoint(2, select.centerX, select.centerY)))
        assertEquals(PadBits.TURBO_A or PadBits.SELECT, s.buttons)
        // The same spot without the turbo row is not a button.
        r.turboRow = false
        r.reset()
        assertEquals(0, r.update(listOf(TouchPoint(3, face.centerX + tx, face.centerY + ty))).buttons and PadBits.TURBO_A)
    }

    @Test
    fun padBitsMatchHowTheCoreReadsThePad() {
        // FCEUmm reads libretro B / A / Select / Start as the NES pad; X / Y are the frontend's turbo.
        assertEquals(1 shl 0, PadBits.B)
        assertEquals(1 shl 8, PadBits.A)
        assertEquals(1 shl 2, PadBits.SELECT)
        assertEquals(1 shl 3, PadBits.START)
        assertEquals(1 shl 9, PadBits.TURBO_A)
        assertEquals(1 shl 1, PadBits.TURBO_B)
    }

    @Test
    fun twoThumbsAndOwnershipSurviveDrifting() {
        val g = geometry()
        val dpad = g.box(ControlId.DPAD)!!
        val face = g.box(ControlId.FACE)!!
        val r = TouchResolver(g)
        val (bx, by) = PadMath.faceButtonCenters(face.width, face.height, false).first { it.first.bit == PadBits.B }.second
        r.update(listOf(TouchPoint(1, dpad.centerX + dpad.width * 0.4f, dpad.centerY)))
        val both = r.update(
            listOf(
                // Left thumb drifted well outside the drawn D-pad but still means "right".
                TouchPoint(1, dpad.right + dpad.width * 0.3f, dpad.centerY),
                TouchPoint(2, face.centerX + bx, face.centerY + by),
            ),
        )
        assertEquals(PadBits.RIGHT or PadBits.B, both.buttons)
    }

    @Test
    fun rewindHoldAndTapButtons() {
        val g = geometry()
        val rw = g.box(ControlId.REWIND)!!
        val menu = g.box(ControlId.MENU)!!
        val r = TouchResolver(g)
        val s = r.update(listOf(TouchPoint(7, rw.centerX, rw.centerY), TouchPoint(8, menu.centerX, menu.centerY)))
        assertTrue(s.rewindHeld)
        assertTrue(ControlId.MENU in s.newlyPressed)
        assertFalse(r.update(emptyList()).rewindHeld)
    }

    @Test
    fun emptyScreenAreasDoNothing() {
        val g = geometry()
        assertNull(g.hit(1200f, 540f)) // middle of the picture
        assertEquals(0, TouchResolver(g).update(listOf(TouchPoint(1, 1200f, 540f))).buttons)
    }

    @Test
    fun controlsStayOnScreenAtMaxScale() {
        val layout = TouchLayout.LANDSCAPE_DEFAULT.copy(scale = TouchLayout.MAX_SCALE)
        val g = TouchGeometry(1600f, 720f, 2f, layout)
        for (id in ControlId.entries) {
            val b = g.box(id)!!
            assertTrue("$id off screen", b.left >= -0.01f && b.top >= -0.01f && b.right <= 1600.01f && b.bottom <= 720.01f)
        }
    }

    // ---------------------------------------------------------------- layout storage ---------
    @Test
    fun layoutRoundTripAndBadDataFallsBack() {
        val edited = TouchLayout.PORTRAIT_DEFAULT.moved(ControlId.DPAD, Placement(0.3f, 0.8f)).copy(scale = 1.2f, opacity = 0.4f)
        val pair = LayoutPair(edited, TouchLayout.LANDSCAPE_DEFAULT)
        val back = LayoutPair.decode(pair.encode())
        assertEquals(pair, back)
        assertEquals(LayoutPair.DEFAULT, LayoutPair.decode("garbage"))
        assertEquals(LayoutPair.DEFAULT, LayoutPair.decode(null))
        assertEquals(Placement(1f, 0f), TouchLayout.PORTRAIT_DEFAULT.moved(ControlId.START, Placement(5f, -2f)).placement(ControlId.START))
    }

    // ---------------------------------------------------------------- controller mapping -----
    @Test
    fun controllerMappingDefaultsAndRebinding() {
        val m = ControllerMapping.DEFAULT
        // NES: bottom = B, right = A, left / top = Turbo B / Turbo A, L1 flip disk, R1 coin.
        assertEquals(PadAction.B, m.actionFor(ControllerMapping.KEYCODE_BUTTON_A))
        assertEquals(PadAction.A, m.actionFor(ControllerMapping.KEYCODE_BUTTON_B))
        assertEquals(PadAction.TURBO_B, m.actionFor(ControllerMapping.KEYCODE_BUTTON_X))
        assertEquals(PadAction.TURBO_A, m.actionFor(ControllerMapping.KEYCODE_BUTTON_Y))
        assertEquals(PadAction.FLIP_DISK, m.actionFor(ControllerMapping.KEYCODE_BUTTON_L1))
        assertEquals(PadAction.INSERT_COIN, m.actionFor(ControllerMapping.KEYCODE_BUTTON_R1))
        assertEquals(PadAction.SELECT, m.actionFor(ControllerMapping.KEYCODE_BUTTON_SELECT))
        assertEquals(PadAction.REWIND, m.actionFor(ControllerMapping.KEYCODE_BUTTON_L2))
        assertEquals(PadAction.FAST_FORWARD, m.actionFor(ControllerMapping.KEYCODE_BUTTON_R2))
        assertEquals(PadAction.QUICK_SAVE, m.actionFor(ControllerMapping.KEYCODE_BUTTON_THUMBR))
        assertEquals(PadAction.QUICK_LOAD, m.actionFor(ControllerMapping.KEYCODE_BUTTON_THUMBL))
        assertEquals(m, ControllerMapping.decode(m.encode()))

        // Put "A" on the bottom button instead: B loses that key, A loses its old one.
        val swapped = m.bind(PadAction.A, ControllerMapping.KEYCODE_BUTTON_A)
        assertEquals(PadAction.A, swapped.actionFor(ControllerMapping.KEYCODE_BUTTON_A))
        assertNull(swapped.actionFor(ControllerMapping.KEYCODE_BUTTON_B))
        assertEquals(emptyList<Int>(), swapped.keysFor(PadAction.B))

        assertEquals(swapped, ControllerMapping.decode(swapped.encode()))
        assertEquals(ControllerMapping.DEFAULT, ControllerMapping.decode("nonsense"))
    }

    @Test
    fun landscapeControlsStayInTheSideBarsOfA43Picture() {
        // 20:9 phone (2772x1272 px, density 2.75): a full-height 4:3 picture is 1696 px wide.
        val w = 2772f; val h = 1272f
        val pictureLeft = (w - h * 4f / 3f) / 2f
        val pictureRight = w - pictureLeft
        val g = TouchGeometry(w, h, density = 2.75f, layout = TouchLayout.LANDSCAPE_DEFAULT)
        for (id in ControlId.entries) {
            val b = g.box(id)!!
            assertTrue("$id ($b) covers the picture", b.right <= pictureLeft || b.left >= pictureRight)
        }
        // The drawn face buttons too (the box is wider than the buttons).
        val face = g.box(ControlId.FACE)!!
        for ((button, offset) in PadMath.faceButtonCenters(face.width, face.height, true)) {
            val left = face.centerX + offset.first - face.width * PadMath.FACE_BUTTON_RADIUS
            assertTrue("${button.label} covers the picture", left >= pictureRight)
        }
    }
}
