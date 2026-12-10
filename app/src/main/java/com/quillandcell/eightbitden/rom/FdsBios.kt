package com.quillandcell.eightbitden.rom

import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * The Famicom Disk System BIOS (disksys.rom). Disk games can't start without it, and it is
 * copyrighted, so 8-Bit Den never includes or downloads it: the player copies it from their
 * own console and picks the file once (Settings > Disk System BIOS). It is stored as
 * files/system/disksys.rom, where FCEUmm looks for it.
 */
object FdsBios {
    const val FILE_NAME = "disksys.rom"
    const val SIZE = 8192

    /** MD5 of the known good dump (Nintendo RP2C33 / FDS BIOS, 8 KB). */
    const val KNOWN_MD5 = "ca30b50f880eb660a320674ed365ef7a"

    enum class Check(val message: String) {
        VERIFIED("Verified: this is the standard Famicom Disk System BIOS."),
        UNKNOWN("This 8 KB file isn't the standard BIOS dump (a modified or bad dump?). It was added anyway; if disk games don't start, try another dump."),
    }

    fun installed(systemDir: File): Boolean = File(systemDir, FILE_NAME).let { it.isFile && it.length() == SIZE.toLong() }

    fun md5(bytes: ByteArray): String = MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }

    /**
     * Normalises a picked file to the 8 KB BIOS: some dumps carry a 16-byte iNES header
     * (8208 bytes) or are padded. Throws with a reason for anything else.
     */
    fun normalize(bytes: ByteArray): ByteArray = when {
        bytes.size == SIZE -> bytes
        bytes.size == SIZE + 16 && NesHeader.isInes(bytes) -> bytes.copyOfRange(16, 16 + SIZE)
        else -> throw IOException("That isn't a Disk System BIOS: disksys.rom is exactly 8 KB (8192 bytes); this file is ${bytes.size} bytes.")
    }

    fun check(bios: ByteArray): Check = if (md5(bios) == KNOWN_MD5) Check.VERIFIED else Check.UNKNOWN

    /** Validates [picked], writes it to [systemDir]/disksys.rom atomically and says what it is. */
    fun install(systemDir: File, picked: ByteArray): Check {
        val bios = normalize(picked)
        systemDir.mkdirs()
        val target = File(systemDir, FILE_NAME)
        val tmp = File(systemDir, "$FILE_NAME.tmp")
        tmp.writeBytes(bios)
        if (!tmp.renameTo(target)) {
            tmp.delete()
            throw IOException("Couldn't save the BIOS file")
        }
        return check(bios)
    }

    fun remove(systemDir: File) { File(systemDir, FILE_NAME).delete() }

    /** Status line for Settings, or null when not installed. */
    fun status(systemDir: File): Check? {
        val f = File(systemDir, FILE_NAME)
        if (!installed(systemDir)) return null
        return check(f.readBytes())
    }
}
