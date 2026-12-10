package com.quillandcell.eightbitden.rom

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.nio.file.Files

class FdsBiosTest {
    // Never the real BIOS (copyrighted): an 8 KB stand-in.
    private val fake = ByteArray(FdsBios.SIZE) { (it * 13).toByte() }

    @Test
    fun installsAnEightKilobyteFileAndSaysItIsUnknown() {
        val dir = Files.createTempDirectory("bios").toFile()
        assertFalse(FdsBios.installed(dir))
        assertNull(FdsBios.status(dir))
        assertEquals(FdsBios.Check.UNKNOWN, FdsBios.install(dir, fake))
        assertTrue(FdsBios.installed(dir))
        assertArrayEquals(fake, dir.resolve(FdsBios.FILE_NAME).readBytes())
        assertEquals(FdsBios.Check.UNKNOWN, FdsBios.status(dir))
        FdsBios.remove(dir)
        assertFalse(FdsBios.installed(dir))
        dir.deleteRecursively()
    }

    @Test
    fun headeredDumpsAreTrimmedAndWrongSizesRefused() {
        val headered = byteArrayOf(0x4E, 0x45, 0x53, 0x1A) + ByteArray(12) + fake
        assertArrayEquals(fake, FdsBios.normalize(headered))
        for (size in listOf(0, 4096, 8191, 8193, 16384)) {
            try {
                FdsBios.normalize(ByteArray(size))
                throw AssertionError("$size bytes accepted")
            } catch (e: IOException) {
                assertTrue(e.message!!.contains("8 KB"))
            }
        }
    }

    @Test
    fun md5IsLowerCaseHex() {
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", FdsBios.md5(ByteArray(0)))
        assertEquals(32, FdsBios.KNOWN_MD5.length)
        assertEquals(FdsBios.Check.UNKNOWN, FdsBios.check(fake))
    }
}
