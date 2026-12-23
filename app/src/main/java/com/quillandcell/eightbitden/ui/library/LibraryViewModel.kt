package com.quillandcell.eightbitden.ui.library

import com.quillandcell.eightbitden.data.library.SearchMatch

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quillandcell.eightbitden.DenApplication
import com.quillandcell.eightbitden.data.db.FolderWithCount
import com.quillandcell.eightbitden.data.db.GameEntity
import com.quillandcell.eightbitden.data.db.RomFolderEntity
import com.quillandcell.eightbitden.data.library.ScanStatus
import com.quillandcell.eightbitden.settings.ProFeature
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import com.quillandcell.eightbitden.BuildConfig
import com.quillandcell.eightbitden.family.DenApp
import com.quillandcell.eightbitden.family.DenFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class LibraryFilter { ALL, FAVORITES }

enum class LibraryView { GRID, LIST }

enum class LibrarySort(val label: String) {
    A_Z("A–Z"), RECENTLY_PLAYED("Recently played"), MOST_PLAYED("Most played"), RECENTLY_ADDED("Recently added");

    fun sort(games: List<GameEntity>): List<GameEntity> {
        val byTitle = compareBy<GameEntity, String>(String.CASE_INSENSITIVE_ORDER) { it.displayTitle }
        return when (this) {
            A_Z -> games.sortedWith(byTitle)
            RECENTLY_PLAYED -> games.sortedWith(compareByDescending<GameEntity> { it.lastPlayedAt ?: Long.MIN_VALUE }.then(byTitle))
            MOST_PLAYED -> games.sortedWith(compareByDescending<GameEntity> { it.playTimeSeconds }.then(byTitle))
            RECENTLY_ADDED -> games.sortedWith(compareByDescending<GameEntity> { it.addedAt }.then(byTitle))
        }
    }
}

data class LibraryUiState(
    val loading: Boolean = true,
    val games: List<GameEntity> = emptyList(),
    /** Every game, ignoring the library's search and Favorites filter (home screen pickers). */
    val allGames: List<GameEntity> = emptyList(),
    val recent: List<GameEntity> = emptyList(),
    val totalGames: Int = 0,
    val folders: List<FolderWithCount> = emptyList(),
    val query: String = "",
    val filter: LibraryFilter = LibraryFilter.ALL,
    val scan: ScanStatus = ScanStatus(),
    val view: LibraryView = LibraryView.GRID,
    val sort: LibrarySort = LibrarySort.A_Z,
) {
    val hasFolders get() = folders.isNotEmpty()
    val showRecent get() = recent.isNotEmpty() && query.isBlank() && filter == LibraryFilter.ALL && sort == LibrarySort.A_Z
}

/** Unidirectional data flow for the library: one immutable [state], intent functions below. */
class LibraryViewModel(private val app: DenApplication) : ViewModel() {
    private val library = app.library

    // ---- Den family: "we found games for a sister app" notes on the home screen ----
    private val _familyFinds = MutableStateFlow(visibleFinds())
    /** Sister apps with games waiting in the player's folders, most games first. */
    val familyFinds: StateFlow<List<Pair<DenApp, Int>>> = _familyFinds.asStateFlow()

    init {
        viewModelScope.launch {
            library.scanStatus.collect { status ->
                val found = status.otherConsoles ?: return@collect // only complete scans count
                app.globalSettings.familyFound = DenFamily.encodeCounts(found)
                _familyFinds.value = visibleFinds()
            }
        }
    }

    fun dismissFamilyFind(app: DenApp) {
        this.app.globalSettings.familyDismissed = this.app.globalSettings.familyDismissed + app.packageName
        _familyFinds.value = visibleFinds()
    }

    private fun visibleFinds(): List<Pair<DenApp, Int>> {
        val settings = app.globalSettings
        return DenFamily.decodeCounts(settings.familyFound)
            .filterKeys { it !in settings.familyDismissed }
            .mapNotNull { (pkg, count) ->
                DenFamily.byPackage(pkg)?.takeIf { it.listed || BuildConfig.DEBUG }?.let { it to count }
            }
            .sortedByDescending { it.second }
    }
    private val query = MutableStateFlow("")
    private val filter = MutableStateFlow(LibraryFilter.ALL)

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val view = MutableStateFlow(runCatching { LibraryView.valueOf(app.globalSettings.libraryView) }.getOrDefault(LibraryView.GRID))
    private val sort = MutableStateFlow(runCatching { LibrarySort.valueOf(app.globalSettings.librarySort) }.getOrDefault(LibrarySort.A_Z))

    private data class Shaping(val query: String, val filter: LibraryFilter, val view: LibraryView, val sort: LibrarySort)
    private val shaping = combine(query, filter, view, sort) { q, f, v, s -> Shaping(q, f, v, s) }

    val state: StateFlow<LibraryUiState> = combine(
        library.games, library.recent, library.folders, library.scanStatus, shaping,
    ) { games, recent, folders, scan, sh ->
        val needle = sh.query.trim()
        val shown = games
            .filter { sh.filter == LibraryFilter.ALL || it.isFavorite }
            .filter { needle.isEmpty() || SearchMatch.matches(needle, it.displayTitle, it.fileName, it.headerTitle) }
        LibraryUiState(
            loading = false, games = sh.sort.sort(shown), allGames = games, recent = recent, totalGames = games.size,
            folders = folders, query = sh.query, filter = sh.filter, scan = scan, view = sh.view, sort = sh.sort,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    fun setQuery(text: String) { query.value = text }
    fun setFilter(f: LibraryFilter) { filter.value = f }

    /** Grid / list toggle: remembered. */
    fun setView(v: LibraryView) { view.value = v; app.globalSettings.libraryView = v.name }

    fun setSort(s: LibrarySort) { sort.value = s; app.globalSettings.librarySort = s.name }

    // ---- cover art ----

    val coverStatus = app.covers.status
    private val _coverDownload = MutableStateFlow(app.globalSettings.coverDownload)
    val coverDownload: StateFlow<Boolean> = _coverDownload.asStateFlow()
    private val _coverPromptOpen = MutableStateFlow(!app.globalSettings.coverPromptAnswered)
    /** The one-time "Download cover art for your games?" question is waiting for an answer. */
    val coverPromptOpen: StateFlow<Boolean> = _coverPromptOpen.asStateFlow()

    fun answerCoverPrompt(yes: Boolean) {
        app.globalSettings.coverDownload = yes
        app.globalSettings.coverPromptAnswered = true
        _coverDownload.value = yes
        _coverPromptOpen.value = false
        if (yes) app.covers.autoStart()
    }

    fun setCoverDownload(on: Boolean) {
        app.globalSettings.coverDownload = on
        app.globalSettings.coverPromptAnswered = true
        _coverDownload.value = on
        _coverPromptOpen.value = false
        if (on) app.covers.autoStart() else app.covers.stop()
    }

    fun refreshCovers() {
        if (!app.globalSettings.coverDownload) { _message.value = "Turn on \"Download cover art\" first"; return }
        app.covers.refresh()
    }

    fun clearCoverCache() = viewModelScope.launch {
        val n = app.covers.clearCache()
        _message.value = "Cover cache cleared ($n downloaded cover${if (n == 1) "" else "s"} removed)"
    }

    fun setCustomCover(game: GameEntity, image: Uri) = viewModelScope.launch {
        runCatching { app.covers.setCustom(game, image) }
            .onSuccess { _message.value = "New cover for ${game.displayTitle}" }
            .onFailure { _message.value = "Couldn't use that picture: ${it.message}" }
    }

    fun resetCover(game: GameEntity) = viewModelScope.launch {
        app.covers.resetCustom(game)
        _message.value = "Cover reset for ${game.displayTitle}"
    }

    init {
        viewModelScope.launch {
            app.covers.status.collect { s -> s.lastSummary?.let { _message.value = it; app.covers.clearSummary() } }
        }
    }

    fun addFolder(treeUri: Uri) = viewModelScope.launch {
        runCatching { library.addFolder(treeUri) }
            .onFailure { _message.value = "Couldn't add that folder: ${it.message}" }
    }

    fun removeFolder(folder: RomFolderEntity) = viewModelScope.launch { library.removeFolder(folder) }

    fun rescan() = library.rescanAll()

    fun toggleFavorite(game: GameEntity) = viewModelScope.launch { library.setFavorite(game.id, !game.isFavorite) }

    // ---- battery saves & covers (details sheet / menu) ----

    fun hasBatterySave(game: GameEntity) = app.saveFiles.hasSrm(app.saveNameFor(game))

    suspend fun hasAutoSave(game: GameEntity) = app.saveStates.hasAutoSave(app.saveNameFor(game))

    /** The auto-save's thumbnail: the picture of where the player left off (home screen). */
    suspend fun resumePicture(game: GameEntity): java.io.File? =
        withContext(Dispatchers.IO) { app.saveStates.autoThumbnail(app.saveNameFor(game)) }

    // ---- patches (fan translations / ROM hacks) ----

    fun patchName(game: GameEntity): String? = app.patches.active(game.id)?.name

    fun setPatch(game: GameEntity, source: Uri) = viewModelScope.launch {
        runCatching { app.patches.set(game.id, source) }
            .onSuccess { _message.value = "Patch added: ${game.displayTitle} now plays with ${it.name} (with its own saves)" }
            .onFailure { _message.value = "Couldn't add the patch: ${it.message}" }
        patchVersion.value++
    }

    fun removePatch(game: GameEntity) {
        app.patches.remove(game.id)
        _message.value = "Patch removed: ${game.displayTitle} plays the original again"
        patchVersion.value++
    }

    /** Bumped when a patch changes, so the details sheet re-reads it. */
    val patchVersion = MutableStateFlow(0)

    val canExportSaves: Boolean get() = app.entitlements.has(ProFeature.SAVE_EXPORT)

    fun exportSrm(game: GameEntity, target: Uri) = viewModelScope.launch {
        val name = app.saveNameFor(game)
        runCatching { app.saveFiles.exportSrm(name, target) }
            .onSuccess { _message.value = "Exported $name.sav" }
            .onFailure { _message.value = "Export failed: ${it.message}" }
    }

    fun importSrm(game: GameEntity, source: Uri) = viewModelScope.launch {
        val name = app.saveNameFor(game)
        if (app.session.isRunning(name)) {
            _message.value = "Quit ${game.displayTitle} first, then import its save"
            return@launch
        }
        runCatching { app.saveFiles.importSrm(name, source) }
            .onSuccess { _message.value = "Battery save imported (the old one was kept as .srm.bak)" }
            .onFailure { _message.value = "Import failed: ${it.message}" }
    }

    fun backupAllSaves(target: Uri) = viewModelScope.launch {
        runCatching { app.saveFiles.backupAll(target) }
            .onSuccess { n -> _message.value = "Backed up $n battery save${if (n == 1) "" else "s"}" }
            .onFailure { _message.value = "Backup failed: ${it.message}" }
    }

    // ---- save-sync folder ----

    private val _syncFolder = MutableStateFlow<String?>(null)
    /** Name of the sync folder, or null when saves aren't synced. */
    val syncFolder: StateFlow<String?> = _syncFolder.asStateFlow()

    init {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { _syncFolder.value = app.saveSync.folderName() }
    }

    fun setSyncFolder(tree: Uri) = viewModelScope.launch {
        runCatching { app.saveSync.setFolder(tree) }
            .onSuccess { r ->
                _syncFolder.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.saveSync.folderName() }
                _message.value = "Syncing saves with ${_syncFolder.value ?: "that folder"}: ${summary(r)}"
            }
            .onFailure { _message.value = "Couldn't use that folder: ${it.message}" }
    }

    fun syncNow() = viewModelScope.launch {
        runCatching { app.saveSync.syncAll() }
            .onSuccess { _message.value = "Saves synced: ${summary(it)}" }
            .onFailure { _message.value = "Sync failed: ${it.message}" }
    }

    fun stopSync() {
        app.saveSync.clearFolder()
        _syncFolder.value = null
        _message.value = "Saves are no longer synced (nothing was deleted)"
    }

    private fun summary(r: com.quillandcell.eightbitden.saves.SaveSync.Result) = when {
        r.pulled == 0 && r.pushed == 0 -> "everything was already up to date"
        else -> "${r.pushed} copied to the folder, ${r.pulled} newer one${if (r.pulled == 1) "" else "s"} taken from it"
    }

    fun clearCover(game: GameEntity) = resetCover(game)

    fun consumeScanSummary() = library.clearScanSummary()
    fun dismissMessage() { _message.value = null }
}
