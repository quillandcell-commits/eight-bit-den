package com.quillandcell.eightbitden.covers

import com.quillandcell.eightbitden.data.db.GameEntity
import com.quillandcell.eightbitden.ui.library.LibrarySort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CoverIndexTest {
    private val index = CoverIndex(
        sequenceOf(
            "N\t1ED5C801\tSuper Plumber 3 (Europe)",
            "N\tA0B0C0D0\tSuper Plumber 3 (USA)",
            "N\tA0B0C0D1\tSuper Plumber 3 (USA) (Rev 1)",
            "N\tA0B0C0D2\tSuper Plumber 3 (Japan) (Proto)",
            "N\t11111111\tLegend of Tiles, The (USA)",
            "F\t22222222\tDisk Quest (Japan)",
            "garbage line",
        ),
    )

    @Test fun matchesByChecksumFirst() {
        assertEquals("Super Plumber 3 (Europe)", index.candidates(CoverSystem.NES, 0x1ED5C801L, "whatever.nes").first())
        assertEquals("Disk Quest (Japan)", index.nameForCrc(CoverSystem.FDS, 0x22222222L))
        assertNull(index.nameForCrc(CoverSystem.NES, 0x22222222L)) // other system
    }

    @Test fun fallsBackToTheCleanedUpFileNamePreferringItsRegionAndFinishedReleases() {
        assertEquals(
            listOf("Super Plumber 3 (USA)", "Super Plumber 3 (USA) (Rev 1)", "Super Plumber 3 (Europe)"),
            index.candidates(CoverSystem.NES, 0, "super_plumber_3.nes"),
        )
        assertEquals("Super Plumber 3 (Japan) (Proto)", index.candidates(CoverSystem.NES, 0, "Super Plumber 3 (Japan).nes").first())
        assertEquals("Legend of Tiles, The (USA)", index.candidates(CoverSystem.NES, 0, "The Legend of Tiles (U) [!].nes").first())
        assertTrue(index.candidates(CoverSystem.NES, 0, "Unknown Homebrew.nes").isEmpty())
    }

    @Test fun urlsAreHttpsToLibretroThumbnailsWithOnlyTheNameEncoded() {
        val url = CoverIndex.urlFor(CoverSystem.NES, "Bomb & Run: Part 2? (USA)")
        assertEquals(
            "https://raw.githubusercontent.com/libretro-thumbnails/Nintendo_-_Nintendo_Entertainment_System/master/Named_Boxarts/Bomb%20_%20Run_%20Part%202_%20%28USA%29.png",
            url,
        )
        assertTrue(CoverIndex.isAllowedUrl(url))
        assertFalse(CoverIndex.isAllowedUrl("http://raw.githubusercontent.com/libretro-thumbnails/x.png"))
        assertFalse(CoverIndex.isAllowedUrl("https://example.com/libretro-thumbnails/x.png"))
    }

    @Test fun bundledIndexLoadsAndKnowsHomebrew() {
        val real = CoverIndex.load { File("src/main/assets/covers/cover_index.tsv.gz").inputStream() }
        assertTrue(real.size > 6000)
        assertEquals("Lawn Mower (World) (v1.12)", real.nameForCrc(CoverSystem.NES, 0x3CC4AB3CL))
    }

    private fun game(title: String, played: Long?, seconds: Long, added: Long) = GameEntity(
        folderId = 1, documentUri = title, fileName = "$title.nes", displayTitle = title, headerTitle = null, region = null,
        mapMode = null, chip = null, romSizeBytes = 0, sramSizeBytes = 0, crc32 = 0, saveName = title, fileSize = 0,
        fileLastModified = 0, addedAt = added, lastPlayedAt = played, playTimeSeconds = seconds,
    )

    @Test fun librarySorts() {
        val games = listOf(game("beta", 5, 100, 1), game("Alpha", null, 0, 3), game("Gamma", 9, 50, 2))
        assertEquals(listOf("Alpha", "beta", "Gamma"), LibrarySort.A_Z.sort(games).map { it.displayTitle })
        assertEquals(listOf("Gamma", "beta", "Alpha"), LibrarySort.RECENTLY_PLAYED.sort(games).map { it.displayTitle })
        assertEquals(listOf("beta", "Gamma", "Alpha"), LibrarySort.MOST_PLAYED.sort(games).map { it.displayTitle })
        assertEquals(listOf("Alpha", "Gamma", "beta"), LibrarySort.RECENTLY_ADDED.sort(games).map { it.displayTitle })
    }
}
