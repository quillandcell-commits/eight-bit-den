package com.quillandcell.eightbitden.ui.library

import com.quillandcell.eightbitden.Brand
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.quillandcell.eightbitden.R
import com.quillandcell.eightbitden.ui.launchSafely
import com.quillandcell.eightbitden.data.db.GameEntity
import java.text.DateFormat
import java.util.Date

/** Everything the library screen can ask for. Keeps the composables free of ViewModels. */
class LibraryActions(
    /** Back to the home screen. */
    val onBack: () -> Unit,
    val onAddFolder: () -> Unit,
    val onOpenSingleFile: () -> Unit,
    val onManageFolders: () -> Unit,
    val onRescan: () -> Unit,
    val onPlay: (GameEntity) -> Unit,
    val onToggleFavorite: (GameEntity) -> Unit,
    val onQuery: (String) -> Unit,
    val onFilter: (LibraryFilter) -> Unit,
    val onBootTestPattern: () -> Unit,
    val onLicenses: () -> Unit,
    /** Shows the first-run "how it works" cards again. */
    val onHowItWorks: () -> Unit,
    // Saves (Phase 5)
    val onContinue: (GameEntity) -> Unit,
    val onStartFresh: (GameEntity) -> Unit,
    val hasAutoSave: suspend (GameEntity) -> Boolean,
    val hasBatterySave: (GameEntity) -> Boolean,
    val canExportSaves: Boolean,
    val onExportSrm: (GameEntity, Uri) -> Unit,
    val onImportSrm: (GameEntity, Uri) -> Unit,
    val onBackupAllSaves: (Uri) -> Unit,
    val onClearCover: (GameEntity) -> Unit,
    // Library views & cover art
    val onView: (LibraryView) -> Unit,
    val onSort: (LibrarySort) -> Unit,
    val onSetCover: (GameEntity, Uri) -> Unit,
    val onResetCover: (GameEntity) -> Unit,
    val onRefreshCovers: () -> Unit,
    val onCoverSettings: () -> Unit,
    // Pro (Phase 6)
    val isPro: Boolean,
    val sellsPro: Boolean,
    val onGoPro: () -> Unit,
    /** Non-null in debug builds only: cycles real → pretend Free → pretend Pro. */
    val onDebugTogglePro: (() -> Unit)?,
    // Patches (fan translations / ROM hacks)
    val patchName: (GameEntity) -> String?,
    val patchVersion: Int,
    val onSetPatch: (GameEntity, Uri) -> Unit,
    val onRemovePatch: (GameEntity) -> Unit,
    // Save-sync folder
    val syncFolderName: String?,
    val onPickSyncFolder: (Uri) -> Unit,
    val onSyncNow: () -> Unit,
    val onStopSync: () -> Unit,
    /** A game's settings: its own values first, then all games (for Game settings…). */
    val gamePrefs: (GameEntity) -> com.quillandcell.eightbitden.settings.GlobalSettings,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    state: LibraryUiState,
    actions: LibraryActions,
    snackbar: SnackbarHostState,
) {
    val context = LocalContext.current
    var menuOpen by remember { mutableStateOf(false) }
    var sortOpen by remember { mutableStateOf(false) }
    var detailsId by rememberSaveable { mutableStateOf<Long?>(null) }
    var gameSettingsId by rememberSaveable { mutableStateOf<Long?>(null) }
    val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        uri?.let(actions.onBackupAllSaves)
    }
    val syncPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(actions.onPickSyncFolder)
    }
    var syncDialog by remember { mutableStateOf(false) }
    if (syncDialog) {
        SyncDialog(
            folder = actions.syncFolderName,
            onPick = { syncDialog = false; syncPicker.launchSafely(null, context, "the folder picker") },
            onSyncNow = { syncDialog = false; actions.onSyncNow() },
            onStop = { syncDialog = false; actions.onStopSync() },
            onDismiss = { syncDialog = false },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("My library") },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Home") }
                },
                actions = {
                    if (state.view == LibraryView.GRID) {
                        IconButton(onClick = { actions.onView(LibraryView.LIST) }) { Icon(ListViewIcon, contentDescription = "Show as a list") }
                    } else {
                        IconButton(onClick = { actions.onView(LibraryView.GRID) }) { Icon(GridViewIcon, contentDescription = "Show as cover tiles") }
                    }
                    Box {
                        IconButton(onClick = { sortOpen = true }) { Icon(SortIcon, contentDescription = "Sort: ${state.sort.label}") }
                        DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                            LibrarySort.entries.forEach { s ->
                                DropdownMenuItem(
                                    text = { Text(if (s == state.sort) "✓  ${s.label}" else "     ${s.label}") },
                                    onClick = { sortOpen = false; actions.onSort(s) },
                                )
                            }
                        }
                    }
                    IconButton(onClick = actions.onAddFolder) { Icon(Icons.Filled.Add, contentDescription = "Add a game folder") }
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text("Game folders") }, onClick = { menuOpen = false; actions.onManageFolders() })
                        DropdownMenuItem(text = { Text("Open a single game file") }, onClick = { menuOpen = false; actions.onOpenSingleFile() })
                        DropdownMenuItem(text = { Text("Rescan folders") }, onClick = { menuOpen = false; actions.onRescan() })
                        DropdownMenuItem(text = { Text("Refresh covers") }, onClick = { menuOpen = false; actions.onRefreshCovers() })
                        DropdownMenuItem(text = { Text("Cover art settings") }, onClick = { menuOpen = false; actions.onCoverSettings() })
                        if (actions.canExportSaves) {
                            DropdownMenuItem(
                                text = { Text("Back up all battery saves") },
                                onClick = { menuOpen = false; backupPicker.launchSafely("${Brand.NAME} saves ${java.time.LocalDate.now()}.zip", context) },
                            )
                        } else if (actions.sellsPro) {
                            DropdownMenuItem(
                                text = { Text("Back up all battery saves (Pro)") },
                                onClick = { menuOpen = false; actions.onGoPro() },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(if (actions.syncFolderName != null) "Save sync folder: ${actions.syncFolderName}" else "Sync saves with a folder…") },
                            onClick = { menuOpen = false; syncDialog = true },
                        )
                        if (actions.sellsPro) {
                            DropdownMenuItem(
                                text = { Text(if (actions.isPro) "${Brand.PRO} ✓" else "Go Pro") },
                                onClick = { menuOpen = false; actions.onGoPro() },
                            )
                        }
                        actions.onDebugTogglePro?.let { toggle ->
                            DropdownMenuItem(
                                text = { Text("Debug: switch Free / Pro (now ${if (actions.isPro) "Pro" else "Free"})") },
                                onClick = { menuOpen = false; toggle() },
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text("Boot the test pattern") }, onClick = { menuOpen = false; actions.onBootTestPattern() })
                        DropdownMenuItem(text = { Text("How it works") }, onClick = { menuOpen = false; actions.onHowItWorks() })
                        DropdownMenuItem(text = { Text("Open source licenses") }, onClick = { menuOpen = false; actions.onLicenses() })
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.scan.running,
            onRefresh = actions.onRescan,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            LazyVerticalGrid(
                // Tiles: 2 columns on phones, more on tablets/foldables. List: 1 column on phones.
                columns = if (state.view == LibraryView.LIST) GridCells.Adaptive(minSize = 340.dp) else GridCells.Adaptive(minSize = 140.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }

                if (state.scan.running) {
                    item(span = full, key = "scan") {
                        Column {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            Text(
                                "Looking for games in ${state.scan.folderName ?: "your folders"}… ${state.scan.filesChecked.takeIf { it > 0 }?.let { "($it files)" } ?: ""}",
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
                if (state.scan.unreachableFolders.isNotEmpty()) {
                    item(span = full, key = "unreachable") { UnreachableBanner(state.scan.unreachableFolders, actions.onManageFolders) }
                }

                when {
                    state.loading -> Unit
                    !state.hasFolders && state.totalGames == 0 -> item(span = full, key = "empty") { EmptyLibrary(actions) }
                    state.totalGames == 0 && !state.scan.running -> item(span = full, key = "none") {
                        Text(
                            "No 8-bit games (.nes, .fds, .unf, .nsf, .zip or .7z) found in your folders yet. Pull down to rescan.",
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                        )
                    }
                    else -> {
                        item(span = full, key = "search") {
                            SearchAndFilters(state, actions)
                        }
                        if (state.showRecent) {
                            item(span = full, key = "recent") {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Continue playing", style = MaterialTheme.typography.titleMedium)
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        items(state.recent, key = { it.id }) { game ->
                                            RecentGameCard(game, onPlay = { actions.onPlay(game) }, onDetails = { detailsId = game.id })
                                        }
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text("All games", style = MaterialTheme.typography.titleMedium)
                                }
                            }
                        }
                        if (state.games.isEmpty()) {
                            item(span = full, key = "nomatch") {
                                Text("No games match.", modifier = Modifier.padding(24.dp), textAlign = TextAlign.Center)
                            }
                        }
                        items(state.games, key = { it.id }) { game ->
                            if (state.view == LibraryView.LIST) {
                                GameListRow(game, onPlay = { actions.onPlay(game) }, onDetails = { detailsId = game.id })
                            } else {
                                GameCard(game, onPlay = { actions.onPlay(game) }, onDetails = { detailsId = game.id })
                            }
                        }
                    }
                }
            }
        }
    }

    val settingsGame = gameSettingsId?.let { id -> state.games.firstOrNull { it.id == id } ?: state.recent.firstOrNull { it.id == id } }
    if (settingsGame != null) {
        com.quillandcell.eightbitden.ui.emulator.GameSettingsSheet(
            title = settingsGame.displayTitle,
            prefs = actions.gamePrefs(settingsGame),
            canUseShaderPack = actions.isPro || !actions.sellsPro,
            onChanged = {},
            onClose = { detailsId = settingsGame.id; gameSettingsId = null }, // back to the game's sheet
            onUpgrade = { gameSettingsId = null; actions.onGoPro() },
        )
    }
    val details = detailsId?.let { id -> state.games.firstOrNull { it.id == id } ?: state.recent.firstOrNull { it.id == id } }
    if (details != null) {
        GameDetailsSheet(
            game = details,
            actions = actions,
            onGameSettings = { gameSettingsId = details.id; detailsId = null },
            onDismiss = { detailsId = null },
            onPlay = { detailsId = null; actions.onPlay(details) },
            onContinue = { detailsId = null; actions.onContinue(details) },
            onStartFresh = { detailsId = null; actions.onStartFresh(details) },
            onToggleFavorite = { actions.onToggleFavorite(details) },
        )
    } else if (detailsId != null) {
        LaunchedEffect(detailsId) { detailsId = null } // game disappeared (rescan)
    }
}

@Composable
private fun SearchAndFilters(state: LibraryUiState, actions: LibraryActions) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = state.query,
            onValueChange = actions.onQuery,
            singleLine = true,
            placeholder = { Text("Search ${state.totalGames} games") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (state.query.isNotEmpty()) {
                    IconButton(onClick = { actions.onQuery("") }) { Icon(Icons.Filled.Clear, contentDescription = "Clear search") }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = state.filter == LibraryFilter.ALL, onClick = { actions.onFilter(LibraryFilter.ALL) }, label = { Text("All") })
            FilterChip(selected = state.filter == LibraryFilter.FAVORITES, onClick = { actions.onFilter(LibraryFilter.FAVORITES) }, label = { Text("Favorites") })
        }
    }
}

@Composable
private fun EmptyLibrary(actions: LibraryActions) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.size(140.dp))
        Text("Welcome to your Den", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Point the app at the folder where you keep your own 8-bit game files (.nes, .fds, .unf, .nsf, .zip or .7z). " +
                "No games are included, and nothing is uploaded anywhere.",
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 420.dp),
        )
        Button(onClick = actions.onAddFolder) { Text("Choose my games folder") }
        OutlinedButton(onClick = actions.onOpenSingleFile) { Text("Open a single game file") }
        TextButton(onClick = actions.onBootTestPattern) { Text("Try the built-in test pattern") }
    }
}

@Composable
private fun UnreachableBanner(folders: List<String>, onManage: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
            Text(
                "Couldn't fully read: ${folders.joinToString()}. Is the SD card in? Your games and saves were kept.",
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
            )
            TextButton(onClick = onManage) { Text("Folders") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GameDetailsSheet(
    game: GameEntity,
    actions: LibraryActions,
    onGameSettings: () -> Unit,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onContinue: () -> Unit,
    onStartFresh: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    val context = LocalContext.current
    val hasAutoSave by produceState(false, game.id) { value = actions.hasAutoSave(game) }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        uri?.let { actions.onExportSrm(game, it) }
    }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { actions.onImportSrm(game, it) }
    }
    val patchPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { actions.onSetPatch(game, it) }
    }
    val patch = remember(game.id, actions.patchVersion) { actions.patchName(game) }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { actions.onSetCover(game, it) }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                GameCover(game, Modifier.height(120.dp), showTitle = false)
                Column(Modifier.weight(1f)) {
                    Text(game.displayTitle, style = MaterialTheme.typography.titleLarge)
                    game.headerTitle?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (hasAutoSave) {
                    Button(onClick = onContinue) { Text("Continue") }
                    OutlinedButton(onClick = onStartFresh) { Text("Start fresh") }
                } else {
                    Button(onClick = onPlay) { Text("Play") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onToggleFavorite) { Text(if (game.isFavorite) "Remove favorite" else "Add to favorites") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { coverPicker.launchSafely(arrayOf("image/*"), context) }) { Text("Set cover…") }
                if (game.coverPath != null) {
                    TextButton(onClick = { actions.onResetCover(game) }) { Text("Reset cover") }
                }
            }
            val ownSettings = remember(game.id) { actions.gamePrefs(game).ownCount() }
            Column {
                OutlinedButton(onClick = onGameSettings) { Text("Game settings…") }
                if (ownSettings > 0) {
                    Text(
                        "$ownSettings setting${if (ownSettings == 1) "" else "s"} just for this game",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                    )
                }
            }
            val diskGame = game.chip == "DISK"
            if ((game.sramSizeBytes > 0 || diskGame) && actions.canExportSaves) {
                Text(
                    if (diskGame) "Disk save — your progress on this disk, kept apart from the game file (works with RetroArch)"
                    else "Battery save (.sav) — works with FCEUX, Mesen, NES.emu, RetroArch and flash carts",
                    style = MaterialTheme.typography.labelLarge,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = { exportPicker.launchSafely("${game.saveName}.sav", context) }, enabled = actions.hasBatterySave(game)) { Text("Export") }
                    OutlinedButton(onClick = { importPicker.launchSafely(arrayOf("*/*"), context) }) { Text("Import") }
                }
            } else if ((game.sramSizeBytes > 0 || diskGame) && actions.sellsPro) {
                TextButton(onClick = actions.onGoPro) { Text("Export or import this battery save (.sav) — Pro") }
            }
            Text("Patch (fan translation or ROM hack)", style = MaterialTheme.typography.labelLarge)
            if (patch != null) {
                Text(
                    "Plays with $patch. Patched games keep their own battery saves and save states.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = { patchPicker.launchSafely(arrayOf("*/*"), context) }) { Text("Change patch") }
                    TextButton(onClick = { actions.onRemovePatch(game) }) { Text("Remove patch") }
                }
            } else {
                OutlinedButton(onClick = { patchPicker.launchSafely(arrayOf("*/*"), context) }) { Text("Add a .ips / .bps / .ups patch") }
            }
            HorizontalDivider()
            DetailRow("File", game.fileName)
            DetailRow("Region", game.regionLabel() ?: "Unknown")
            DetailRow("Enhancement chip", game.chipLabel() ?: "None")
            DetailRow("ROM size", "${game.romSizeBytes / 1024} KB")
            if (diskGame) {
                DetailRow("Disk saves", "${game.saveName}.srm (your .fds file is never changed)")
            } else {
                DetailRow("Battery save", if (game.sramSizeBytes > 0) "${game.saveName}.srm (${game.sramSizeBytes / 1024} KB)" else "None (game uses passwords or no saves)")
            }
            DetailRow("Played", formatPlayTime(game.playTimeSeconds))
            game.lastPlayedAt?.let { DetailRow("Last played", DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it))) }
            DetailRow("CRC32", "%08X".format(game.crc32 and 0xFFFFFFFFL))
        }
    }
}

@Composable
internal fun SyncDialog(folder: String?, onPick: () -> Unit, onSyncNow: () -> Unit, onStop: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save sync folder") },
        text = {
            Text(
                if (folder == null) {
                    "Pick a folder that another app keeps in sync with your PC, handheld or cloud drive (for example " +
                        "Syncthing or FolderSync). Battery saves are copied there when you leave a game, and a newer copy " +
                        "found there is used when you start one. ${Brand.NAME} itself never uploads anything."
                } else {
                    "Battery saves are copied to \"$folder\" when you leave a game, and a newer copy found there is used " +
                        "when you start one. A save that gets replaced is kept as .srm.bak."
                },
            )
        },
        confirmButton = {
            if (folder == null) TextButton(onClick = onPick) { Text("Pick folder") } else TextButton(onClick = onSyncNow) { Text("Sync now") }
        },
        dismissButton = {
            Row {
                if (folder != null) {
                    TextButton(onClick = onStop) { Text("Stop syncing") }
                    TextButton(onClick = onPick) { Text("Change folder") }
                } else {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                }
            }
        },
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.4f))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.6f))
    }
}
