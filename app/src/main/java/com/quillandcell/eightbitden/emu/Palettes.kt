package com.quillandcell.eightbitden.emu

import java.io.IOException

/** Palette files: the generated grey-scale one and the player's own imported .pal. */
object Palettes {
    /** The player's imported palette, kept in files/system/. */
    const val CUSTOM_FILE = "custom.pal"

    /**
     * A grey-scale NES palette (64 colours, 192 bytes): each colour's brightness from its
     * luma row, so the picture reads like an old black-and-white TV.
     */
    fun monochrome(): ByteArray {
        // Rough NES luma per row (0x00-0x0F, 0x10-0x1F, 0x20-0x2F, 0x30-0x3F), in 0..255.
        val rows = intArrayOf(84, 160, 236, 255)
        val dark = intArrayOf(0, 26, 82, 160)
        val out = ByteArray(64 * 3)
        for (i in 0 until 64) {
            val row = i shr 4
            val col = i and 0x0F
            val v = when (col) {
                0x00 -> rows[row] - 20          // greys: a touch darker than the colours
                in 0x01..0x0C -> rows[row] - 40 + col
                0x0D -> if (row == 0) 0 else rows[row] - 120
                else -> dark[0]                 // 0x0E / 0x0F: black
            }.coerceIn(0, 255)
            out[i * 3] = v.toByte(); out[i * 3 + 1] = v.toByte(); out[i * 3 + 2] = v.toByte()
        }
        return out
    }

    /**
     * Checks a .pal file the player picked: 64 colours (192 bytes) or the 512-colour form with
     * emphasis (1536 bytes). Other sizes are refused with a reason. Returns the bytes to keep.
     */
    fun validate(bytes: ByteArray): ByteArray = when (bytes.size) {
        192, 1536 -> bytes
        // Some tools write 64 colours padded to 256 bytes or with a 3-byte trailer: keep the colours.
        in 193..1535 -> bytes.copyOf(192)
        else -> throw IOException("That isn't an NES palette (.pal files are 192 or 1536 bytes; this one is ${bytes.size})")
    }
}
