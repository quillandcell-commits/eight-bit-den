package com.quillandcell.eightbitden.cheats

import org.junit.Assert.assertEquals
import org.junit.Test

class CheatFilesTest {
    @Test
    fun retroArchCht() {
        val text = """
            cheats = 3

            cheat0_desc = "Infinite lives"
            cheat0_code = "SXIOPO"
            cheat0_enable = true

            cheat1_desc = "Start on world 8"
            cheat1_code = "0012:07+AEPPGIZA"
            cheat1_enable = false

            cheat2_desc = "Broken"
            cheat2_code = "not a code"
            cheat2_enable = false
        """.trimIndent()
        val r = CheatFiles.parse(text.toByteArray())
        assertEquals(listOf(
            CheatFiles.Entry("Infinite lives", "SXIOPO", true),
            CheatFiles.Entry("Start on world 8", "0012:07+AEPPGIZA", false),
        ), r.entries)
        assertEquals(1, r.skipped)
    }

    @Test
    fun fceuxChtFiles() {
        val text = "S:075A:09:Infinite lives\nSC:C0F7:16:12:Red sky\n:0012:00:Freeze scroll\n"
        val r = CheatFiles.parse(text.toByteArray())
        assertEquals(listOf(
            CheatFiles.Entry("Infinite lives", "075A:09", false),
            CheatFiles.Entry("Red sky", "C0F7?12:16", false),
            CheatFiles.Entry("Freeze scroll", "0012:00", false),
        ), r.entries)
        assertEquals(0, r.skipped)
    }

    @Test
    fun plainLists() {
        val text = "# Mario\nSXIOPO\tInfinite lives\n0005A709\tMoon jump\nAEPPGIZA Level select\n\nnonsense line here\n"
        val r = CheatFiles.parse(text.toByteArray())
        assertEquals(listOf(
            CheatFiles.Entry("Infinite lives", "SXIOPO", false),
            CheatFiles.Entry("Moon jump", "0005A709", false),
            CheatFiles.Entry("Level select", "AEPPGIZA", false),
        ), r.entries)
        assertEquals(1, r.skipped)
    }

    @Test
    fun junkIsIgnored() {
        assertEquals(0, CheatFiles.parse("hello world".toByteArray()).entries.size)
        assertEquals(0, CheatFiles.parse(ByteArray(0)).entries.size)
    }
}
