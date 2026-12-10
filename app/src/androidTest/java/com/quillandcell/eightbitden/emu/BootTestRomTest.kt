package com.quillandcell.eightbitden.emu

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File
import kotlin.math.abs

/**
 * Acceptance test, on a real device or the Android Studio emulator: the ClownMDEmu core
 * loads through the JNI bridge, boots our homebrew ROM, and produces video, 48 kHz audio and
 * a battery save. (Same checks as native-tests/, but on Android/ARM.)
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class BootTestRomTest {

    companion object {
        private lateinit var saveDir: File

        @BeforeClass
        @JvmStatic
        fun bootCore() {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            saveDir = File(context.cacheDir, "test-saves").apply { deleteRecursively(); mkdirs() }
            val systemDir = File(context.cacheDir, "test-system").apply { mkdirs() }
            val rom = File(context.cacheDir, "den_test_pattern.nes")
            context.assets.open("testrom/den_test_pattern.nes").use { input ->
                rom.outputStream().use { input.copyTo(it) }
            }
            assertNull(NativeBridge.nativeInit(NativeBridge.CORE_LIBRARY, systemDir.absolutePath, saveDir.absolutePath))
            assertNull(NativeBridge.nativeLoadGame(rom.absolutePath))
        }
    }

    @Test
    fun a_reportsNtscTiming() {
        assertEquals(59.94, NativeBridge.nativeFps(), 0.05)
        assertEquals("the host resamples to 48 kHz", 48000.0, NativeBridge.nativeSampleRate(), 0.5)
    }

    @Test
    fun b_producesMovingVideo() {
        NativeBridge.nativeRunFramesForTest(120)
        val (w, h, colors, hash1) = NativeBridge.nativeLatestFrameInfoForTest().toList()
        assertTrue("frame ${w}x$h", w == 256 && h == 224)
        assertTrue("only $colors colors - picture is blank", colors >= 8)
        NativeBridge.nativeRunFramesForTest(1)
        val hash2 = NativeBridge.nativeLatestFrameInfoForTest()[3]
        assertNotEquals("frames stopped changing", hash1, hash2)
    }

    @Test
    fun c_producesAudibleSound() {
        NativeBridge.nativeDrainAudioForTest()
        var frames = 0.0
        var sumSq = 0.0
        repeat(60) { // one emulated second, drained every frame like the audio thread would
            NativeBridge.nativeRunFramesForTest(1)
            val (n, rms) = NativeBridge.nativeDrainAudioForTest().toList()
            frames += n
            sumSq += rms * rms * n
        }
        val rms = kotlin.math.sqrt(sumSq / frames)
        val expected = NativeBridge.nativeSampleRate() * 60 / NativeBridge.nativeFps()
        assertTrue("got $frames audio frames, expected ~$expected", abs(frames - expected) < expected * 0.05)
        assertTrue("rms $rms - silent", rms > 300)
    }

    @Test
    fun d_writesBatterySave() {
        // Holding A makes the test ROM count up a byte in its battery RAM.
        NativeBridge.nativeSetButtons(0, com.quillandcell.eightbitden.input.PadBits.A)
        NativeBridge.nativeRunFramesForTest(3)
        NativeBridge.nativeSetButtons(0, 0)
        assertTrue(NativeBridge.nativeFlushSram())
        val srm = File(saveDir, "den_test_pattern.srm")
        assertTrue("no .srm in $saveDir", srm.exists())
        assertTrue("battery save is empty", srm.readBytes().any { it != 0.toByte() })
    }

    @Test
    fun e_rewindsOnDeviceWithinFrameBudget() {
        NativeBridge.nativeSetRewindConfig(32, 2)
        NativeBridge.nativeSetRewindEnabled(true)
        NativeBridge.nativeStart() // real emulation thread + audio
        try {
            Thread.sleep(2000)
            val history = NativeBridge.nativeRewindSeconds()
            val captureMicros = NativeBridge.nativeRewindCaptureMicros()
            Log.i("BootTestRomTest", "rewind: %.2f s history, capture %d us per snapshot".format(history, captureMicros))
            assertTrue("history $history s after 2 s of play", history in 1.5..2.2)
            // One snapshot every 2nd frame must cost far less than a frame (16.6 ms).
            assertTrue("capture takes $captureMicros us", captureMicros < 4000)

            NativeBridge.nativeSetRewinding(true)
            Thread.sleep(600)
            val during = NativeBridge.nativeRewindSeconds()
            NativeBridge.nativeSetRewinding(false)
            assertTrue("rewind didn't go back ($history -> $during)", during < history - 0.5)
            Thread.sleep(300)
            assertTrue("recording didn't resume", NativeBridge.nativeRewindSeconds() > during)
        } finally {
            NativeBridge.nativeSetRewinding(false)
            NativeBridge.nativeStop()
        }
    }

    @Test
    fun f_saveStatesThumbnailsAndCheats() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val state = File(context.cacheDir, "test-slot1.state")
        NativeBridge.nativeRunFramesForTest(5)
        assertNull(NativeBridge.nativeSaveState(state.absolutePath))
        assertTrue("state file is ${state.length()} bytes", state.length() > 100_000)
        val frame = NativeBridge.nativeCaptureFrame()!!
        assertEquals(256, frame[0])
        assertEquals(224, frame[1])
        assertEquals(2 + 256 * 224, frame.size)
        NativeBridge.nativeRunFramesForTest(30)
        assertNull(NativeBridge.nativeLoadState(state.absolutePath))
        assertTrue(NativeBridge.nativeLoadState(File(context.cacheDir, "missing.state").absolutePath) != null)

        // PAR RAM cheat freezes the test ROM's frame counter (and so its scrolling).
        NativeBridge.nativeSetCheats(arrayOf("FF0001:0000"))
        NativeBridge.nativeRunFramesForTest(2)
        val a = NativeBridge.nativeLatestFrameInfoForTest()[3]
        NativeBridge.nativeRunFramesForTest(1)
        assertEquals(a, NativeBridge.nativeLatestFrameInfoForTest()[3])
        NativeBridge.nativeSetCheats(emptyArray())
        NativeBridge.nativeRunFramesForTest(2)
        val b = NativeBridge.nativeLatestFrameInfoForTest()[3]
        NativeBridge.nativeRunFramesForTest(1)
        assertNotEquals(b, NativeBridge.nativeLatestFrameInfoForTest()[3])
    }

    @Test
    fun g_unloads() {
        NativeBridge.nativeUnloadGame()
    }
}
