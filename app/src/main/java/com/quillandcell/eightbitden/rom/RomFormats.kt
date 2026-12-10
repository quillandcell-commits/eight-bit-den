package com.quillandcell.eightbitden.rom

/** File types the app opens. Everything is Bring-Your-Own-File: nothing is ever bundled. */
object RomFormats {
    /**
     * NES / Famicom: .nes (iNES 1.0 and NES 2.0), .unf / .unif (UNIF boards), .fds (Famicom Disk
     * System, needs the user's own disksys.rom) and .nsf (NES Sound Format music rips).
     */
    val ROM_EXTENSIONS = setOf("nes", "unf", "unif", "fds", "nsf")
    val ARCHIVE_EXTENSIONS = setOf("zip", "7z")

    /** RAR archives aren't opened (see docs/DECISIONS.md): the library explains instead. */
    val UNSUPPORTED_ARCHIVES = setOf("rar")

    /** Largest licensed NES games are 1 MB; multicarts and homebrew go to a few MB. 8 MB is generous. */
    const val MAX_ROM_BYTES = 8 * 1024 * 1024

    /** A .7z is read into memory to be opened (it needs random access); one game per archive is the norm. */
    const val MAX_7Z_BYTES = 64 * 1024 * 1024

    /** Memory the 7z decoder may use (its dictionary). 7-Zip's "Ultra" setting needs 64 MB. */
    const val MAX_7Z_DECODER_KB = 192 * 1024

    /** The file the core runs is named <save name>.<this>, so FCEUmm sees the right kind of file. */
    fun runExtension(header: NesHeader?): String = when (header?.format) {
        NesHeader.Format.UNIF -> "unf"
        NesHeader.Format.FDS -> "fds"
        NesHeader.Format.NSF -> "nsf"
        else -> "nes"
    }

    fun extensionOf(name: String): String = name.substringAfterLast('.', "").lowercase()
    fun isRom(name: String) = extensionOf(name) in ROM_EXTENSIONS
    /** Listed by the scanner. .rar is listed too, so the player is told why it can't be opened. */
    fun isSupported(name: String) = extensionOf(name).let { it in ROM_EXTENSIONS || it in ARCHIVE_EXTENSIONS || it in UNSUPPORTED_ARCHIVES }
    fun isUnsupportedArchive(name: String) = extensionOf(name) in UNSUPPORTED_ARCHIVES
}
