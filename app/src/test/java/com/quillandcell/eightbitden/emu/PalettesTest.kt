package com.quillandcell.eightbitden.emu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class PalettesTest {
    @Test
    fun monochromeIsSixtyFourGreys() {
        val p = Palettes.monochrome()
        assertEquals(192, p.size)
        for (i in 0 until 64) {
            assertEquals(p[i * 3], p[i * 3 + 1])
            assertEquals(p[i * 3], p[i * 3 + 2])
        }
        val brightness = (0 until 64).map { p[it * 3].toInt() and 0xFF }
        assertTrue("white row is brighter than the dark row", brightness[0x30] > brightness[0x00])
        assertEquals("$0F is black", 0, brightness[0x0F])
    }

    @Test
    fun palFilesAreCheckedBySize() {
        assertEquals(192, Palettes.validate(ByteArray(192)).size)
        assertEquals(1536, Palettes.validate(ByteArray(1536)).size)
        assertEquals("padded files keep their 64 colours", 192, Palettes.validate(ByteArray(256)).size)
        for (bad in listOf(0, 100, 191, 2000)) {
            try { Palettes.validate(ByteArray(bad)); throw AssertionError("$bad accepted") } catch (_: IOException) {}
        }
    }

    @Test
    fun everyPaletteHasACoreValue() {
        val known = setOf(
            "default", "asqrealc", "restored-wii-vc", "wii-vc", "rgb", "yuv-v3", "unsaturated-final", "sony-cxa2025as-us",
            "pal", "bmf-final2", "bmf-final3", "smooth-fbx", "composite-direct-fbx", "pvm-style-d93-fbx", "ntsc-hardware-fbx",
            "nes-classic-fbx-fs", "nescap", "wavebeam", "digital-prime-fbx", "magnum-fbx", "smooth-v2-fbx", "nes-classic-fbx",
            "royaltea", "mugicha", "raw", "custom",
        )
        for (p in NesPalette.entries) assertTrue("${p.name}: ${p.coreValue}", p.coreValue in known)
        assertEquals(NesPalette.NTSC_COMPOSITE, com.quillandcell.eightbitden.settings.DisplaySettings().palette)
    }

    @Test
    fun fdsDriveStatusDecodes() {
        assertEquals(null, FdsDrive.decode(-1))
        val d = FdsDrive.decode(0x02)!!
        assertEquals(2, d.sides); assertEquals(0, d.selectedSide); assertEquals(false, d.empty)
        assertEquals("Disk 1 side A", d.sideLabel)
        val e = FdsDrive.decode(0x134)!!
        assertEquals(4, e.sides); assertEquals(3, e.selectedSide); assertEquals(true, e.empty)
        assertEquals("Disk 2 side B", e.sideLabel)
        assertEquals(513, Devices.GAMEPAD)
        assertEquals(258, Devices.ZAPPER)
        assertEquals(769, Devices.FC_4PLAYERS)
    }
}
