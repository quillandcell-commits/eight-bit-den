package com.quillandcell.eightbitden.rom

import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.utils.SeekableInMemoryByteChannel
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * An NES / Famicom game read from a file the user owns: the file's bytes (header included, as
 * the core wants them) and the name of the file inside an archive.
 */
class RomPayload(val romName: String, val bytes: ByteArray) {
    val header: NesHeader? by lazy { NesHeader.parse(bytes) }
}

/**
 * Reads a .nes / .unf / .fds / .nsf file, or the first one inside a .zip or .7z, from any stream.
 * Pure JVM (no Android), shared by the library scanner and the game launcher.
 */
object RomReader {

    /**
     * @param fileName the file's own name (decides plain ROM vs .zip)
     * @return null if the file holds no ROM (e.g. a .zip of something else)
     * @throws IOException on read errors, .rar archives, or files too large to be a game
     */
    fun read(input: InputStream, fileName: String): RomPayload? =
        when (RomFormats.extensionOf(fileName)) {
            "zip" -> firstRomInZip(input)
            "7z" -> firstRomIn7z(input)
            in RomFormats.ROM_EXTENSIONS -> RomPayload(fileName, readLimited(input))
            in RomFormats.UNSUPPORTED_ARCHIVES -> throw IOException("RAR archives can't be opened: extract the game or re-pack it as .zip or .7z")
            else -> null
        }

    private fun firstRomIn7z(input: InputStream): RomPayload? {
        val archive = readLimited(input, RomFormats.MAX_7Z_BYTES, "That .7z is too large (one game per archive, please)")
        try {
            SevenZFile.builder()
                .setSeekableByteChannel(SeekableInMemoryByteChannel(archive))
                .setMaxMemoryLimitKiB(RomFormats.MAX_7Z_DECODER_KB)
                .get()
                .use { sz ->
                    for (entry in sz.entries) {
                        val entryName = entry.name.substringAfterLast('/').substringAfterLast('\\')
                        if (entry.isDirectory || entryName.startsWith(".") || !RomFormats.isRom(entryName)) continue
                        if (entry.size > RomFormats.MAX_ROM_BYTES) throw IOException("File is too large to be an 8-bit game")
                        return RomPayload(entryName, sz.getInputStream(entry).use { readLimited(it) })
                    }
                    return null
                }
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) { // damaged archive, unsupported method, too much memory needed...
            throw IOException("Couldn't open that .7z (${e.message ?: e.javaClass.simpleName})", e)
        } catch (e: OutOfMemoryError) {
            throw IOException("That .7z needs too much memory to open; re-pack it as .zip", e)
        }
    }

    private fun firstRomInZip(input: InputStream): RomPayload? {
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: return null
                val entryName = entry.name.substringAfterLast('/')
                if (!entry.isDirectory && !entryName.startsWith(".") && RomFormats.isRom(entryName)) {
                    return RomPayload(entryName, readLimited(zip))
                }
            }
        }
    }

    /** Reads at most [limit] bytes so a malformed or hostile file can't exhaust memory. */
    fun readLimited(
        input: InputStream,
        limit: Int = RomFormats.MAX_ROM_BYTES,
        tooLarge: String = "File is too large to be an 8-bit game",
    ): ByteArray {
        val buffer = ByteArrayOutputStream()
        val chunk = ByteArray(64 * 1024)
        var total = 0
        while (true) {
            val n = input.read(chunk)
            if (n < 0) break
            total += n
            if (total > limit) throw IOException(tooLarge)
            buffer.write(chunk, 0, n)
        }
        return buffer.toByteArray()
    }
}

/**
 * Battery-save (.srm) file names.
 *
 * The host names the save after the file the core runs, so the app runs every game as
 * `cache/run/<saveName>.nes` (.fds / .unf / .nsf) and the save lands in `files/saves/<saveName>.srm`
 * (a plain battery-RAM dump: rename it to .sav for other NES emulators; export does that).
 *
 *  * Readable and portable: the user's own file name ("Super Mario Bros. 3 (USA) (Rev 1)"), which is what
 *    RetroArch and PC emulators use too, so exported saves just work.
 *  * Stable: chosen once when a game is added and stored in the database; renaming or moving
 *    the file later never changes it.
 *  * Collision-safe: if a *different* game (different CRC) already owns that name, a short CRC
 *    tag is added: "Game [1A2B3C4D]". Two copies of the *same* game share one save.
 */
object SaveNames {
    private val ILLEGAL = Regex("[\\\\/:*?\"<>|\\x00-\\x1F]")

    fun baseName(fileName: String): String =
        fileName.substringBeforeLast('.')
            .replace(ILLEGAL, "_")
            .trim().trim('.')
            .take(100)
            .ifEmpty { "game" }

    fun withCrcTag(base: String, crc32: Long): String = "$base [%08X]".format(crc32 and 0xFFFFFFFFL)

    /** [ownerCrcOf] returns the CRC of the game already using a name, or null if it's free. */
    fun choose(fileName: String, crc32: Long, ownerCrcOf: (String) -> Long?): String {
        val base = baseName(fileName)
        val owner = ownerCrcOf(base)
        if (owner == null || owner == crc32) return base
        val tagged = withCrcTag(base, crc32)
        val taggedOwner = ownerCrcOf(tagged)
        check(taggedOwner == null || taggedOwner == crc32) { "CRC collision on $tagged" }
        return tagged
    }
}
