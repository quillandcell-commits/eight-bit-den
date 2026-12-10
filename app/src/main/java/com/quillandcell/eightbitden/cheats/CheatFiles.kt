package com.quillandcell.eightbitden.cheats

/**
 * Reads cheat files made for other emulators, so people can bring their collections:
 *
 *  * RetroArch `.cht`:  `cheats = 2` / `cheat0_desc = "..."` / `cheat0_code = "..."` / `cheat0_enable = true`
 *  * FCEUX / NES.emu `.cht`:  `[S][C]:AAAA:VV[:CC]:Description` per line (S = ROM substitute,
 *    C = a compare value follows), e.g. `S:0012:09:Infinite lives` or `SC:C0F7:16:12:Red sky`.
 *  * Plain lists (`.txt` / `.pat`): one cheat per line, the code then a tab (or spaces) and its
 *    description, e.g. `SXIOPO<TAB>Infinite lives`. Lines starting with `#` or `;` are comments.
 *
 * Pure Kotlin, unit-tested. Codes are checked with [CheatCodes]; ones it can't use are skipped.
 */
object CheatFiles {

    data class Entry(val description: String, val code: String, val enabled: Boolean)
    data class Result(val entries: List<Entry>, val skipped: Int)

    private const val MAX_ENTRIES = 500
    /** UTF-8 byte-order mark some Windows editors put at the start of text files. */
    private val BOM = 0xFEFF.toChar().toString()

    fun parse(bytes: ByteArray): Result {
        val text = bytes.toString(Charsets.UTF_8).removePrefix(BOM)
        val raw = when {
            Regex("(?m)^\\s*cheats\\s*=").containsMatchIn(text) -> retroArch(text)
            FCEUX_LINE.containsMatchIn(text) -> fceux(text)
            else -> pat(text)
        }
        val ok = raw.take(MAX_ENTRIES).filter { CheatCodes.parse(it.code) is CheatCodes.Result.Valid }
        return Result(ok, raw.size - ok.size)
    }

    /** FCEUX: optional S / C flags, then address:value[:compare]:name. */
    private val FCEUX_LINE = Regex("(?m)^\\s*([SC]{0,2}):?([0-9A-Fa-f]{4}):([0-9A-Fa-f]{2})(?::([0-9A-Fa-f]{2}))?:(.*)$")

    private fun fceux(text: String): List<Entry> = FCEUX_LINE.findAll(text).mapNotNull { m ->
        val flags = m.groupValues[1].uppercase()
        val address = m.groupValues[2].uppercase()
        val value = m.groupValues[3].uppercase()
        val compare = m.groupValues[4].uppercase()
        val name = m.groupValues[5].trim()
        // Without the C flag the third number is part of the name (FCEUX only writes it with C).
        val code = if ('C' in flags && compare.isNotEmpty()) "$address?$compare:$value" else "$address:$value"
        val description = if ('C' !in flags && compare.isNotEmpty()) "$compare:$name".trim(':') else name
        Entry(description.ifEmpty { code }, code, enabled = false)
    }.toList()

    private fun retroArch(text: String): List<Entry> {
        val values = HashMap<String, String>()
        for (line in text.lineSequence()) {
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            values[line.substring(0, eq).trim().lowercase()] = line.substring(eq + 1).trim().removeSurrounding("\"")
        }
        val count = values["cheats"]?.toIntOrNull() ?: return emptyList()
        return (0 until count.coerceAtMost(MAX_ENTRIES)).mapNotNull { i ->
            val code = values["cheat${i}_code"]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Entry(
                description = values["cheat${i}_desc"]?.takeIf { it.isNotBlank() } ?: code,
                code = code,
                enabled = values["cheat${i}_enable"]?.equals("true", ignoreCase = true) == true,
            )
        }
    }

    /** `.pat`: "<code>[<code>...]<tab or spaces><description>". Codes come first on the line. */
    private fun pat(text: String): List<Entry> = text.lineSequence().mapNotNull { line ->
        val t = line.trim()
        if (t.isEmpty() || t.startsWith("#") || t.startsWith(";")) return@mapNotNull null
        val code = t.substringBefore('\t').trim().substringBefore("  ").trim().let { first ->
            // "CODE Description" with a single space: take the first word if it's a code.
            if (CheatCodes.parse(first) is CheatCodes.Result.Valid) first else t.substringBefore(' ')
        }
        if (code.isEmpty()) return@mapNotNull null
        val description = t.removePrefix(code).trim().ifEmpty { code }
        Entry(description, code, enabled = false)
    }.toList()
}
