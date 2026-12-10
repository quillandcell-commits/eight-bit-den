package com.quillandcell.eightbitden.rom

import java.util.zip.CRC32

/**
 * What an NES / Famicom file is, read from its own bytes: iNES 1.0 and NES 2.0 cartridges,
 * UNIF boards, Famicom Disk System images (.fds, with or without the fwNES header) and NSF
 * music rips. Pure JVM, unit-tested (NesHeaderTest).
 *
 * The core (FCEUmm) does the real loading; this is for the library (badges, save size, region)
 * and for choosing sensible defaults (disk controls, Zapper, Four Score, 50 Hz).
 */
data class NesHeader(
    val format: Format,
    /** iNES / NES 2.0 mapper number (-1 for UNIF / FDS / NSF). */
    val mapper: Int,
    val submapper: Int,
    /** UNIF board name ("NES-SNROM", "UNL-...") or "" */
    val board: String,
    val prgBytes: Int,
    val chrBytes: Int,
    /** Battery-backed RAM the game can save to (0 = none). */
    val batteryBytes: Int,
    val hasTrainer: Boolean,
    val timing: Timing,
    val console: Console,
    /** NES 2.0 "default expansion device" byte (0 = unspecified). */
    val expansionDevice: Int,
    /** FDS: number of disk sides; NSF: number of songs. */
    val sides: Int,
    /** Title from the file itself (UNIF NAME chunk, NSF title), else "". */
    val title: String,
    /** NSF only. */
    val artist: String = "",
    /** CRC32 of the game data without the 16-byte header / trainer (No-Intro style). */
    val crc32: Long,
) {
    enum class Format(val label: String) { INES("iNES"), NES2("NES 2.0"), UNIF("UNIF"), FDS("Disk"), NSF("Music") }
    enum class Timing { NTSC, PAL, MULTI, DENDY, UNKNOWN }
    enum class Console { NES, VS_SYSTEM, PLAYCHOICE, OTHER }

    /** Regions for the library badge (from the file name's tags, see [regionFromFileName]). */
    enum class DisplayRegion(val label: String) {
        WORLD("World"), USA("USA"), EUROPE("Europe"), JAPAN("Japan"), ASIA("Asia"), UNKNOWN("Unknown")
    }

    /** Stored in the library's map_mode column. */
    enum class Kind(val label: String) { CARTRIDGE("Cartridge"), DISK("Disk"), MUSIC("Music"), ARCADE("Arcade") }

    /** Stored in the library's chip column; [label] is the badge text (null = no badge). */
    enum class Feature(val label: String?) {
        NONE(null), BATTERY("Saves"), DISK("Disk"), MUSIC("Music"), VS("Arcade"), ZAPPER("Zapper"), FOUR_SCORE("4 players"),
    }

    val kind: Kind get() = when {
        format == Format.FDS -> Kind.DISK
        format == Format.NSF -> Kind.MUSIC
        console == Console.VS_SYSTEM || console == Console.PLAYCHOICE -> Kind.ARCADE
        else -> Kind.CARTRIDGE
    }

    /** The Zapper is the game's default device (NES 2.0 header says so). */
    val wantsZapper: Boolean get() = expansionDevice in ZAPPER_DEVICES
    val wantsFourScore: Boolean get() = expansionDevice == 0x02 || expansionDevice == 0x03

    val feature: Feature get() = when {
        format == Format.FDS -> Feature.DISK
        format == Format.NSF -> Feature.MUSIC
        kind == Kind.ARCADE -> Feature.VS
        wantsZapper -> Feature.ZAPPER
        wantsFourScore -> Feature.FOUR_SCORE
        batteryBytes > 0 -> Feature.BATTERY
        else -> Feature.NONE
    }

    /** A 50 Hz game according to its own header (NES 2.0 / NSF); the file name is checked separately. */
    val pal: Boolean get() = timing == Timing.PAL || timing == Timing.DENDY

    companion object {
        const val INES_HEADER = 16
        const val FDS_SIDE_BYTES = 65500
        /** NES 2.0 expansion devices that are Zapper variants (4017 Zapper, two Zappers, VS Zapper...). */
        private val ZAPPER_DEVICES = setOf(0x08, 0x09, 0x0A)

        private fun u8(b: ByteArray, i: Int) = if (i < b.size) b[i].toInt() and 0xFF else 0
        private fun crcOf(b: ByteArray, from: Int, to: Int = b.size): Long =
            CRC32().apply { if (to > from) update(b, from, to - from) }.value

        private fun text(b: ByteArray, start: Int, max: Int): String {
            val sb = StringBuilder()
            for (i in start until minOf(b.size, start + max)) {
                val c = u8(b, i)
                if (c == 0) break
                sb.append(if (c in 0x20..0x7E) c.toChar() else ' ')
            }
            return sb.toString().trim()
        }

        fun isInes(b: ByteArray) = b.size >= INES_HEADER && u8(b, 0) == 0x4E && u8(b, 1) == 0x45 && u8(b, 2) == 0x53 && u8(b, 3) == 0x1A
        fun isUnif(b: ByteArray) = b.size >= 32 && String(b, 0, 4, Charsets.ISO_8859_1) == "UNIF"
        fun isFdsHeader(b: ByteArray) = b.size >= 16 && String(b, 0, 4, Charsets.ISO_8859_1) == "FDS\u001A"
        /** A raw disk image (no fwNES header): starts with block 1, "*NINTENDO-HVC*". */
        fun isRawFds(b: ByteArray) = b.size >= 15 && u8(b, 0) == 0x01 && String(b, 1, 14, Charsets.ISO_8859_1) == "*NINTENDO-HVC*"
        fun isNsf(b: ByteArray) = b.size >= 0x80 && String(b, 0, 5, Charsets.ISO_8859_1) == "NESM\u001A"

        /** Null if the bytes are none of the formats above. */
        fun parse(b: ByteArray): NesHeader? = when {
            isInes(b) -> parseInes(b)
            isUnif(b) -> parseUnif(b)
            isFdsHeader(b) || isRawFds(b) -> parseFds(b)
            isNsf(b) -> parseNsf(b)
            else -> null
        }

        private fun parseInes(b: ByteArray): NesHeader {
            val f6 = u8(b, 6)
            val f7 = u8(b, 7)
            val nes2 = (f7 and 0x0C) == 0x08
            // Old dumping tools wrote junk ("DiskDude!") into bytes 7-15: then only byte 6 counts.
            val dirty = !nes2 && (12..15).any { u8(b, it) != 0 }
            val trainer = (f6 and 0x04) != 0
            val battery = (f6 and 0x02) != 0
            var mapper = (f6 shr 4) or (if (dirty) 0 else (f7 and 0xF0))
            var submapper = 0
            var prg = u8(b, 4) * 16384
            var chr = u8(b, 5) * 8192
            var batteryBytes = if (battery) 8192 else 0
            var timing = Timing.UNKNOWN
            var expansion = 0
            if (nes2) {
                mapper = mapper or ((u8(b, 8) and 0x0F) shl 8)
                submapper = u8(b, 8) shr 4
                prg = nes2Size(u8(b, 4), u8(b, 9) and 0x0F, 16384)
                chr = nes2Size(u8(b, 5), u8(b, 9) shr 4, 8192)
                val nvramShift = u8(b, 10) shr 4
                val chrNvramShift = u8(b, 11) shr 4
                batteryBytes = (if (nvramShift > 0) 64 shl nvramShift else 0) + (if (chrNvramShift > 0) 64 shl chrNvramShift else 0)
                if (battery && batteryBytes == 0) batteryBytes = 8192
                timing = when (u8(b, 12) and 0x03) { 0 -> Timing.NTSC; 1 -> Timing.PAL; 2 -> Timing.MULTI; else -> Timing.DENDY }
                expansion = u8(b, 15) and 0x3F
            }
            val console = when (if (dirty) 0 else f7 and 0x03) {
                0 -> Console.NES; 1 -> Console.VS_SYSTEM; 2 -> Console.PLAYCHOICE; else -> Console.OTHER
            }
            val dataStart = INES_HEADER + if (trainer) 512 else 0
            return NesHeader(
                format = if (nes2) Format.NES2 else Format.INES,
                mapper = mapper, submapper = submapper, board = "",
                prgBytes = prg, chrBytes = chr, batteryBytes = batteryBytes, hasTrainer = trainer,
                timing = timing, console = console, expansionDevice = expansion, sides = 0, title = "",
                crc32 = crcOf(b, minOf(dataStart, b.size)),
            )
        }

        /** NES 2.0 ROM sizes: plain units, or the exponent-multiplier form when the MSB nibble is F. */
        private fun nes2Size(lsb: Int, msb: Int, unit: Int): Int =
            if (msb == 0x0F) {
                val exp = lsb shr 2
                val mul = (lsb and 3) * 2 + 1
                if (exp >= 30) Int.MAX_VALUE else ((1L shl exp) * mul).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            } else {
                ((msb shl 8) or lsb) * unit
            }

        private fun parseUnif(b: ByteArray): NesHeader {
            var pos = 32
            var board = ""
            var name = ""
            var battery = false
            var prg = 0
            var chr = 0
            var mirroringOrTv = Timing.UNKNOWN
            while (pos + 8 <= b.size) {
                val id = String(b, pos, 4, Charsets.ISO_8859_1)
                val len = (u8(b, pos + 4) or (u8(b, pos + 5) shl 8) or (u8(b, pos + 6) shl 16) or (u8(b, pos + 7) shl 24))
                val data = pos + 8
                if (len < 0 || data + len > b.size) break
                when {
                    id == "MAPR" -> board = text(b, data, len)
                    id == "NAME" -> name = text(b, data, len)
                    id == "BATR" -> battery = true
                    id == "TVCI" && len >= 1 -> mirroringOrTv = when (u8(b, data)) { 0 -> Timing.NTSC; 1 -> Timing.PAL; else -> Timing.MULTI }
                    id.startsWith("PRG") -> prg += len
                    id.startsWith("CHR") -> chr += len
                }
                pos = data + len
            }
            return NesHeader(
                format = Format.UNIF, mapper = -1, submapper = 0, board = board,
                prgBytes = prg, chrBytes = chr, batteryBytes = if (battery) 8192 else 0, hasTrainer = false,
                timing = mirroringOrTv, console = Console.NES, expansionDevice = 0, sides = 0, title = name,
                crc32 = crcOf(b, 32),
            )
        }

        private fun parseFds(b: ByteArray): NesHeader {
            val start = if (isFdsHeader(b)) 16 else 0
            val headerSides = if (start == 16) u8(b, 4) else 0
            val sides = if (headerSides > 0) headerSides else maxOf(1, (b.size - start) / FDS_SIDE_BYTES)
            return NesHeader(
                format = Format.FDS, mapper = -1, submapper = 0, board = "",
                prgBytes = 0, chrBytes = 0, batteryBytes = 0, hasTrainer = false,
                timing = Timing.NTSC, console = Console.NES, expansionDevice = 0, sides = sides, title = "",
                crc32 = crcOf(b, start),
            )
        }

        private fun parseNsf(b: ByteArray): NesHeader {
            val flags = u8(b, 0x7A)
            return NesHeader(
                format = Format.NSF, mapper = -1, submapper = 0, board = "",
                prgBytes = b.size - 0x80, chrBytes = 0, batteryBytes = 0, hasTrainer = false,
                timing = when { (flags and 2) != 0 -> Timing.MULTI; (flags and 1) != 0 -> Timing.PAL; else -> Timing.NTSC },
                console = Console.NES, expansionDevice = 0, sides = u8(b, 6),
                title = text(b, 0x0E, 32), artist = text(b, 0x2E, 32),
                crc32 = crcOf(b, 0),
            )
        }

        /**
         * Region from No-Intro / GoodNES tags: "Mario (USA)", "Zelda (Europe) (Rev 1)",
         * "Rockman (J)", "Tetris (USA, Europe)", "Contra (U) [!]".
         */
        fun regionFromFileName(fileName: String): DisplayRegion {
            // Only (round) brackets: [square] tags are dump flags ("[!]" good, "[a]" alternate).
            val tags = Regex("\\(([^)]*)\\)").findAll(fileName).map { it.groupValues[1].trim().lowercase() }.toList()
            val words = tags.flatMap { t -> t.split(',').map { it.trim() } }
            fun has(vararg w: String) = words.any { it in w }
            return when {
                has("world", "w") || (has("usa", "u") && has("europe", "e")) || has("ue", "ju", "jue") -> DisplayRegion.WORLD
                has("usa", "u", "us", "canada") -> DisplayRegion.USA
                has("europe", "e", "eu", "germany", "g", "france", "f", "spain", "s", "italy", "i", "uk", "australia", "a", "sweden", "netherlands", "pal") -> DisplayRegion.EUROPE
                has("japan", "j", "jp") -> DisplayRegion.JAPAN
                has("asia", "korea", "k", "china", "ch", "taiwan", "hong kong", "russia", "r") -> DisplayRegion.ASIA
                else -> DisplayRegion.UNKNOWN
            }
        }

        /** 50 Hz release according to the file name (PAL tags: Europe, Australia, Germany ...). */
        fun palFromFileName(fileName: String): Boolean = regionFromFileName(fileName) == DisplayRegion.EUROPE
    }
}
