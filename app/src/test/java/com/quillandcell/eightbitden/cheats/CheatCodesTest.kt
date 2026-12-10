package com.quillandcell.eightbitden.cheats

import com.quillandcell.eightbitden.data.db.CheatFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CheatCodesTest {
    private fun valid(input: String) = CheatCodes.parse(input) as CheatCodes.Result.Valid
    private fun invalid(input: String) = CheatCodes.parse(input) as CheatCodes.Result.Invalid

    @Test
    fun gameGenieDecodesExactlyLikeTheCore() {
        // Codes the native tests feed to FCEUmm (native-tests/host_tests.cpp): $C0F7 = $16.
        assertEquals(CheatCodes.Decoded(0xC0F7, 0x16), CheatCodes.decode("TOYGYA"))
        assertEquals(CheatCodes.Decoded(0xC0F7, 0x16, 0x12), CheatCodes.decode("TONGYAZP"))
        // Well-known codes: Super Mario Bros. "SXIOPO" = infinite lives ($91D9 = $AD).
        assertEquals(CheatCodes.Decoded(0x91D9, 0xAD), CheatCodes.decode("SXIOPO"))
        assertEquals(CheatCodes.Decoded(0x8000, 0x00), CheatCodes.decode("AAAAAA"))
    }

    @Test
    fun gameGenieEncoderRoundTrips() {
        for (address in listOf(0x8000, 0x91D9, 0xC0F7, 0xFFFF)) for (value in listOf(0, 0x16, 0xAD, 0xFF)) {
            assertEquals(CheatCodes.Decoded(address, value), CheatCodes.decode(CheatCodes.encodeGameGenie(address, value)))
            assertEquals(CheatCodes.Decoded(address, value, 0x5A), CheatCodes.decode(CheatCodes.encodeGameGenie(address, value, 0x5A)))
        }
        assertEquals("TOYGYA", CheatCodes.encodeGameGenie(0xC0F7, 0x16))
        assertEquals("TONGYAZP", CheatCodes.encodeGameGenie(0xC0F7, 0x16, 0x12))
    }

    @Test
    fun formatsAreRecognisedAndNormalised() {
        assertEquals(listOf("SXIOPO"), valid("sxiopo").codes)
        assertEquals(CheatFormat.GAME_GENIE, valid("SXIOPO").format)
        assertEquals(listOf("AEPPGIZA"), valid("AEPP-GIZA").codes)
        assertEquals(CheatFormat.PRO_ACTION_REPLAY, valid("0005a709").format)
        assertEquals(listOf("0005A709"), valid("0005a709").codes)
        assertEquals(CheatCodes.Decoded(0x05A7, 0x09), CheatCodes.decode("0005A709"))
        assertEquals(listOf("0012:09"), valid("0012:09").codes)
        assertEquals(listOf("C0F7?12:16"), valid("c0f7?12:16").codes)
        assertEquals(CheatCodes.Decoded(0xC0F7, 0x16, 0x12), CheatCodes.decode("C0F7?12:16"))
        assertEquals(CheatFormat.RAW, valid("0012:09").format)
    }

    @Test
    fun severalCodesInOneCheat() {
        val r = valid("SXIOPO + 0012:09\nAEPPGIZA")
        assertEquals(listOf("SXIOPO", "0012:09", "AEPPGIZA"), r.codes)
        assertEquals(CheatFormat.RAW, r.format) // mixed
    }

    @Test
    fun junkIsRefusedWithAReason() {
        assertTrue(invalid("").message.isNotBlank())
        assertTrue(invalid("HELLO").message.contains("HELLO"))
        assertTrue(invalid("SXIOPB").message.isNotBlank())      // B isn't a Game Genie letter
        assertTrue(invalid("12345").message.isNotBlank())
        assertNull(CheatCodes.decode("SXIOP"))
    }
}
