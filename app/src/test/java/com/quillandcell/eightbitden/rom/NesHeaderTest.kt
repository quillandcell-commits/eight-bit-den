package com.quillandcell.eightbitden.rom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.CRC32

class NesHeaderTest {
    private val testRom = File("src/main/assets/testrom/den_test_pattern.nes").readBytes()

    private fun ines(prg16: Int, chr8: Int, f6: Int, f7: Int, rest: IntArray = IntArray(8)): ByteArray {
        val h = byteArrayOf(0x4E, 0x45, 0x53, 0x1A, prg16.toByte(), chr8.toByte(), f6.toByte(), f7.toByte()) +
            ByteArray(8) { rest[it].toByte() }
        return h + ByteArray(prg16 * 16384 + chr8 * 8192) { (it * 7).toByte() }
    }

    @Test
    fun ourTestRomIsANromWithBattery() {
        val h = NesHeader.parse(testRom)!!
        assertEquals(NesHeader.Format.INES, h.format)
        assertEquals(0, h.mapper)
        assertEquals(16384, h.prgBytes)
        assertEquals(8192, h.chrBytes)
        assertEquals(8192, h.batteryBytes)
        assertEquals(NesHeader.Kind.CARTRIDGE, h.kind)
        assertEquals(NesHeader.Feature.BATTERY, h.feature)
        val crc = CRC32().apply { update(testRom, 16, testRom.size - 16) }.value
        assertEquals("CRC without the 16-byte header (No-Intro style)", crc, h.crc32)
    }

    @Test
    fun ines1MapperBitsAndDirtyHeaders() {
        // Mapper 4 (MMC3): low nibble in byte 6, high nibble in byte 7.
        assertEquals(4, NesHeader.parse(ines(8, 16, 0x42, 0x00))!!.mapper)
        assertEquals(0x42, NesHeader.parse(ines(8, 16, 0x20, 0x40))!!.mapper)
        // "DiskDude!" junk in bytes 7-15: only byte 6 counts.
        val dirty = ines(2, 1, 0x10, 0x44, intArrayOf(0x69, 0x73, 0x6B, 0x44, 0x75, 0x64, 0x65, 0x21))
        assertEquals(1, NesHeader.parse(dirty)!!.mapper)
        assertEquals(NesHeader.Console.NES, NesHeader.parse(dirty)!!.console)
        // Trainer: the CRC skips it.
        val trained = ines(1, 1, 0x04, 0x00)
        assertTrue(NesHeader.parse(trained)!!.hasTrainer)
    }

    @Test
    fun nes2HeaderGivesSubmapperRamTimingAndDevice() {
        // NES 2.0: mapper 0x105 sub 2, 8 KB battery PRG-NVRAM (shift 7), PAL, Zapper default device.
        val b = ines(2, 0, 0x52, 0x08, intArrayOf(0x21, 0x00, 0x70, 0x00, 0x01, 0x00, 0x00, 0x08))
        val h = NesHeader.parse(b)!!
        assertEquals(NesHeader.Format.NES2, h.format)
        assertEquals(0x105, h.mapper)
        assertEquals(2, h.submapper)
        assertEquals(8192, h.batteryBytes)
        assertEquals(NesHeader.Timing.PAL, h.timing)
        assertTrue(h.pal)
        assertTrue(h.wantsZapper)
        assertEquals(NesHeader.Feature.ZAPPER, h.feature)
        // VS System console type
        assertEquals(NesHeader.Kind.ARCADE, NesHeader.parse(ines(2, 1, 0x00, 0x09))!!.kind)
        // Four Score device
        assertTrue(NesHeader.parse(ines(2, 1, 0x00, 0x08, intArrayOf(0, 0, 0, 0, 0, 0, 0, 0x02)))!!.wantsFourScore)
    }

    @Test
    fun unifFdsAndNsf() {
        fun chunk(id: String, data: ByteArray): ByteArray {
            val n = data.size
            return id.toByteArray() + byteArrayOf(n.toByte(), (n shr 8).toByte(), (n shr 16).toByte(), (n shr 24).toByte()) + data
        }
        val unif = "UNIF".toByteArray() + ByteArray(28) + chunk("MAPR", "NES-SNROM\u0000".toByteArray()) +
            chunk("NAME", "Quest\u0000".toByteArray()) + chunk("BATR", byteArrayOf(1)) + chunk("PRG0", ByteArray(32768)) + chunk("CHR0", ByteArray(8192))
        val u = NesHeader.parse(unif)!!
        assertEquals(NesHeader.Format.UNIF, u.format)
        assertEquals("NES-SNROM", u.board)
        assertEquals("Quest", u.title)
        assertEquals(32768, u.prgBytes)
        assertEquals(8192, u.batteryBytes)

        val fds = "FDS\u001A".toByteArray() + byteArrayOf(2) + ByteArray(11) + ByteArray(2 * 65500)
        val f = NesHeader.parse(fds)!!
        assertEquals(NesHeader.Format.FDS, f.format)
        assertEquals(2, f.sides)
        assertEquals(NesHeader.Kind.DISK, f.kind)
        val raw = byteArrayOf(1) + "*NINTENDO-HVC*".toByteArray() + ByteArray(4 * 65500 - 15)
        assertEquals(4, NesHeader.parse(raw)!!.sides)

        val nsf = ByteArray(0x80 + 100).also { b ->
            "NESM\u001A".toByteArray().copyInto(b)
            b[6] = 12
            "Space Tunes".toByteArray().copyInto(b, 0x0E)
            "Composer".toByteArray().copyInto(b, 0x2E)
        }
        val n = NesHeader.parse(nsf)!!
        assertEquals(NesHeader.Format.NSF, n.format)
        assertEquals(12, n.sides)
        assertEquals("Space Tunes", n.title)
        assertEquals("Composer", n.artist)
        assertEquals(NesHeader.Feature.MUSIC, n.feature)
        assertEquals("nsf", RomFormats.runExtension(n))
        assertEquals("fds", RomFormats.runExtension(f))
        assertEquals("unf", RomFormats.runExtension(u))
    }

    @Test
    fun notAGame() {
        assertNull(NesHeader.parse(ByteArray(0)))
        assertNull(NesHeader.parse(ByteArray(4000) { 0x55 }))
        assertNull(NesHeader.parse("NES".toByteArray()))
    }

    @Test
    fun regionsFromFileNames() {
        assertEquals(NesHeader.DisplayRegion.USA, NesHeader.regionFromFileName("Super Mario Bros. 3 (USA) (Rev 1).nes"))
        assertEquals(NesHeader.DisplayRegion.EUROPE, NesHeader.regionFromFileName("Zelda (Europe).nes"))
        assertEquals(NesHeader.DisplayRegion.JAPAN, NesHeader.regionFromFileName("Rockman (J) [!].nes"))
        assertEquals(NesHeader.DisplayRegion.WORLD, NesHeader.regionFromFileName("Tetris (USA, Europe).nes"))
        assertEquals(NesHeader.DisplayRegion.WORLD, NesHeader.regionFromFileName("Duck Hunt (World).nes"))
        assertEquals(NesHeader.DisplayRegion.UNKNOWN, NesHeader.regionFromFileName("Homebrew [a].nes"))
        assertTrue(NesHeader.palFromFileName("Elite (Europe).nes"))
        assertFalse(NesHeader.palFromFileName("Contra (USA).nes"))
    }
}
