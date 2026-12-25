package com.quillandcell.eightbitden.emu

// (Pad buttons are com.quillandcell.eightbitden.input.PadBits.)

/** Aspect ratio choices understood by the native renderer (picture_rect.h, same order). */
enum class AspectMode(val nativeValue: Int, val label: String) {
    /** Square pixels: 256x224 shown as 8:7 (raw pixels, sharpest). */
    PIXEL_PERFECT_8_7(0, "8:7 raw pixels"),
    /** The 4:3 shape of the TV the console was made for (default). */
    CRT_4_3(1, "4:3 TV"),
    /** Fills the whole screen in landscape (pixels get stretched); full width at 4:3 in portrait. */
    STRETCH(2, "Stretch to fill"),
}

/** Picture filters understood by the native renderer (gl_renderer.cpp, same order). */
enum class ShaderMode(val nativeValue: Int, val label: String, val description: String) {
    PIXEL(0, "Crisp pixels", "Sharp nearest-neighbour pixels, exactly as the console drew them"),
    SHARP_BILINEAR(1, "Sharp bilinear", "Crisp pixels with smooth edges at any screen size"),
    CRT_SCANLINES(2, "CRT scanlines", "Subtle dark lines between rows, like a 90s TV"),
    LCD_GRID(3, "LCD grid", "Each pixel as a little cell, like a handheld screen"),
}

/**
 * Colour palettes. [coreValue] is FCEUmm's fceumm_palette value. MONOCHROME and CUSTOM use the
 * core's "custom" slot: the app writes <system>/nes.pal (a grey palette it generates, or the
 * player's own imported .pal) before the game loads.
 */
enum class NesPalette(val coreValue: String, val label: String, val description: String) {
    NTSC_COMPOSITE("composite-direct-fbx", "NTSC composite", "The colours of a real NES on a TV over composite video (FirebrandX)"),
    SONY_CXA2025AS("sony-cxa2025as-us", "Sony CXA2025AS", "The colour decoder chip in many 80s-90s Sony TVs: warmer, punchier"),
    SMOOTH("smooth-v2-fbx", "Smooth", "FirebrandX's balanced, softer palette"),
    WAVEBEAM("wavebeam", "Wavebeam", "Rich, saturated colours tuned on a real console"),
    CLASSIC_RGB("rgb", "Classic RGB", "The RGB chip in arcade and PlayChoice cabinets: bright and clean"),
    NES_CLASSIC("nes-classic-fbx-fs", "NES Classic", "Like the 2016 mini console"),
    PVM("pvm-style-d93-fbx", "PVM monitor", "A broadcast monitor look (cooler whites)"),
    NESCAP("nescap", "NESCAP", "Captured from real hardware"),
    WII_VC("restored-wii-vc", "Restored Virtual Console", "The old Virtual Console look, colour-corrected"),
    FCEUX("default", "FCEUX classic", "The palette older emulators used"),
    PAL_TV("pal", "PAL TV", "European TVs"),
    MONOCHROME("custom", "Monochrome", "Grey-scale, like an old black-and-white TV"),
    CUSTOM("custom", "Custom .pal", "Your own palette file (64 or 512 colours, 192 or 1536 bytes)"),
}

/** Blargg's NTSC signal filter (fceumm_ntsc_filter): the blur and colour fringes of a real TV cable. */
enum class NtscFilter(val coreValue: String, val label: String) {
    OFF("disabled", "Off"),
    COMPOSITE("composite", "Composite cable"),
    SVIDEO("svideo", "S-Video cable"),
    RGB("rgb", "RGB cable"),
}

/** Famicom Disk System drive actions (NativeBridge.nativeFdsAction values). */
enum class FdsAction(val nativeValue: Int) { EJECT(0), INSERT(1), FLIP(2), NEXT_SIDE(3) }

/** The disk drive of a running FDS game, decoded from NativeBridge.nativeFdsStatus(). */
data class FdsDrive(val sides: Int, val selectedSide: Int, val empty: Boolean, val loading: Boolean = false) {
    /** "Disk 1 side A" */
    val sideLabel: String get() = labelOf(selectedSide)

    /** Short form for the on-screen button: "Side A", or "Disk 2 · B" for multi-disk games. */
    val shortLabel: String get() = if (sides <= 2) "Side ${sideLetter(selectedSide)}" else "Disk ${selectedSide / 2 + 1} · ${sideLetter(selectedSide)}"

    /** Every side of the game, for the "Choose side" list. */
    val allSides: List<Int> get() = (0 until sides).toList()

    fun labelOf(side: Int): String = "Disk ${side / 2 + 1} side ${sideLetter(side)}"
    private fun sideLetter(side: Int) = if (side % 2 == 0) "A" else "B"

    companion object {
        fun decode(status: Int): FdsDrive? =
            if (status < 0) null else FdsDrive(sides = status and 0x0F, selectedSide = (status shr 4) and 0x0F, empty = (status and 0x100) != 0)
    }
}

/** libretro device ids FCEUmm understands for its ports (libretro.c RETRO_DEVICE_*). */
object Devices {
    /** RETRO_DEVICE_SUBCLASS(base, id) = ((id + 1) shl 8) or base. */
    private fun subclass(base: Int, id: Int) = ((id + 1) shl 8) or base
    const val NONE = 0
    const val AUTO = 1                         // RETRO_DEVICE_JOYPAD: the core decides (its game database)
    val GAMEPAD = subclass(1, 1)               // 513
    val ZAPPER = subclass(2, 0)                // 258 (RETRO_DEVICE_MOUSE subclass 0)
    val FC_4PLAYERS = subclass(1, 2)           // 769, Famicom expansion port (port 5)
}
