package com.quillandcell.eightbitden.data.library

import com.quillandcell.eightbitden.data.db.GameEntity
import com.quillandcell.eightbitden.family.DenFamily
import com.quillandcell.eightbitden.family.ThisDen
import com.quillandcell.eightbitden.rom.NesHeader
import com.quillandcell.eightbitden.rom.RomFormats
import com.quillandcell.eightbitden.rom.RomPayload
import com.quillandcell.eightbitden.rom.RomReader
import com.quillandcell.eightbitden.rom.SaveNames
import java.io.IOException
import java.io.InputStream

/** One file or folder inside a user-granted folder. */
data class DocEntry(
    val uri: String,
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val lastModified: Long,
)

/** A folder tree the scanner can walk. On Android: SafDocumentTree. In tests: a fake. */
interface DocumentTree {
    val rootUri: String

    /** @throws IOException if the folder can't be listed (permission lost, SD card removed ...) */
    fun listChildren(dirUri: String): List<DocEntry>

    fun open(fileUri: String): InputStream
}

/** What the scanner needs from the database. Blocking calls: always run off the main thread. */
interface LibraryStore {
    fun gamesInFolder(folderId: Long): List<GameEntity>
    /** CRC of the game that already uses [saveName], or null if nobody does. */
    fun crcOwningSaveName(saveName: String): Long?
    /** A game the user opened on its own (no folder) with this CRC, if any. */
    fun singleFileGameWithCrc(crc32: Long): GameEntity?
    fun upsert(game: GameEntity): Long
    fun delete(ids: List<Long>)
    fun markScanned(folderId: Long, time: Long)
}

data class ScanResult(
    val found: Int = 0,
    val added: Int = 0,
    val updated: Int = 0,
    val moved: Int = 0,
    /** Games first opened as single files, now found in this folder (no duplicate entry). */
    val adopted: Int = 0,
    val removed: Int = 0,
    val notGames: Int = 0,
    /** False if part of the tree couldn't be listed; then nothing was removed. */
    val complete: Boolean = true,
    val unreadable: List<String> = emptyList(),
    /** Files for the other Den apps (package -> count), e.g. .gba files: Cartridge Den. */
    val otherConsoles: Map<String, Int> = emptyMap(),
)

/**
 * Finds NES / Famicom games (.nes, .unf, .fds, .nsf, .zip, .7z) in a folder tree and keeps the library in step with it.
 *
 *  * Fast rescans: files whose size and date haven't changed are not opened again.
 *  * Renamed / moved files keep their library entry (favorite, play time, save) by CRC match.
 *  * Removed files leave the library, but only after a complete listing: if the SD card is
 *    out or permission was lost, nothing is deleted.
 */
class LibraryScanner(
    private val store: LibraryStore,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    companion object {
        const val MAX_DEPTH = 8
        const val MAX_FILES = 20_000
        val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp")

        /**
         * "Super Mario Bros. 3 (USA) (Rev 1) [!].nes" -> "Super Mario Bros. 3";
         * "Legend of Zelda, The (USA).nes" -> "The Legend of Zelda". Falls back to the full name.
         */
        fun displayTitleOf(fileName: String): String {
            val stem = fileName.substringBeforeLast('.')
            var cleaned = stem.replace(Regex("\\s*[(\\[][^)\\]]*[)\\]]"), "").replace('_', ' ').replace(Regex("\\s+"), " ").trim()
            // No-Intro moves articles to the end: "Legend of Zelda, The" / "Adventures of Lolo, The - Part 2"
            val article = Regex("^(.*?), (The|A|An)( - .*)?$").find(cleaned)
            if (article != null) cleaned = "${article.groupValues[2]} ${article.groupValues[1]}${article.groupValues[3]}"
            return cleaned.ifEmpty { stem }
        }
    }

    /** @throws IOException if the folder itself can't be listed (nothing is changed then). */
    fun scanFolder(folderId: Long, tree: DocumentTree, onProgress: (Int) -> Unit = {}): ScanResult {
        val otherConsoles = mutableMapOf<String, Int>()
        val walked = walk(tree, otherConsoles)
        val files = walked.files
        val complete = walked.complete
        val existing = store.gamesInFolder(folderId)
        val byUri = existing.associateBy { it.documentUri }
        val walkedUris = files.mapTo(HashSet()) { it.uri }
        // Library entries whose file wasn't found: maybe renamed/moved (matched by CRC below).
        val orphans = existing.filter { it.documentUri !in walkedUris }.toMutableList()
        val noLongerGames = mutableListOf<Long>()
        val unreadable = mutableListOf<String>()
        var added = 0
        var updated = 0
        var moved = 0
        var adopted = 0
        var notGames = 0

        files.forEachIndexed { index, file ->
            onProgress(index + 1)
            val local = localCoverFor(file, walked)
            val old = byUri[file.uri]
            if (old != null && old.fileSize == file.size && old.fileLastModified == file.lastModified) {
                // Unchanged game: only pick up a cover image that was added, renamed or removed.
                if (old.localCoverUri != local) store.upsert(old.copy(localCoverUri = local))
                return@forEachIndexed
            }
            val ident: Identified = try {
                val payload = tree.open(file.uri).use { RomReader.read(it, file.name) }
                val header = payload?.header
                if (payload == null || header == null) {
                    notGames++
                    if (old != null) noLongerGames += old.id
                    return@forEachIndexed
                }
                Identified.Cartridge(payload, header)
            } catch (e: IOException) {
                unreadable += file.name
                return@forEachIndexed
            }

            when {
                old != null -> {
                    store.upsert(ident.refresh(old, file).copy(localCoverUri = local))
                    updated++
                }
                else -> {
                    val movedFrom = orphans.firstOrNull { it.crc32 == ident.crc32 }
                    if (movedFrom != null) {
                        orphans.remove(movedFrom)
                        store.upsert(ident.refresh(movedFrom, file).copy(documentUri = file.uri, localCoverUri = local))
                        moved++
                    } else {
                        val single = store.singleFileGameWithCrc(ident.crc32)
                        if (single != null) {
                            // Opened on its own earlier: move it into this folder, keeping its
                            // favorite, play time and save, instead of listing it twice.
                            store.upsert(ident.refresh(single, file).copy(folderId = folderId, documentUri = file.uri, localCoverUri = local))
                            adopted++
                        } else {
                            store.upsert(ident.create(folderId, file).copy(localCoverUri = local))
                            added++
                        }
                    }
                }
            }
        }

        val toRemove = if (complete) orphans.map { it.id } + noLongerGames else emptyList()
        if (toRemove.isNotEmpty()) store.delete(toRemove)
        store.markScanned(folderId, clock())
        return ScanResult(
            found = files.size, added = added, updated = updated, moved = moved, adopted = adopted,
            removed = toRemove.size, notGames = notGames, complete = complete, unreadable = unreadable,
            otherConsoles = otherConsoles,
        )
    }

    /** Builds the library entry for a game opened on its own (no folder). Null if not a game. */
    fun identifySingleFile(file: DocEntry, open: () -> InputStream): GameEntity? {
        val payload = open().use { RomReader.read(it, file.name) } ?: return null
        if (payload.header == null) return null
        return newGame(folderId = null, file = file, payload = payload)
    }

    // ---------------------------------------------------------------- identification -------

    /** What a scanned file turned out to be. */
    private sealed interface Identified {
        val crc32: Long

        class Cartridge(val payload: RomPayload, val header: NesHeader) : Identified {
            override val crc32 get() = header.crc32
        }
    }

    private fun Identified.create(folderId: Long?, file: DocEntry): GameEntity = when (this) {
        is Identified.Cartridge -> newGame(folderId, file, payload)
    }

    private fun Identified.refresh(game: GameEntity, file: DocEntry): GameEntity = when (this) {
        is Identified.Cartridge -> game.withFileInfo(file, payload)
    }

    /** Counts a file another Den app plays (by extension only: nothing is opened). */
    private fun countSibling(name: String, into: MutableMap<String, Int>) {
        DenFamily.siblingFor(name, ThisDen.PACKAGE)?.let { into.merge(it.packageName, 1, Int::plus) }
    }

    /** A folder walk: the candidate files, plus where each sits (to resolve .cue tracks). */
    private class WalkResult(
        val files: List<DocEntry>,
        val complete: Boolean,
        /** file uri -> folder uri */
        val parentOf: Map<String, String>,
        /** folder uri -> every file in it (any type) */
        val childrenOf: Map<String, List<DocEntry>>,
        /** folder uri -> its path from the picked folder ("NES/RPGs") */
        val pathOf: Map<String, String>,
        /** folder uri -> its "covers" subfolder, if it has one */
        val coversDirOf: Map<String, String> = emptyMap(),
        val rootUri: String = "",
    )

    /**
     * A cover image the player keeps with their games: same name as the game file, with a
     * .png / .jpg / .webp extension, next to it, in a "covers" folder beside it, or in a
     * "covers" folder at the top of the picked folder.
     */
    private fun localCoverFor(file: DocEntry, walked: WalkResult): String? {
        val stem = file.name.substringBeforeLast('.').lowercase()
        val dir = walked.parentOf[file.uri] ?: return null
        val places = listOfNotNull(dir, walked.coversDirOf[dir], walked.coversDirOf[walked.rootUri]).distinct()
        for (place in places) {
            walked.childrenOf[place]?.firstOrNull { c ->
                c.name.substringAfterLast('.', "").lowercase() in IMAGE_EXTENSIONS && c.name.substringBeforeLast('.').lowercase() == stem
            }?.let { return it.uri }
        }
        return null
    }

    private fun walk(tree: DocumentTree, otherConsoles: MutableMap<String, Int>): WalkResult {
        val files = mutableListOf<DocEntry>()
        val parentOf = HashMap<String, String>()
        val childrenOf = HashMap<String, List<DocEntry>>()
        val pathOf = HashMap<String, String>()
        val coversDirOf = HashMap<String, String>()
        var complete = true
        // (folder uri, depth, path)
        val stack = ArrayDeque<Triple<String, Int, String>>()
        fun take(dir: String, depth: Int, path: String, children: List<DocEntry>) {
            pathOf[dir] = path
            childrenOf[dir] = children.filter { !it.isDirectory }
            for (child in children) {
                if (child.name.startsWith(".")) continue
                if (child.isDirectory) {
                    if (child.name.equals("covers", ignoreCase = true)) coversDirOf[dir] = child.uri
                    if (depth < MAX_DEPTH) stack.addLast(Triple(child.uri, depth + 1, if (path.isEmpty()) child.name else "$path/${child.name}"))
                } else if (RomFormats.isSupported(child.name)) {
                    files += child
                    parentOf[child.uri] = dir
                } else {
                    countSibling(child.name, otherConsoles)
                }
            }
        }
        take(tree.rootUri, 0, "", tree.listChildren(tree.rootUri)) // root failure propagates: abort the scan
        while (stack.isNotEmpty() && files.size < MAX_FILES) {
            val (dir, depth, path) = stack.removeLast()
            val children = try {
                tree.listChildren(dir)
            } catch (e: IOException) {
                complete = false
                continue
            }
            take(dir, depth, path, children)
        }
        if (files.size >= MAX_FILES) complete = false
        return WalkResult(files.take(MAX_FILES), complete, parentOf, childrenOf, pathOf, coversDirOf, tree.rootUri)
    }

    private fun newGame(folderId: Long?, file: DocEntry, payload: RomPayload): GameEntity {
        val header = payload.header!!
        return GameEntity(
            folderId = folderId,
            documentUri = file.uri,
            fileName = file.name,
            displayTitle = displayTitleOf(file.name),
            headerTitle = header.title.ifBlank { null },
            region = NesHeader.regionFromFileName(file.name).name,
            mapMode = header.kind.name,
            chip = header.feature.name,
            romSizeBytes = payload.bytes.size,
            sramSizeBytes = header.batteryBytes,
            crc32 = header.crc32,
            saveName = SaveNames.choose(file.name, header.crc32) { store.crcOwningSaveName(it) },
            fileSize = file.size,
            fileLastModified = file.lastModified,
            addedAt = clock(),
        )
    }

    /** Refreshes file-derived fields, keeping id, favorite, play time and the save name. */
    private fun GameEntity.withFileInfo(file: DocEntry, payload: RomPayload): GameEntity {
        val header = payload.header!!
        return copy(
            fileName = file.name,
            displayTitle = displayTitleOf(file.name),
            headerTitle = header.title.ifBlank { null },
            region = NesHeader.regionFromFileName(file.name).name,
            mapMode = header.kind.name,
            chip = header.feature.name,
            romSizeBytes = payload.bytes.size,
            sramSizeBytes = header.batteryBytes,
            crc32 = header.crc32,
            fileSize = file.size,
            fileLastModified = file.lastModified,
        )
    }
}
