package com.quillandcell.eightbitden.ui

import androidx.core.net.toUri
import android.app.Activity
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quillandcell.eightbitden.DenApplication
import com.quillandcell.eightbitden.billing.StoreState
import com.quillandcell.eightbitden.cheats.CheatCodes
import com.quillandcell.eightbitden.cheats.CheatFiles
import com.quillandcell.eightbitden.data.db.CheatEntity
import com.quillandcell.eightbitden.data.db.GameEntity
import com.quillandcell.eightbitden.saves.SaveSlot
import com.quillandcell.eightbitden.emu.EmulatorState
import com.quillandcell.eightbitden.emu.PauseReason
import com.quillandcell.eightbitden.input.Controller
import com.quillandcell.eightbitden.input.ControllerMapping
import com.quillandcell.eightbitden.input.LayoutPair
import com.quillandcell.eightbitden.input.PadAction
import com.quillandcell.eightbitden.input.PortDevices
import com.quillandcell.eightbitden.input.TouchState
import com.quillandcell.eightbitden.settings.AppPreferences
import com.quillandcell.eightbitden.settings.DisplaySettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.quillandcell.eightbitden.rom.RomPatcher
import com.quillandcell.eightbitden.rom.RomReader
import com.quillandcell.eightbitden.rom.FdsBios
import com.quillandcell.eightbitden.emu.FdsAction
import com.quillandcell.eightbitden.emu.NesPalette
import com.quillandcell.eightbitden.emu.Palettes

/**
 * Emulator side of the UI (playing a game). Unidirectional data flow: the UI renders
 * [emulatorState] / [message] and calls the intent functions; it never touches native code.
 */
class DenViewModel(private val app: DenApplication) : ViewModel() {
    private val session = app.session

    val emulatorState: StateFlow<EmulatorState> = session.state
    val quickMenuRequests: SharedFlow<Unit> = session.quickMenuRequests
    val controllers: StateFlow<List<Controller>> = app.controllers.controllers
    val swapPlayers: StateFlow<Boolean> = app.controllers.swapPlayers
    fun setSwapPlayers(swap: Boolean) = app.controllers.setSwapPlayers(swap)
    val sessionMessages: SharedFlow<String> = session.messages

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    // ------------------------------------------------------------------ Pro ---------------

    val isPro: StateFlow<Boolean> = app.entitlements.isPro
    val store: StateFlow<StoreState> = app.proStore.state
    val sellsPro: Boolean get() = app.proStore.sellsPro

    fun buyPro(activity: Activity) = app.proStore.purchase(activity)
    fun restorePurchases() = app.proStore.refresh(userInitiated = true)
    fun clearStoreMessage() = app.proStore.clearMessage()

    private val _proSheetOpen = MutableStateFlow(false)
    /** The "8-Bit Den Pro" sheet. Any locked feature opens it; DenApp draws it on top of everything. */
    val proSheetOpen: StateFlow<Boolean> = _proSheetOpen.asStateFlow()
    fun openPro() { if (sellsPro) _proSheetOpen.value = true }
    fun closePro() { _proSheetOpen.value = false; clearStoreMessage() }

    /** Debug builds only (library ⋮ menu): flips Free/Pro without buying, and says what it did. */
    fun debugCyclePro() { _message.value = cycleDebugPro() }

    /** Debug builds: real → pretend Free → pretend Pro → real. */
    fun cycleDebugPro(): String {
        val next = when (app.entitlements.debugOverrideValue) {
            null -> false
            false -> true
            true -> null
        }
        app.entitlements.setDebugOverride(next)
        return when (next) { null -> "Real purchase state"; false -> "Pretending: Free"; true -> "Pretending: Pro" }
    }

    // ------------------------------------------------------------------ launching ---------

    /**
     * Plays a library game. Its battery save is files/saves/<saveName>.srm.
     * [resume]: true = continue from the auto-save, false = power on, null = follow the setting.
     */
    fun playGame(game: GameEntity, resume: Boolean? = null) {
        // Disk games need the player's own BIOS: ask for it first, in plain words.
        if (isDiskGame(game) && _fdsBios.value == null) {
            _biosPrompt.value = game to resume
            return
        }
        viewModelScope.launch {
            app.library.markPlayed(game.id)
            val patch = withContext(Dispatchers.IO) { app.patches.active(game.id) }
            val saveName = RomPatcher.patchedSaveName(game.saveName, patch?.name)
            session.launch(game.displayTitle, game.id, saveName, resume) {
                app.romImporter.prepareFromUri(game.documentUri.toUri(), game.fileName, saveName, game.displayTitle, patch)
            }
        }
    }

    /** A file picked on its own: added to the library (so it keeps its save), then played. */
    fun openSingleFile(uri: Uri) {
        viewModelScope.launch {
            runCatching { app.library.addSingleFile(uri) }
                .onSuccess { playGame(it) }
                .onFailure { _message.value = it.message ?: "Couldn't open that file" }
        }
    }

    fun bootTestPattern() {
        viewModelScope.launch {
            session.launch("Den Test Pattern", gameId = null, saveName = null) {
                app.romImporter.prepareFromAsset(TEST_PATTERN_ASSET, saveName = "den_test_pattern", title = "Den Test Pattern")
            }
        }
    }

    fun closeGame() = viewModelScope.launch { session.stop() }

    fun reset() = viewModelScope.launch { session.reset() }

    // ------------------------------------------------------------------ pausing -----------

    fun togglePause() = viewModelScope.launch { session.toggleUserPause() }

    /** App went to the background / came back. Backgrounding always pauses (and saves SRAM). */

    /** The Quick Menu / layout editor pauses the game while it's open. */
    fun setMenuOpen(open: Boolean) = viewModelScope.launch { session.setPauseReason(PauseReason.MENU, open) }

    // ------------------------------------------------------------------ save states -------

    suspend fun saveSlots(): List<SaveSlot> = session.listSaveSlots()
    fun saveState(slot: Int?) = viewModelScope.launch { session.saveState(slot) }
    fun loadState(slot: Int) = viewModelScope.launch { session.loadState(slot) }
    suspend fun deleteState(slot: Int) = session.deleteState(slot)
    fun startFresh() = viewModelScope.launch { session.startFresh() }
    fun dismissResumeNotice() = session.dismissResumeNotice()
    fun useCurrentFrameAsCover() = viewModelScope.launch { session.useCurrentFrameAsCover() }

    // ------------------------------------------------------------------ cheats ------------

    fun cheats(gameId: Long) = app.database.cheats().observeForGame(gameId)

    /** Adds or edits a cheat. Returns an error message if the code isn't valid. */
    suspend fun saveCheat(gameId: Long, existing: CheatEntity?, description: String, code: String): String? {
        val parsed = CheatCodes.parse(code)
        if (parsed is CheatCodes.Result.Invalid) return parsed.message
        val format = (parsed as CheatCodes.Result.Valid).format
        val cheat = existing?.copy(description = description.ifBlank { code.trim() }, code = code.trim(), format = format)
            ?: CheatEntity(gameId = gameId, description = description.ifBlank { code.trim() }, code = code.trim(), format = format)
        app.database.cheats().upsert(cheat)
        session.refreshCheats()
        return null
    }

    /** Adds every usable cheat from a RetroArch or FCEUX / NES.emu .cht file, or a plain list. */
    fun importCheats(gameId: Long, source: Uri) = viewModelScope.launch {
        val result = runCatching {
            withContext(Dispatchers.IO) {
                val bytes = app.contentResolver.openInputStream(source)?.use { com.quillandcell.eightbitden.saves.SaveFiles.readAtMost(it, 1024 * 1024) }
                    ?: error("Couldn't read that file")
                val parsed = CheatFiles.parse(bytes)
                for (e in parsed.entries) {
                    val format = (CheatCodes.parse(e.code) as CheatCodes.Result.Valid).format
                    app.database.cheats().upsert(
                        CheatEntity(gameId = gameId, description = e.description.take(80), code = e.code, format = format, enabled = e.enabled),
                    )
                }
                parsed
            }
        }
        result.onSuccess { r ->
            session.refreshCheats()
            session.notify(
                when {
                    r.entries.isEmpty() -> "No cheats this app can use were found in that file"
                    r.skipped > 0 -> "Imported ${r.entries.size} cheats (${r.skipped} skipped: codes for other systems or formats)"
                    else -> "Imported ${r.entries.size} cheat${if (r.entries.size == 1) "" else "s"}"
                },
            )
        }.onFailure { session.notify("Couldn't import: ${it.message}") }
    }

    fun setCheatEnabled(cheat: CheatEntity, enabled: Boolean) = viewModelScope.launch {
        app.database.cheats().upsert(cheat.copy(enabled = enabled))
        session.refreshCheats()
    }

    fun deleteCheat(cheat: CheatEntity) = viewModelScope.launch {
        app.database.cheats().delete(cheat)
        session.refreshCheats()
    }

    // ------------------------------------------------------------------ settings ----------

    fun updateDisplay(change: (DisplaySettings) -> DisplaySettings) = viewModelScope.launch { session.updateDisplay(change) }

    fun updateLayouts(layouts: LayoutPair) = viewModelScope.launch { session.updateLayouts(layouts) }

    /** New touch layout from the editor: just for this game, or for all games. */
    fun saveLayouts(layouts: LayoutPair, thisGameOnly: Boolean) = viewModelScope.launch { session.saveLayouts(layouts, thisGameOnly) }

    /** The running game's settings (own values first, then all games). */
    val gamePrefs: com.quillandcell.eightbitden.settings.GlobalSettings get() = session.gamePrefs

    /** The Game settings sheet changed something: apply it to the running game straight away. */
    fun reloadSettings() = viewModelScope.launch { session.reloadSettings() }

    fun updatePrefs(change: (AppPreferences) -> AppPreferences) = viewModelScope.launch { session.updatePrefs(change) }
    fun setPictureOrientation(landscape: Boolean) = session.setPictureOrientation(landscape)

    // First-run "how it works" cards.
    private val _welcomeOpen = MutableStateFlow(!app.globalSettings.welcomeSeen)
    val welcomeOpen: StateFlow<Boolean> = _welcomeOpen.asStateFlow()
    fun showWelcome() { _welcomeOpen.value = true }
    fun closeWelcome() {
        app.globalSettings.welcomeSeen = true
        _welcomeOpen.value = false
    }

    // ------------------------------------------------------------------ touch -------------

    private var touchRewind = false

    /** Every touch update from the on-screen controls. */
    // ---- console set-up (region, Zapper, four-player adapter) ----
    fun setPortDevices(devices: PortDevices) = viewModelScope.launch { session.setPortDevices(devices) }

    // ---- disk games, arcade games ----
    fun fdsAction(action: FdsAction) = viewModelScope.launch { session.fdsAction(action) }
    fun insertCoin() = session.insertCoin()

    // ---- palettes ----
    private val _customPaletteName = MutableStateFlow(app.globalSettings.customPaletteName)
    val customPaletteName: StateFlow<String?> = _customPaletteName.asStateFlow()

    /** Imports the player's own .pal file as the Custom palette (applied right away). */
    fun importPalette(uri: Uri) = viewModelScope.launch {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = app.contentResolver.openInputStream(uri)?.use { RomReader.readLimited(it, 4096, "That file is too large to be a palette") }
                    ?: throw java.io.IOException("Couldn't open that file")
                java.io.File(session.systemDir, Palettes.CUSTOM_FILE).writeBytes(Palettes.validate(bytes))
                val name = androidx.documentfile.provider.DocumentFile.fromSingleUri(app, uri)?.name
                    ?: uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')
                    ?: "custom.pal"
                app.globalSettings.customPaletteName = name
                name
            }
        }
        result.onSuccess { name ->
            _customPaletteName.value = name
            session.notify("Palette \"$name\" added")
            session.updateDisplay { it.copy(palette = NesPalette.CUSTOM) }
            session.reloadPalette()
        }.onFailure { session.notify(it.message ?: "Couldn't use that palette") }
    }

    // ---- Famicom Disk System BIOS (the player's own file) ----
    private val _fdsBios = MutableStateFlow(FdsBios.status(session.systemDir))

    /** A disk game waiting for its BIOS (shown as a friendly prompt), with its resume choice. */
    private val _biosPrompt = MutableStateFlow<Pair<GameEntity, Boolean?>?>(null)
    val biosPrompt: StateFlow<Pair<GameEntity, Boolean?>?> = _biosPrompt.asStateFlow()
    fun dismissBiosPrompt() { _biosPrompt.value = null }

    private fun isDiskGame(game: GameEntity) = game.chip == "DISK" || game.fileName.endsWith(".fds", ignoreCase = true)

    fun fdsInsertSide(side: Int) = viewModelScope.launch { session.fdsInsertSide(side) }
    /** null = not added yet. */
    val fdsBios: StateFlow<FdsBios.Check?> = _fdsBios.asStateFlow()

    fun importFdsBios(uri: Uri) = viewModelScope.launch {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = app.contentResolver.openInputStream(uri)?.use { RomReader.readLimited(it, 64 * 1024, "That file is too large to be the Disk System BIOS") }
                    ?: throw java.io.IOException("Couldn't open that file")
                FdsBios.install(session.systemDir, bytes)
            }
        }
        result.onSuccess { check ->
            _fdsBios.value = check
            _message.value = "Disk System BIOS added. ${check.message}"
            // Started from the "this game needs the BIOS" prompt: play the game now.
            _biosPrompt.value?.let { (game, resume) -> _biosPrompt.value = null; playGame(game, resume) }
        }.onFailure { _message.value = it.message ?: "Couldn't add that file" }
    }

    fun removeFdsBios() = viewModelScope.launch {
        withContext(Dispatchers.IO) { FdsBios.remove(session.systemDir) }
        _fdsBios.value = null
    }
    fun setPointer(x: Int, y: Int, down: Boolean, buttons: Int) = session.setPointer(x, y, down, buttons)
    fun addMouseMotion(dx: Int, dy: Int) = session.addMouseMotion(dx, dy)
    fun setMouseButtons(buttons: Int) = session.setMouseButtons(buttons)
    fun afterDelay(ms: Long, block: () -> Unit) = viewModelScope.launch { kotlinx.coroutines.delay(ms); block() }

    fun setTiltMask(mask: Int) = session.setTiltMask(mask)

    fun onTouch(state: TouchState) {
        session.setTouchMask(state.buttons)
        if (state.rewindHeld != touchRewind) {
            touchRewind = state.rewindHeld
            session.setRewinding(state.rewindHeld)
        }
    }

    fun toggleFastForward() = session.toggleFastForward()

    fun rewindSeconds(): Double = session.rewindSeconds()

    // ------------------------------------------------------------------ controllers -------

    fun mappingFor(controller: Controller): ControllerMapping = app.controllers.mappingFor(controller.descriptor)

    /** Waits for the player to press a button on any controller, then binds it to [action]. */
    fun captureBinding(action: PadAction, onDone: () -> Unit) {
        app.controllers.startCapture { controller, keyCode ->
            val updated = app.controllers.mappingFor(controller.descriptor).bind(action, keyCode)
            app.controllers.setMapping(controller.descriptor, updated)
            onDone()
        }
    }

    fun cancelCapture() = app.controllers.cancelCapture()

    /** Key events that arrive in a dialog window (remapping screen). */
    fun tryCapture(event: android.view.KeyEvent): Boolean = app.controllers.tryCapture(event)

    fun resetMapping(controller: Controller) = app.controllers.resetMapping(controller.descriptor)

    /** Clears both our own message and a failed launch. */
    fun dismissMessage() {
        _message.value = null
        session.clearFailure()
    }

    companion object {
        const val TEST_PATTERN_ASSET = "testrom/den_test_pattern.nes"
    }
}
