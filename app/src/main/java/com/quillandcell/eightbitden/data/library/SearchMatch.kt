package com.quillandcell.eightbitden.data.library

import java.text.Normalizer

/**
 * Forgiving library search: case, accents and punctuation don't matter, and the query's words can
 * come in any order. "mario bros 3" finds "Super Mario Bros. 3", "zelda legend" finds
 * "The Legend of Zelda", "pokemon" finds "Pokémon", "spiderman" finds "Spider-Man".
 */
object SearchMatch {
    private val MARKS = Regex("\\p{Mn}+")
    private val NOT_ALNUM = Regex("[^a-z0-9]+")

    /** Lower-case words with accents and punctuation removed ("Spider-Man & Co." -> "spider man and co"). */
    fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").lowercase()
            .replace("&", " and ")
            .replace("'", "")            // "hogan's" -> "hogans"
            .replace(NOT_ALNUM, " ").trim()

    /** True if every word of [query] appears in at least one of [fields] (empty query: everything). */
    fun matches(query: String, vararg fields: String?): Boolean {
        val words = normalize(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return true
        val haystack = fields.filterNotNull().joinToString(" ") { normalize(it) }
        val squashed = haystack.replace(" ", "")   // "spiderman" vs "spider man"
        return words.all { it in haystack || it in squashed }
    }
}
