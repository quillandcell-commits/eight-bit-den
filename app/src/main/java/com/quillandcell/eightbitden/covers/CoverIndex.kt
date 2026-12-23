package com.quillandcell.eightbitden.covers

import java.io.InputStream
import java.net.URLEncoder
import java.util.zip.GZIPInputStream

/** The libretro-thumbnails collection a game's box art lives in. */
enum class CoverSystem(val code: Char, val repo: String) {
    NES('N', "Nintendo_-_Nintendo_Entertainment_System"),
    FDS('F', "Nintendo_-_Family_Computer_Disk_System"),
}

/**
 * Game names from the libretro-database No-Intro lists (CC BY-SA 4.0, see
 * assets/licenses/NOTICES.txt), bundled as assets/covers/cover_index.tsv.gz:
 * one "N|F <tab> CRC32 <tab> name" line per dump. The CRC is the one 8-Bit Den already
 * computes: cartridge data without the 16-byte iNES header, or the whole Disk System image.
 *
 * Everything is matched on the device. The only thing that ever leaves it is the chosen name,
 * as part of an image URL ([urlFor]).
 */
class CoverIndex(lines: Sequence<String>) {
    private val byCrc = HashMap<Long, String>()
    /** "N" + normalized title -> every dump name with that title. */
    private val byTitle = HashMap<String, MutableList<String>>()
    private val names = HashSet<String>()

    init {
        for (line in lines) {
            val parts = line.split('\t')
            if (parts.size != 3 || parts[0].length != 1) continue
            val code = parts[0][0]
            val crc = parts[1].toLongOrNull(16) ?: continue
            val name = parts[2]
            byCrc.putIfAbsent(key(code, crc), name)
            byTitle.getOrPut("$code${normalize(name)}") { mutableListOf() }.let { if (name !in it) it += name }
            names += "$code$name"
        }
    }

    val size: Int get() = byCrc.size

    fun nameForCrc(system: CoverSystem, crc32: Long): String? = byCrc[key(system.code, crc32 and 0xFFFFFFFFL)]

    /**
     * Up to [max] names to try, best first: the exact checksum match, then the file's own name
     * when it already is a No-Intro name, then dumps with the same cleaned-up title (the
     * file's region first, finished releases before prototypes, pirates and hacks).
     */
    fun candidates(system: CoverSystem, crc32: Long, fileName: String, max: Int = 3): List<String> {
        val out = LinkedHashSet<String>()
        nameForCrc(system, crc32)?.let(out::add)
        val stem = fileName.substringBeforeLast('.').trim()
        if ("${system.code}$stem" in names) out += stem
        val wanted = regionsOf(fileName)
        byTitle["${system.code}${normalize(stem)}"]
            ?.sortedWith(compareBy<String>({ penalty(it, wanted) }, { it.length }, { it }))
            ?.forEach { out += it }
        return out.take(max)
    }

    companion object {
        private const val BASE = "https://raw.githubusercontent.com/libretro-thumbnails/"

        /** Reads the list, gzipped or not (the Android build unpacks .gz assets and drops the extension). */
        fun load(open: () -> InputStream): CoverIndex {
            val raw = java.io.BufferedInputStream(open())
            raw.mark(2)
            val gz = raw.read() == 0x1F && raw.read() == 0x8B
            raw.reset()
            val stream: InputStream = if (gz) GZIPInputStream(raw) else raw
            return stream.bufferedReader(Charsets.UTF_8).use { CoverIndex(it.readLines().asSequence()) }
        }

        private fun key(code: Char, crc: Long) = (code.code.toLong() shl 32) or (crc and 0xFFFFFFFFL)

        /** libretro's thumbnail rule: these characters become '_' in file names. */
        fun thumbnailName(name: String): String = name.replace(Regex("[&*/:`<>?\\\\|\"]"), "_")

        /** HTTPS box-art URL for a dump name. The name is the only variable part. */
        fun urlFor(system: CoverSystem, name: String): String {
            val file = URLEncoder.encode(thumbnailName(name), "UTF-8").replace("+", "%20")
            return "$BASE${system.repo}/master/Named_Boxarts/$file.png"
        }

        fun isAllowedUrl(url: String): Boolean = url.startsWith(BASE) && !url.contains("..")

        /** "Legend of Zelda, The (USA) [!]" and "the_legend_of_zelda" both -> "thelegendofzelda". */
        fun normalize(name: String): String {
            var s = name.replace(Regex("\\s*[(\\[][^)\\]]*[)\\]]"), "").replace('_', ' ').trim()
            val article = Regex("^(.*?), (The|A|An)( - .*)?$", RegexOption.IGNORE_CASE).find(s)
            if (article != null) s = "${article.groupValues[2]} ${article.groupValues[1]}${article.groupValues[3]}"
            return s.lowercase().replace("&", "and").filter { it.isLetterOrDigit() }
        }

        private val REGION_WORDS = listOf("USA", "World", "Europe", "Japan", "Australia", "Germany", "France", "Spain", "Italy", "Korea", "Asia", "Brazil", "Canada", "Sweden")
        private val BAD_TAGS = listOf("Proto", "Beta", "Sample", "Demo", "Pirate", "Hack", "Unl", "Aftermarket", "Bootleg")

        private fun regionsOf(fileName: String): Set<String> {
            val tags = Regex("\\(([^)]*)\\)").findAll(fileName).flatMap { it.groupValues[1].split(',').map(String::trim) }.toSet()
            return REGION_WORDS.filter { it in tags }.toSet() +
                when { Regex("\\((U|US)\\)").containsMatchIn(fileName) -> setOf("USA"); Regex("\\((J|JP)\\)").containsMatchIn(fileName) -> setOf("Japan"); Regex("\\((E|EU)\\)").containsMatchIn(fileName) -> setOf("Europe"); else -> emptySet() }
        }

        private fun penalty(name: String, wanted: Set<String>): Int {
            var p = 0
            val tags = Regex("\\(([^)]*)\\)").findAll(name).flatMap { it.groupValues[1].split(',').map(String::trim) }.toSet()
            if (wanted.isNotEmpty() && tags.none { it in wanted }) p += 100
            if (BAD_TAGS.any { bad -> tags.any { it.startsWith(bad) } }) p += 50
            p += when {
                "USA" in tags -> 0
                "World" in tags -> 1
                "Europe" in tags -> 2
                "Japan" in tags -> 3
                else -> 4
            }
            p += tags.size // plainer names first: "(USA)" before "(USA) (Rev 1) (Virtual Console)"
            return p
        }
    }
}
