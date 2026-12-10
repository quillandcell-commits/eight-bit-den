package com.quillandcell.eightbitden.data.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchMatchTest {
    @Test
    fun punctuationCaseAndOrderDontMatter() {
        assertTrue(SearchMatch.matches("Mario Bros 3", "Super Mario Bros. 3"))
        assertTrue(SearchMatch.matches("mario bros. 3", "Super Mario Bros 3"))
        assertTrue(SearchMatch.matches("zelda legend", "The Legend of Zelda"))
        assertTrue(SearchMatch.matches("hogans alley", "Hogan's Alley"))
        assertTrue(SearchMatch.matches("spiderman", "Spider-Man - Return of the Sinister Six"))
        assertTrue(SearchMatch.matches("pokemon", "Pokémon Yellow"))
        assertTrue(SearchMatch.matches("ninja turtles", "Teenage Mutant Ninja Turtles II - The Arcade Game"))
        assertTrue(SearchMatch.matches("bomberman", "Bomberman II", null))
        assertTrue("partial words count", SearchMatch.matches("castlev", "Castlevania"))
    }

    @Test
    fun anyFieldCanMatchAndEveryWordIsNeeded() {
        assertTrue(SearchMatch.matches("usa", "Contra", "Contra (USA).nes"))
        assertFalse(SearchMatch.matches("mario 4", "Super Mario Bros. 3"))
        assertFalse(SearchMatch.matches("metroid", "Kid Icarus", null))
        assertTrue("empty query shows everything", SearchMatch.matches("  ", "Anything"))
        assertTrue("punctuation-only query too", SearchMatch.matches(" . - ", "Anything"))
    }

    @Test
    fun normalizeIsPlainWords() {
        assertEquals("spider man and co", SearchMatch.normalize("Spider-Man & Co."))
        assertEquals("super mario bros 3", SearchMatch.normalize("  Super Mario Bros. 3 "))
    }
}
