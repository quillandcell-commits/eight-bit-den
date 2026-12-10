package com.quillandcell.eightbitden.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerPortTest {
    private val pad1 = Controller(deviceId = 5, descriptor = "aaa", name = "8BitDo")
    private val pad1Twin = Controller(deviceId = 6, descriptor = "aaa", name = "8BitDo") // same pad listed twice
    private val pad2 = Controller(deviceId = 9, descriptor = "bbb", name = "Xbox")
    private val pad3 = Controller(deviceId = 12, descriptor = "ccc", name = "DualSense")

    @Test
    fun oneControllerIsAlwaysPlayerOne() {
        assertEquals(0, playerPort(listOf(pad1), 5, swap = false))
        assertEquals(0, playerPort(listOf(pad1), 5, swap = true))
        assertEquals("a pad Android lists twice is still one player", 0, playerPort(listOf(pad1, pad1Twin), 6, swap = false))
    }

    @Test
    fun secondControllerIsPlayerTwoAndSwapWorks() {
        val both = listOf(pad1, pad1Twin, pad2)
        assertEquals(0, playerPort(both, 5, swap = false))
        assertEquals(0, playerPort(both, 6, swap = false))
        assertEquals(1, playerPort(both, 9, swap = false))
        assertEquals(1, playerPort(both, 5, swap = true))
        assertEquals(0, playerPort(both, 9, swap = true))
    }

    @Test
    fun extraControllersAndUnknownDevicesPlayAsPlayerOne() {
        val three = listOf(pad1, pad2, pad3)
        assertEquals(0, playerPort(three, 12, swap = false))
        assertEquals(0, playerPort(three, 999, swap = false))
    }

    @Test
    fun multitapGivesUpToFourPlayers() {
        val pads = (1..6).map { Controller(deviceId = it, descriptor = "d$it", name = "Pad $it") }
        assertEquals((0..3).toList() + 0 + 0, pads.map { playerPort(pads, it.deviceId, swap = false, players = 4) })
        assertEquals(1, playerPort(pads, 1, swap = true, players = 4))
        assertEquals(2, playerPort(pads, 3, swap = true, players = 4))
    }

    @Test
    fun consoleSetupRoundTripsAndFallsBackSafely() {
        val setup = PortDevices(ConsoleRegion.PAL, ZapperMode.ON, Multitap.FOUR_SCORE)
        assertEquals(setup, PortDevices.decode(setup.encode()))
        assertEquals(PortDevices.DEFAULT, PortDevices.decode("v2,THREE,NONE,USA"))   // Mega Den format
        assertEquals(PortDevices.DEFAULT, PortDevices.decode("junk"))
        assertEquals(PortDevices.DEFAULT, PortDevices.decode(null))
        assertEquals(PortDevices(region = ConsoleRegion.DENDY), PortDevices.decode("nes1,DENDY,NOPE,NOPE"))
    }

    @Test
    fun autoPicksTheZapperAndFourScoreForKnownGames() {
        val auto = PortDevices.DEFAULT
        assertTrue(auto.zapperOn(null, "Duck Hunt (World).nes"))
        assertTrue(auto.zapperOn(null, "Hogan's Alley"))
        assertFalse(auto.zapperOn(null, "Super Mario Bros. (World).nes"))
        assertFalse(PortDevices(zapper = ZapperMode.OFF).zapperOn(null, "Duck Hunt"))
        assertTrue(PortDevices(zapper = ZapperMode.ON).zapperOn(null, "Tetris"))
        assertEquals(Multitap.FOUR_SCORE, auto.resolvedMultitap(null, "Bomberman II (USA)"))
        assertEquals(4, auto.players(null, "Gauntlet II (USA)"))
        assertEquals(Multitap.NONE, auto.resolvedMultitap(null, "Contra (USA)"))
        assertEquals(2, auto.players(null, "Contra (USA)"))
        assertEquals(Multitap.FAMICOM_4P, PortDevices(multitap = Multitap.FAMICOM_4P).resolvedMultitap(null, "Contra"))
    }

    @Test
    fun regionValuesMatchTheCoreOption() {
        assertEquals(listOf("Auto", "NTSC", "PAL", "Dendy"), ConsoleRegion.entries.map { it.coreValue })
    }
}
