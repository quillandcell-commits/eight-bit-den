package com.quillandcell.eightbitden.input

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * NES pad bits. The numbers are libretro's RETRO_DEVICE_ID_JOYPAD_* bits (and the native
 * PadBit enum): FCEUmm reads libretro A / B / Select / Start / d-pad as the NES pad's own
 * buttons. TURBO_A / TURBO_B travel on libretro X / Y and never reach the core: the native
 * frontend turns them into A / B pressed and released at the turbo rate. A mask goes straight
 * to NativeBridge.nativeSetButtons().
 */
object PadBits {
    const val B = 1 shl 0         // libretro B
    const val TURBO_B = 1 shl 1   // libretro Y
    const val SELECT = 1 shl 2
    const val START = 1 shl 3
    const val UP = 1 shl 4
    const val DOWN = 1 shl 5
    const val LEFT = 1 shl 6
    const val RIGHT = 1 shl 7
    const val A = 1 shl 8         // libretro A
    const val TURBO_A = 1 shl 9   // libretro X

    const val ALL_FACE = A or B or TURBO_A or TURBO_B
}

data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    val centerX get() = (left + right) / 2f
    val centerY get() = (top + bottom) / 2f
    fun contains(x: Float, y: Float) = x in left..right && y in top..bottom
    fun inflate(fraction: Float): Box {
        val dx = width * fraction / 2f
        val dy = height * fraction / 2f
        return Box(left - dx, top - dy, right + dx, bottom + dy)
    }
}

/** Where every control is on a screen of a given size, in pixels. */
class TouchGeometry(
    val screenWidth: Float,
    val screenHeight: Float,
    val density: Float,
    val layout: TouchLayout,
    val visible: Set<ControlId> = ControlId.entries.toSet(),
) {
    private val boxes: Map<ControlId, Box> = visible.associateWith { id ->
        val w = id.baseWidthDp * layout.scale * density
        val h = id.baseHeightDp * layout.scale * density
        val p = layout.placement(id)
        // Keep the whole control on screen.
        val cx = (p.x * screenWidth).coerceIn(w / 2f, (screenWidth - w / 2f).coerceAtLeast(w / 2f))
        val cy = (p.y * screenHeight).coerceIn(h / 2f, (screenHeight - h / 2f).coerceAtLeast(h / 2f))
        Box(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
    }

    fun box(id: ControlId): Box? = boxes[id]

    /**
     * The control a new touch at (x, y) belongs to. Touch areas are a bit bigger than what's
     * drawn (thumbs are imprecise); if two overlap, the nearest centre wins.
     */
    fun hit(x: Float, y: Float): ControlId? =
        boxes.entries
            .filter { (id, box) -> box.inflate(if (id == ControlId.DPAD || id == ControlId.FACE) 0.25f else 0.35f).contains(x, y) }
            .minByOrNull { (_, box) -> hypot(x - box.centerX, y - box.centerY) }
            ?.key
}

/** The maths for the two big controls. (dx, dy) = touch position relative to the centre. */
object PadMath {
    /** Fraction of the D-pad radius around the centre that presses nothing. */
    const val DPAD_DEAD_ZONE = 0.22f

    /**
     * 8-way D-pad. Without diagonal assist the 8 directions get 45° each. With it, diagonals
     * get 60° and straight directions 30°, so diagonals are easier to hit and hold.
     */
    fun dpad(dx: Float, dy: Float, radius: Float, diagonalAssist: Boolean): Int {
        if (hypot(dx, dy) < radius * DPAD_DEAD_ZONE) return 0
        var angle = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat() // 0 = right, 90 = down
        if (angle < 0) angle += 360f
        val cardinalHalf = if (diagonalAssist) 15f else 22.5f
        val diagonalHalf = if (diagonalAssist) 30f else 22.5f
        for ((center, mask) in DIRECTIONS) {
            val half = if (center % 90f == 0f) cardinalHalf else diagonalHalf
            var delta = abs(angle - center)
            if (delta > 180f) delta = 360f - delta
            if (delta <= half) return mask
        }
        return 0
    }

    private val DIRECTIONS = listOf(
        0f to PadBits.RIGHT,
        45f to (PadBits.RIGHT or PadBits.DOWN),
        90f to PadBits.DOWN,
        135f to (PadBits.LEFT or PadBits.DOWN),
        180f to PadBits.LEFT,
        225f to (PadBits.LEFT or PadBits.UP),
        270f to PadBits.UP,
        315f to (PadBits.RIGHT or PadBits.UP),
    )

    /** One face button: its pad bit, label and centre as fractions of the face area (w, h). */
    data class FaceButton(val bit: Int, val label: String, val fx: Float, val fy: Float)

    /**
     * The NES pad: B then A, side by side and slightly rising to the right, like the original
     * controller. With the turbo row on, Turbo B / Turbo A sit above them (same slant).
     */
    private val PLAIN = listOf(
        FaceButton(PadBits.B, "B", -0.15f, 0.05f),
        FaceButton(PadBits.A, "A", 0.15f, -0.05f),
    )
    private val WITH_TURBO = listOf(
        FaceButton(PadBits.B, "B", -0.15f, 0.20f),
        FaceButton(PadBits.A, "A", 0.15f, 0.10f),
        FaceButton(PadBits.TURBO_B, "TB", -0.15f, -0.16f),
        FaceButton(PadBits.TURBO_A, "TA", 0.15f, -0.26f),
    )

    fun faceButtons(turboRow: Boolean): List<FaceButton> = if (turboRow) WITH_TURBO else PLAIN

    /**
     * Drawn radius of each button, as a fraction of the face area's width. The press radius is
     * larger ([FACE_PRESS_FACTOR]), so the zone between two neighbours presses BOTH: a thumb
     * can roll B -> B+A -> A (run-and-jump in every platformer) without lifting.
     */
    const val FACE_BUTTON_RADIUS = 0.135f
    const val FACE_PRESS_FACTOR = 1.30f

    fun face(dx: Float, dy: Float, width: Float, height: Float, turboRow: Boolean): Int {
        val r = width * FACE_BUTTON_RADIUS * FACE_PRESS_FACTOR
        var mask = 0
        for (b in faceButtons(turboRow)) {
            if (hypot(dx - b.fx * width, dy - b.fy * height * (width / height)) < r) mask = mask or b.bit
        }
        return mask
    }

    /** Button centres (relative to the face area's centre) for drawing. */
    fun faceButtonCenters(width: Float, height: Float, turboRow: Boolean): List<Pair<FaceButton, Pair<Float, Float>>> =
        faceButtons(turboRow).map { it to (it.fx * width to it.fy * height * (width / height)) }
}

data class TouchPoint(val id: Long, val x: Float, val y: Float)

/** What the fingers are doing right now. */
data class TouchState(
    val buttons: Int = 0,
    val rewindHeld: Boolean = false,
    /** Controls that a finger landed on in this update (for haptics and tap actions). */
    val newlyPressed: Set<ControlId> = emptySet(),
    /** Every control currently being touched (for drawing pressed states). */
    val active: Set<ControlId> = emptySet(),
)

/**
 * Turns raw multi-touch pointers into NES buttons.
 *
 * Each finger belongs to the control it first landed on for as long as it stays down, so a
 * thumb can slide around the D-pad (all 8 directions) or across the face buttons without
 * dropping input, even if it drifts a little outside the drawn control.
 */
class TouchResolver(
    var geometry: TouchGeometry,
    var diagonalAssist: Boolean = true,
    /** Show the Turbo B / Turbo A row above B and A. */
    var turboRow: Boolean = false,
) {
    private val owners = HashMap<Long, ControlId>()
    private var lastButtonsByControl = emptyMap<ControlId, Int>()

    /** [pointers] = every finger currently down. Fingers missing from the list were lifted. */
    fun update(pointers: List<TouchPoint>): TouchState {
        val newly = mutableSetOf<ControlId>()
        val ids = pointers.mapTo(HashSet()) { it.id }
        owners.keys.retainAll(ids)
        for (p in pointers) {
            if (p.id !in owners) {
                val hit = geometry.hit(p.x, p.y) ?: continue
                owners[p.id] = hit
                newly += hit
            }
        }

        var buttons = 0
        var rewind = false
        val perControl = HashMap<ControlId, Int>()
        for (p in pointers) {
            val id = owners[p.id] ?: continue
            val box = geometry.box(id) ?: continue
            val bits = when (id) {
                ControlId.DPAD -> PadMath.dpad(p.x - box.centerX, p.y - box.centerY, box.width / 2f, diagonalAssist)
                ControlId.FACE -> PadMath.face(p.x - box.centerX, p.y - box.centerY, box.width, box.height, turboRow)
                ControlId.SELECT -> PadBits.SELECT
                ControlId.START -> PadBits.START
                ControlId.REWIND -> { rewind = true; 0 }
                ControlId.FAST_FORWARD, ControlId.MENU -> 0
            }
            buttons = buttons or bits
            perControl[id] = (perControl[id] ?: 0) or bits
        }
        // A finger sliding onto a new face button / D-pad direction also counts as "newly
        // pressed" (subtle haptic tick when rolling B -> B+A).
        for ((id, bits) in perControl) {
            val before = lastButtonsByControl[id] ?: 0
            if (bits and before.inv() != 0) newly += id
        }
        lastButtonsByControl = perControl
        return TouchState(buttons, rewind, newly, owners.values.toSet())
    }

    /** True if finger [id] belongs to a touch control. */
    fun owns(id: Long): Boolean = id in owners

    /** Fingers lifted (e.g. a menu opened). */
    fun reset() {
        owners.clear()
        lastButtonsByControl = emptyMap()
    }
}
