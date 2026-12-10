package com.quillandcell.eightbitden.cheats

import com.quillandcell.eightbitden.data.db.CheatFormat

/**
 * Checks, decodes and normalises NES / Famicom cheat codes before they go to the core.
 * Pure Kotlin, unit-tested (the Game Genie decoding matches FCEUmm's FCEUI_DecodeGG bit for bit).
 *
 * Accepted (case-insensitive, one or more per cheat, separated by + , ; or spaces / new lines):
 *   Game Genie, 6 letters      SXIOPO        (letters A P Z L G I T Y E O X U K S V N)
 *   Game Genie, 8 letters      AEPPGIZA      (with a compare value: patches only the right bank)
 *   Pro Action Replay          0005A709      (8 hex digits: ??AAAAVV)
 *   Raw                        0012:09       (address:value; RAM below $0800 or ROM $8000+)
 *   Raw with compare           C0F7?12:16    (address?compare:value)
 */
object CheatCodes {

    /** A decoded code: what the console will see. [compare] = -1 when there is none. */
    data class Decoded(val address: Int, val value: Int, val compare: Int = -1) {
        val isRom: Boolean get() = address >= 0x8000
    }

    sealed interface Result {
        data class Valid(val codes: List<String>, val format: CheatFormat) : Result
        data class Invalid(val message: String) : Result
    }

    const val GG_LETTERS = "APZLGITYEOXUKSVN"
    private val HEX = Regex("^[0-9A-F]+$")
    private val RAW = Regex("^([0-9A-F]{4})(?:\\?([0-9A-F]{2}))?:([0-9A-F]{2})$")

    fun parse(input: String): Result {
        val tokens = input.uppercase().split(Regex("[+,;\\s]+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return Result.Invalid("Enter at least one code")
        val codes = mutableListOf<String>()
        val formats = mutableSetOf<CheatFormat>()
        for (token in tokens) {
            val (code, format) = normalise(token)
                ?: return Result.Invalid("“$token” isn't a Game Genie (6 or 8 letters), Pro Action Replay (8 hex digits) or raw (AAAA:VV) code")
            codes += code
            formats += format
        }
        return Result.Valid(codes, formats.singleOrNull() ?: CheatFormat.RAW)
    }

    /** Canonical form the core accepts ("SXIOPO" / "0005A709" / "0012:09"), or null if not a code. */
    fun normalise(token: String): Pair<String, CheatFormat>? {
        val t = token.uppercase().replace("-", "")
        if ((t.length == 6 || t.length == 8) && t.all { it in GG_LETTERS }) return t to CheatFormat.GAME_GENIE
        if (t.length == 8 && HEX.matches(t)) return t to CheatFormat.PRO_ACTION_REPLAY
        RAW.matchEntire(token.uppercase())?.let { m ->
            val (a, c, v) = m.destructured
            return (if (c.isEmpty()) "$a:$v" else "$a?$c:$v") to CheatFormat.RAW
        }
        return null
    }

    /** Decodes a canonical code (as [normalise] returns it). */
    fun decode(code: String): Decoded? {
        val t = code.uppercase()
        RAW.matchEntire(t)?.let { m ->
            val (a, c, v) = m.destructured
            return Decoded(a.toInt(16), v.toInt(16), if (c.isEmpty()) -1 else c.toInt(16))
        }
        if (t.length == 8 && HEX.matches(t)) {
            // FCEUmm's FCEUI_DecodePAR: the first byte is ignored, then address hi, lo, value.
            return Decoded((t.substring(2, 4).toInt(16) shl 8) or t.substring(4, 6).toInt(16), t.substring(6, 8).toInt(16))
        }
        if ((t.length != 6 && t.length != 8) || !t.all { it in GG_LETTERS }) return null
        val n = t.map { GG_LETTERS.indexOf(it) }
        var a = 0x8000
        var v = 0
        var c = 0
        v = v or (n[0] and 7) or ((n[0] and 8) shl 4)
        v = v or ((n[1] and 7) shl 4); a = a or ((n[1] and 8) shl 4)
        a = a or ((n[2] and 7) shl 4)
        a = a or ((n[3] and 7) shl 12) or (n[3] and 8)
        a = a or (n[4] and 7) or ((n[4] and 8) shl 8)
        return if (t.length == 6) {
            a = a or ((n[5] and 7) shl 8); v = v or (n[5] and 8)
            Decoded(a, v)
        } else {
            a = a or ((n[5] and 7) shl 8); c = c or (n[5] and 8)
            c = c or (n[6] and 7) or ((n[6] and 8) shl 4)
            c = c or ((n[7] and 7) shl 4); v = v or (n[7] and 8)
            Decoded(a, v, c)
        }
    }

    /** Builds a Game Genie code (6 letters, or 8 with [compare]) for a ROM address $8000-$FFFF. */
    fun encodeGameGenie(address: Int, value: Int, compare: Int = -1): String {
        require(address in 0x8000..0xFFFF && value in 0..255 && compare in -1..255)
        val n = IntArray(8)
        n[0] = (value and 7) or ((value shr 4) and 8)
        n[1] = ((value shr 4) and 7) or ((address shr 4) and 8)
        n[2] = ((address shr 4) and 7) or (if (compare >= 0) 8 else 0)
        n[3] = ((address shr 12) and 7) or (address and 8)
        n[4] = (address and 7) or ((address shr 8) and 8)
        n[5] = ((address shr 8) and 7) or ((if (compare >= 0) compare else value) and 8)
        if (compare < 0) return (0 until 6).joinToString("") { GG_LETTERS[n[it]].toString() }
        n[6] = (compare and 7) or ((compare shr 4) and 8)
        n[7] = ((compare shr 4) and 7) or (value and 8)
        return n.joinToString("") { GG_LETTERS[it].toString() }
    }
}
