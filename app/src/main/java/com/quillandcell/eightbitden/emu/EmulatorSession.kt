package com.quillandcell.eightbitden.emu

import android.content.Context
import com.quillandcell.eightbitden.cheats.CheatCodes
import com.quillandcell.eightbitden.data.db.CheatDao
import com.quillandcell.eightbitden.input.LayoutPair
import com.quillandcell.eightbitden.input.PortDevices
import com.quillandcell.eightbitden.input.ZapperMode
import com.quillandcell.eightbitden.saves.SaveFiles
import com.quillandcell.eightbitden.saves.SaveSlot
import com.quillandcell.eightbitden.saves.SaveSync
import com.quillandcell.eightbitden.saves.SaveStateStore
import com.quillandcell.eightbitden.rom.ImportedRom
import com.quillandcell.eightbitden.rom.NesHeader
import com.quillandcell.eightbitden.rom.FdsBios
import com.quillandcell.eightbitden.input.ConsoleRegion
import com.quillandcell.eightbitden.input.Multitap
import com.quillandcell.eightbitden.settings.AppPreferences
import com.quillandcell.eightbitden.settings.DisplaySettings
import com.quillandcell.eightbitden.settings.Entitlements
import com.quillandcell.eightbitden.settings.GlobalSettings
import com.quillandcell.eightbitden.settings.GameSettings
import com.quillandcell.eightbitden.settings.ProFeature
import com.quillandcell.eightbitden.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** Why the game is paused. It runs only when there is no reason left. */
enum class PauseReason {
    USER,        // pause button
    BACKGROUND,  // app not visible
    AUDIO_FOCUS, // phone call / another app took the audio
    MENU,        // Quick Menu or layout editor open
}

/** What the emulator is doing. The UI only renders this; it never pokes native state itself. */
sealed interface EmulatorState {
    data object Idle : EmulatorState
    data class Loading(val title: String) : EmulatorState
    data class Running(
        val title: String,
        val header: NesHeader?,
        val gameId: Long?,
        /** Battery save / save-state name; null for the built-in test pattern (no saves). */
        val saveName: String?,
        val settings: GameSettings,
        val prefs: AppPreferences,
        val pauseReasons: Set<PauseReason> = emptySet(),
        /** 1 = normal, 2 or 4 = fast-forward. */
        val speed: Int = 1,
        /** True while rewind is held. */
        val rewinding: Boolean = false,
        val canRewind: Boolean = true,
        val canFastForward: Boolean = true,
        val canUseShaderPack: Boolean = true,
        val canUseUnlimitedStates: Boolean = true,
        val canUseCheats: Boolean = true,
        /** The game started from its auto-save (show "Start fresh"). */
        val resumedFromAutoSave: Boolean = false,
        /** Region, Zapper and four-player adapter for this game. */
        val ports: PortDevices = PortDevices.DEFAULT,
        /** The Zapper is plugged into port 2: touching the picture aims and fires. */
        val zapper: Boolean = false,
        /** The four-player adapter in use (NONE, FOUR_SCORE or FAMICOM_4P; never AUTO). */
        val multitap: Multitap = Multitap.NONE,
        /** The console runs at 50 Hz right now (PAL / Dendy). */
        val fiftyHz: Boolean = false,
        /** Famicom Disk System drive, for disk games (null for cartridges). */
        val fds: FdsDrive? = null,
    ) : EmulatorState {
        val paused get() = pauseReasons.isNotEmpty()
        val display get() = settings.display
    }
    data class Failed(val message: String) : EmulatorState
}

/**
 * App-wide owner of the one emulator instance (libretro allows one core per process).
 * Lives in [com.quillandcell.eightbitden.DenApplication], so it survives rotation and folding.
 *
 * All blocking native calls run on one background lane ([nativeLane]) in order, so the UI
 * thread never waits on the emulator.
 */
class EmulatorSession(
    context: Context,
    private val settingsRepo: SettingsRepository,
    private val entitlements: Entitlements,
    private val saveStates: SaveStateStore,
    private val saveFiles: SaveFiles,
    private val cheats: CheatDao,
    /** Optional save-sync folder (battery saves mirrored for another device). */
    private val saveSync: SaveSync? = null,
    /** Reports play time (seconds actually running, not paused) for the library. */
    private val onPlayTime: suspend (gameId: Long, seconds: Long) -> Unit = { _, _ -> },
) {
    private val appContext = context.applicationContext
    private val audioFocus = AudioFocusController(appContext) { reason, active -> onAudioFocus(reason, active) }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val nativeLane = Dispatchers.IO.limitedParallelism(1)

    /** For callbacks that arrive outside a coroutine (audio focus). */
    private val sessionScope = CoroutineScope(SupervisorJob() + nativeLane)

    private val _state = MutableStateFlow<EmulatorState>(EmulatorState.Idle)
    val state: StateFlow<EmulatorState> = _state.asStateFlow()

    /** Controller hotkey (or anything else) asking the UI to open the Quick Menu. */
    private val _quickMenuRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val quickMenuRequests: SharedFlow<Unit> = _quickMenuRequests.asSharedFlow()

    /** Short confirmations for a snackbar ("Saved to slot 2"). */
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private var coreReady = false
    @Volatile private var gameLoaded = false
    /** Custom/Monochrome palette changed while paused: finish the reload once frames run again. */
    private var pendingCustomPaletteReload = false

    private var currentGameId: Long? = null
    private var currentSaveName: String? = null
    private var runningSinceNanos = 0L   // 0 = not counting (paused / no game)
    private var playedNanos = 0L

    private val touchMask = AtomicInteger(0)
    /** Controller buttons per player: [0] = player 1 ... [4] = player 5 (multitap). */
    private val gamepadMasks = java.util.concurrent.atomic.AtomicIntegerArray(5)

    /** Battery saves (.srm). Standard format: can be exported to/imported from PC emulators. */
    val saveDir: File get() = File(appContext.filesDir, "saves").apply { mkdirs() }

    /** Optional files the user supplies (e.g. coprocessor firmware). Never bundled. */
    val systemDir: File get() = File(appContext.filesDir, "system").apply { mkdirs() }

    private val running get() = _state.value as? EmulatorState.Running

    /** Whether the activity is in the foreground. Set by MainActivity, read when a launch ends. */
    @Volatile private var appVisible = true

    /**
     * Called from MainActivity.onResume/onPause. Records the state at once (a game that
     * finishes loading while we're in the background starts paused), then applies it.
     * Order-independent: the coroutine applies whatever the latest value is.
     */
    fun setAppVisible(visible: Boolean, scope: CoroutineScope) {
        appVisible = visible
        scope.launch { setPauseReason(PauseReason.BACKGROUND, !appVisible) }
    }

    // ------------------------------------------------------------------ lifecycle ---------

    /**
     * Stops any running game, then [prepare]s the ROM (copies it to cache/run) and starts it.
     * The old game is stopped *before* its temporary copy is replaced.
     */
    /**
     * @param saveName the game's stable save name (null = no saves, e.g. the test pattern)
     * @param resume true = start from the auto-save, false = power on, null = follow the setting
     */
    suspend fun launch(
        title: String,
        gameId: Long?,
        saveName: String?,
        resume: Boolean? = null,
        prepare: suspend () -> ImportedRom,
    ) = withContext(nativeLane) {
        stopLocked()
        _state.value = EmulatorState.Loading(title)
        val rom = try {
            prepare()
        } catch (e: Exception) {
            _state.value = EmulatorState.Failed(e.message ?: "Couldn't open $title")
            return@withContext
        }
        if (!coreReady) {
            NativeBridge.nativeInit(NativeBridge.CORE_LIBRARY, systemDir.absolutePath, saveDir.absolutePath)?.let {
                _state.value = EmulatorState.Failed("Couldn't start the emulator core: $it")
                return@withContext
            }
            coreReady = true
        }
        val settings = settingsRepo.forGame(gameId)
        gamePrefs = settingsRepo.scoped(gameId)
        val prefs = gamePrefs.app
        // A newer copy of the battery save in the sync folder (from a PC, say) wins.
        if (saveName != null && saveSync?.pull(saveName) == true) _messages.tryEmit("Using the newer save from your sync folder")
        val ports = saveName?.let { settingsRepo.global.portDevices(it) } ?: PortDevices.DEFAULT
        currentHeader = rom.header
        currentTitle = title
        // Disk games need the player's own BIOS file: say so plainly instead of a core error.
        if (rom.header?.format == NesHeader.Format.FDS && !FdsBios.installed(systemDir)) {
            _state.value = EmulatorState.Failed(
                "$title is a Famicom Disk System game. Disk games need the console's BIOS file " +
                    "(disksys.rom), which you copy from your own Famicom Disk System: open Settings > " +
                    "Disk System BIOS to add it. Cartridge games don't need it.",
            )
            return@withContext
        }
        applyPorts(ports)
        applyAudioOptions(prefs)
        NativeBridge.nativeSetFdsOptions(prefs.fdsFastLoad, prefs.fdsAutoSwitch)
        // Core options must be set before the game loads (overscan changes the picture size,
        // the custom palette file is read at load).
        writePaletteFile(settings.display.palette)
        applyCoreOptions(settings.display)
        while (NativeBridge.nativePollMessage() != null) { /* drop messages from earlier games */ }
        NativeBridge.nativeLoadGame(rom.file.absolutePath)?.let {
            val why = generateSequence { NativeBridge.nativePollMessage() }.take(8).toList().lastOrNull()
            _state.value = EmulatorState.Failed("Couldn't open $title: ${why ?: it}")
            return@withContext
        }
        gameLoaded = true
        currentGameId = gameId
        playedNanos = 0
        clearInput()
        applyDisplay(settings.display)
        NativeBridge.nativeSetRewindConfig(REWIND_BUDGET_MB, REWIND_SNAPSHOT_INTERVAL)
        NativeBridge.nativeSetRewindEnabled(prefs.rewindEnabled && entitlements.has(ProFeature.REWIND))
        NativeBridge.nativeSetRewinding(false)
        NativeBridge.nativeSetSpeed(1)
        NativeBridge.nativeSetTurbo(prefs.turboButtons)
        NativeBridge.nativeSetTurboPeriod(prefs.turboPeriod)
        applyPicture(prefs)
        applyAudio(prefs)
        currentSaveName = saveName
        applyCheatsLocked(gameId)
        // Auto-resume: continue from slot 0 (the automatic save made when the game was left).
        // Done before the emulation thread starts, so no power-on frames play first.
        val wantResume = resume ?: prefs.autoResume
        var resumed = false
        if (wantResume && saveName != null && saveStates.hasAutoSave(saveName)) {
            val error = saveStates.load(saveName, SaveSlot.AUTO_SLOT)
            resumed = error == null
            if (error != null) _messages.tryEmit("Couldn't resume: $error")
        }
        NativeBridge.nativeStart()
        startCounting()
        val focused = audioFocus.request()
        val startReasons = buildSet {
            if (!focused) add(PauseReason.AUDIO_FOCUS)
            if (!appVisible) add(PauseReason.BACKGROUND) // Home pressed while the game was loading
        }
        _state.value = EmulatorState.Running(
            title = title, header = rom.header, gameId = gameId, saveName = saveName, settings = settings, prefs = prefs,
            resumedFromAutoSave = resumed,
            canUseUnlimitedStates = entitlements.has(ProFeature.UNLIMITED_SAVE_STATES),
            canUseCheats = entitlements.has(ProFeature.CHEATS),
            pauseReasons = startReasons,
            canRewind = entitlements.has(ProFeature.REWIND),
            canFastForward = entitlements.has(ProFeature.FAST_FORWARD),
            canUseShaderPack = entitlements.has(ProFeature.SHADER_PACK),
            ports = ports,
            zapper = ports.zapperOn(rom.header, title),
            multitap = ports.resolvedMultitap(rom.header, title),
            fiftyHz = NativeBridge.nativeFps() < 55.0,
            fds = FdsDrive.decode(NativeBridge.nativeFdsStatus()),
        )
        if (startReasons.isNotEmpty()) applyPausedLocked(true)
        startWatching()
    }

    // ------------------------------------------------------------------ core messages, disk ----

    private var watchJob: kotlinx.coroutines.Job? = null

    /**
     * While a game runs: forwards the core's own messages (disk inserted / ejected, BIOS
     * problems) to the snackbar and keeps the disk-drive and 50/60 Hz state fresh.
     */
    private fun startWatching() {
        watchJob?.cancel()
        watchJob = sessionScope.launch(Dispatchers.Default) {
            while (true) {
                kotlinx.coroutines.delay(250)
                if (!gameLoaded) continue
                while (true) {
                    val msg = NativeBridge.nativePollMessage() ?: break
                    // Region switches are already shown by the menu; everything else is news.
                    // A flip we asked for shows only "... Inserted", not the "... Ejected" before it.
                    val ownSwap = msg.endsWith("Ejected") && System.currentTimeMillis() - lastFdsRequestAt < 3000
                    if (!msg.startsWith("System:") && !ownSwap) _messages.tryEmit(msg)
                }
                val fds = FdsDrive.decode(NativeBridge.nativeFdsStatus())?.copy(loading = NativeBridge.nativeFdsLoading())
                val fifty = NativeBridge.nativeFps() < 55.0
                // Automatic side switching happened (no request of ours): say so once.
                val before = (_state.value as? EmulatorState.Running)?.fds
                if (fds != null && before != null && !fds.empty && !before.empty && fds.selectedSide != before.selectedSide &&
                    System.currentTimeMillis() - lastFdsRequestAt > 3000
                ) {
                    _messages.tryEmit("${fds.sideLabel} is in (switched automatically)")
                }
                _state.update {
                    if (it is EmulatorState.Running && (it.fds != fds || it.fiftyHz != fifty)) it.copy(fds = fds, fiftyHz = fifty) else it
                }
            }
        }
    }

    @Volatile private var lastFdsRequestAt = 0L

    /** Disk games: eject, insert, or flip to the other side. */
    suspend fun fdsAction(action: FdsAction) = withContext(nativeLane) {
        val r = running ?: return@withContext
        if (r.fds == null) {
            if (action == FdsAction.FLIP) _messages.tryEmit("This game isn't on a disk")
            return@withContext
        }
        lastFdsRequestAt = System.currentTimeMillis()
        NativeBridge.nativeFdsAction(action.nativeValue)
    }

    /** Disk games: put [side] in the drive (0 = disk 1 side A). */
    suspend fun fdsInsertSide(side: Int) = withContext(nativeLane) {
        val drive = running?.fds ?: return@withContext
        if (side !in 0 until drive.sides) return@withContext
        lastFdsRequestAt = System.currentTimeMillis()
        NativeBridge.nativeFdsInsertSide(side)
    }

    /** The Custom palette file changed: make the core read it again. */
    suspend fun reloadPalette() = withContext(nativeLane) {
        val r = running ?: return@withContext
        writePaletteFile(r.display.palette, reload = true)
        applyCoreOptions(r.display)
    }

    /** VS System arcade games: insert a coin. */
    fun insertCoin() {
        if (running == null) return
        NativeBridge.nativeInsertCoin()
    }

    suspend fun stop() = withContext(nativeLane) {
        stopLocked()
        _state.value = EmulatorState.Idle
    }

    suspend fun reset() = withContext(nativeLane) {
        if (gameLoaded) NativeBridge.nativeReset()
    }

    private suspend fun stopLocked() {
        watchJob?.cancel()
        watchJob = null
        if (!gameLoaded) return
        autoSaveLocked()  // slot 0: "where you left off"
        audioFocus.abandon()
        NativeBridge.nativeStop()        // stops the emulation thread and the audio stream
        NativeBridge.nativeUnloadGame()  // the host writes <game>.srm here (save guard applies)
        currentSaveName?.let { saveSync?.push(it) }
        gameLoaded = false
        pendingCustomPaletteReload = false
        stopCounting()
        reportPlayTime()
        currentGameId = null
        gamePrefs = settingsRepo.global
        currentSaveName = null
        clearInput()
    }

    fun clearFailure() {
        _state.update { if (it is EmulatorState.Failed) EmulatorState.Idle else it }
    }

    // ------------------------------------------------------------------ pausing -----------

    /** Adds or removes one reason to be paused. Pausing also writes the battery save. */
    suspend fun setPauseReason(reason: PauseReason, active: Boolean) = withContext(nativeLane) {
        val current = running ?: return@withContext
        val reasons = if (active) current.pauseReasons + reason else current.pauseReasons - reason
        if (reasons == current.pauseReasons) return@withContext
        val wasPaused = current.paused
        _state.update { if (it is EmulatorState.Running) it.copy(pauseReasons = reasons) else it }
        val nowPaused = reasons.isNotEmpty()
        if (nowPaused != wasPaused) applyPausedLocked(nowPaused)
        // Sent to the background: Android may kill us there, so save "where you left off",
        // and hand the battery save to the sync folder.
        if (reason == PauseReason.BACKGROUND && active) {
            autoSaveLocked()
            val name = currentSaveName
            if (saveSync != null && name != null && gameLoaded) {
                NativeBridge.nativeFlushSram()
                saveSync.push(name)
            }
        }
    }

    private suspend fun applyPausedLocked(paused: Boolean) {
        if (!gameLoaded) return
        NativeBridge.nativeSetPaused(paused)
        if (paused) {
            stopCounting()
            reportPlayTime() // the app may be killed while in the background
            setRewindingNative(false)
        } else {
            startCounting()
            if (pendingCustomPaletteReload) {
                pendingCustomPaletteReload = false
                sessionScope.launch {
                    kotlinx.coroutines.delay(50) // let FCEUmm run a couple frames with "default" so it reloads nes.pal
                    if (gameLoaded && running?.display?.palette?.coreValue == "custom") {
                        NativeBridge.nativeSetOption("fceumm_palette", "custom")
                    }
                }
            }
        }
    }

    /** Pause button. Resuming also takes the audio back (e.g. after a music app took it). */
    suspend fun toggleUserPause() {
        val r = running ?: return
        val pausedByUserOrAudio = PauseReason.USER in r.pauseReasons || PauseReason.AUDIO_FOCUS in r.pauseReasons
        if (pausedByUserOrAudio) {
            audioFocus.request()
            setPauseReason(PauseReason.AUDIO_FOCUS, false)
            setPauseReason(PauseReason.USER, false)
        } else {
            setPauseReason(PauseReason.USER, true)
        }
    }

    private fun onAudioFocus(event: AudioFocusController.Event, active: Boolean) {
        // Called on the main thread by AudioManager.
        sessionScope.launch {
            when (event) {
                // Short interruption (call, navigation prompt): pause, resume automatically.
                AudioFocusController.Event.TRANSIENT_LOSS -> setPauseReason(PauseReason.AUDIO_FOCUS, active)
                // Another app took over (music player started): stay paused until the player
                // taps Resume, like any media app.
                AudioFocusController.Event.PERMANENT_LOSS -> if (active) {
                    setPauseReason(PauseReason.USER, true)
                    setPauseReason(PauseReason.AUDIO_FOCUS, false)
                }
            }
        }
    }

    // ------------------------------------------------------------------ save states -------

    private suspend fun autoSaveLocked() {
        val name = currentSaveName ?: return
        if (!settingsRepo.global.app.autoSave) return
        saveStates.save(name, SaveSlot.AUTO_SLOT)
    }

    suspend fun listSaveSlots(): List<SaveSlot> {
        val name = running?.saveName ?: return emptyList()
        return saveStates.slots(name)
    }

    /** Saves into [slot] (null = a new slot). Free version: slot 1 only. */
    suspend fun saveState(slot: Int?) = withContext(nativeLane) {
        val r = running ?: return@withContext
        val name = r.saveName ?: return@withContext
        val target = slot ?: if (r.canUseUnlimitedStates) saveStates.nextFreeSlot(name) else 1
        if (target > 1 && !r.canUseUnlimitedStates) return@withContext
        val error = saveStates.save(name, target)
        _messages.tryEmit(error?.let { "Couldn't save: $it" } ?: "Saved to slot $target")
    }

    suspend fun loadState(slot: Int) = withContext(nativeLane) {
        val name = running?.saveName ?: return@withContext
        val error = saveStates.load(name, slot)
        _messages.tryEmit(
            error?.let { "Couldn't load: $it" }
                ?: if (slot == SaveSlot.AUTO_SLOT) "Loaded the auto-save" else "Loaded slot $slot",
        )
        if (error == null) _state.update { if (it is EmulatorState.Running) it.copy(resumedFromAutoSave = false) else it }
    }

    suspend fun deleteState(slot: Int) = withContext(nativeLane) {
        val name = running?.saveName ?: return@withContext
        saveStates.delete(name, slot)
    }

    /** "Start fresh" after an auto-resume: power-cycle the game (the battery save stays). */
    suspend fun startFresh() = withContext(nativeLane) {
        if (!gameLoaded) return@withContext
        NativeBridge.nativeReset()
        _state.update { if (it is EmulatorState.Running) it.copy(resumedFromAutoSave = false) else it }
    }

    fun dismissResumeNotice() {
        _state.update { if (it is EmulatorState.Running) it.copy(resumedFromAutoSave = false) else it }
    }

    /** Uses the current picture as this game's library cover. */
    suspend fun useCurrentFrameAsCover() = withContext(nativeLane) {
        val r = running ?: return@withContext
        val gameId = r.gameId ?: return@withContext
        val name = r.saveName ?: return@withContext
        val bmp = SaveStateStore.captureFrame() ?: return@withContext
        runCatching { saveFiles.setCover(gameId, name, bmp) }
            .onSuccess { _messages.tryEmit("Cover updated") }
            .onFailure { _messages.tryEmit("Couldn't save the cover") }
        bmp.recycle()
    }

    // ------------------------------------------------------------------ cheats ------------

    /** Re-applies the game's enabled cheats (after the cheat list changes). */
    suspend fun refreshCheats() = withContext(nativeLane) { applyCheatsLocked(currentGameId) }

    private suspend fun applyCheatsLocked(gameId: Long?) {
        if (!gameLoaded) return
        val codes = if (gameId != null && entitlements.has(ProFeature.CHEATS)) {
            cheats.enabledForGame(gameId).flatMap { cheat ->
                (CheatCodes.parse(cheat.code) as? CheatCodes.Result.Valid)?.codes ?: emptyList()
            }
        } else {
            emptyList()
        }
        NativeBridge.nativeSetCheats(codes.toTypedArray())
    }

    /** True if [saveName]'s game is running right now (its .srm must not be replaced). */
    fun isRunning(saveName: String): Boolean = gameLoaded && currentSaveName == saveName

    // ------------------------------------------------------------------ settings ----------

    /** Changes picture/emulation settings, for this game if it has its own, else globally. */
    suspend fun updateDisplay(change: (DisplaySettings) -> DisplaySettings) = withContext(nativeLane) {
        val r = running ?: return@withContext
        var display = change(r.display)
        if (!entitlements.has(ProFeature.SHADER_PACK) && display.shader in PRO_SHADERS) {
            display = display.copy(shader = ShaderMode.SHARP_BILINEAR)
        }
        val settings = r.settings.copy(display = display)
        if (display.palette != r.display.palette) writePaletteFile(display.palette, reload = true)
        applyCoreOptions(display)
        applyDisplay(display)
        settingsRepo.save(r.gameId, settings)
        _state.update { if (it is EmulatorState.Running) it.copy(settings = settings) else it }
    }

    suspend fun updateLayouts(layouts: LayoutPair) = withContext(nativeLane) {
        val r = running ?: return@withContext
        val settings = r.settings.copy(layouts = layouts)
        settingsRepo.save(r.gameId, settings)
        _state.update { if (it is EmulatorState.Running) it.copy(settings = settings) else it }
    }

    /**
     * The running game's view of the settings: its own value for a setting when it has one,
     * otherwise the all-games value. (All games when no game is running.)
     */
    @Volatile var gamePrefs = settingsRepo.global
        private set

    /** The Game settings sheet changed this game's own settings: re-read and apply everything. */
    suspend fun reloadSettings() = withContext(nativeLane) {
        val r = running ?: return@withContext
        val settings = settingsRepo.forGame(r.gameId)
        val prefs = gamePrefs.app
        if (settings.display.palette != r.display.palette) writePaletteFile(settings.display.palette, reload = true)
        applyCoreOptions(settings.display)
        applyDisplay(settings.display)
        applyPicture(prefs)
        _state.update { if (it is EmulatorState.Running) it.copy(settings = settings, prefs = prefs) else it }
    }

    /** New touch layout from the editor: just for this game ([thisGameOnly]) or for all games. */
    suspend fun saveLayouts(layouts: LayoutPair, thisGameOnly: Boolean) = withContext(nativeLane) {
        val r = running ?: return@withContext
        if (thisGameOnly && r.gameId != null) gamePrefs.setOwn(GlobalSettings.TOUCH_LAYOUT, layouts.encode()) else gamePrefs.layouts = layouts
        val settings = r.settings.copy(layouts = layouts, perGame = gamePrefs.ownCount() > 0)
        _state.update { if (it is EmulatorState.Running) it.copy(settings = settings) else it }
    }

    /** App preferences (rewind on/off, fast-forward speed, haptics ...); per-game ones go to the game's own value if it has one. */
    suspend fun updatePrefs(change: (AppPreferences) -> AppPreferences) = withContext(nativeLane) {
        val prefs = change(gamePrefs.app)
        gamePrefs.app = prefs
        if (gameLoaded) {
            NativeBridge.nativeSetRewindEnabled(prefs.rewindEnabled && entitlements.has(ProFeature.REWIND))
            NativeBridge.nativeSetTurbo(prefs.turboButtons)
            NativeBridge.nativeSetTurboPeriod(prefs.turboPeriod)
        }
        applyPicture(prefs)
        applyAudio(prefs)
        applyAudioOptions(prefs)
        NativeBridge.nativeSetFdsOptions(prefs.fdsFastLoad, prefs.fdsAutoSwitch)
        _state.update { if (it is EmulatorState.Running) it.copy(prefs = prefs) else it }
    }

    // The screen tells us which way the phone is held; each orientation has its own placement.
    @Volatile private var landscape = true

    fun setPictureOrientation(landscape: Boolean) {
        this.landscape = landscape
        applyPicture(gamePrefs.app)
    }

    private fun applyPicture(prefs: AppPreferences) {
        val p = prefs.picture(landscape)
        NativeBridge.nativeSetPicturePlacement(p.sizePercent, p.position)
    }

    private fun applyAudio(prefs: AppPreferences) {
        NativeBridge.nativeSetVolume(prefs.volume)
        NativeBridge.nativeSetLargeAudioBuffer(prefs.bluetoothAudio)
    }

    private fun applyDisplay(d: DisplaySettings) {
        NativeBridge.nativeSetAspectMode(d.aspect.nativeValue)
        NativeBridge.nativeSetIntegerScale(d.integerScale)
        val shader = if (d.shader in PRO_SHADERS && !entitlements.has(ProFeature.SHADER_PACK)) ShaderMode.SHARP_BILINEAR else d.shader
        NativeBridge.nativeSetShader(shader.nativeValue)
    }

    /** Picture and hardware options the core handles itself (per game or global). */
    private fun applyCoreOptions(d: DisplaySettings) {
        // Run-ahead is done by our frontend (FCEUmm has no such option).
        NativeBridge.nativeSetRunAhead(d.runAhead)
        // If a custom/monochrome reload is deferred until unpause, keep "default" set so the
        // first resumed frames trigger FCEUmm's palette change check before switching back.
        if (!pendingCustomPaletteReload || d.palette.coreValue != "custom") {
            NativeBridge.nativeSetOption("fceumm_palette", d.palette.coreValue)
        }
        val v = if (d.cropOverscan) "8" else "0"
        NativeBridge.nativeSetOption("fceumm_overscan_v_top", v)
        NativeBridge.nativeSetOption("fceumm_overscan_v_bottom", v)
        val h = if (d.cropSides) "8" else "0"
        NativeBridge.nativeSetOption("fceumm_overscan_h_left", h)
        NativeBridge.nativeSetOption("fceumm_overscan_h_right", h)
        val ntsc = if (d.ntscFilter != NtscFilter.OFF && !entitlements.has(ProFeature.SHADER_PACK)) NtscFilter.OFF else d.ntscFilter
        NativeBridge.nativeSetOption("fceumm_ntsc_filter", ntsc.coreValue)
        NativeBridge.nativeSetOption("fceumm_nospritelimit", if (d.noSpriteLimit) "enabled" else "disabled")
        NativeBridge.nativeSetOption("fceumm_overclocking", if (d.overclock) "2x-Postrender" else "disabled")
    }

    /** Sound options the core handles itself (global preferences). */
    private fun applyAudioOptions(p: AppPreferences) {
        NativeBridge.nativeSetOption("fceumm_sndlowpass", if (p.consoleSoundFilter) "enabled" else "disabled")
    }

    /**
     * MONOCHROME and CUSTOM use the core's "custom" palette slot, which reads <system>/nes.pal.
     * The file must exist when the game loads; with [reload] (changed mid-game) the core is
     * pointed at another palette for a moment so it reads the new file.
     */
    private suspend fun writePaletteFile(p: NesPalette, reload: Boolean = false) {
        val target = java.io.File(systemDir, "nes.pal")
        runCatching {
            when (p) {
                NesPalette.MONOCHROME -> target.writeBytes(Palettes.monochrome())
                NesPalette.CUSTOM -> {
                    val custom = java.io.File(systemDir, Palettes.CUSTOM_FILE)
                    if (custom.exists()) custom.copyTo(target, overwrite = true) else target.writeBytes(Palettes.monochrome())
                }
                // Keep a file there so "custom" works later in this session without a restart.
                else -> if (!target.exists()) target.writeBytes(Palettes.monochrome())
            }
        }
        if (reload && gameLoaded && p.coreValue == "custom") {
            NativeBridge.nativeSetOption("fceumm_palette", "default")
            if (running?.paused == true) {
                // Quick Menu pauses the emulation thread, so no frames run until resume.
                pendingCustomPaletteReload = true
            } else {
                pendingCustomPaletteReload = false
                kotlinx.coroutines.delay(60)   // a few frames: the core applies options between frames
            }
        } else {
            pendingCustomPaletteReload = false
        }
    }

    // ------------------------------------------------------------------ Pro unlock ---------

    /** Pro was bought (or refunded) while a game runs: switch features on/off right away. */
    suspend fun onEntitlementsChanged() = withContext(nativeLane) {
        val r = running ?: return@withContext
        val canRewind = entitlements.has(ProFeature.REWIND)
        val canFastForward = entitlements.has(ProFeature.FAST_FORWARD)
        NativeBridge.nativeSetRewindEnabled(r.prefs.rewindEnabled && canRewind)
        if (!canFastForward && r.speed > 1) NativeBridge.nativeSetSpeed(1)
        if (!canRewind) setRewindingNative(false)
        _state.update {
            if (it !is EmulatorState.Running) it else it.copy(
                canRewind = canRewind,
                canFastForward = canFastForward,
                canUseShaderPack = entitlements.has(ProFeature.SHADER_PACK),
                canUseUnlimitedStates = entitlements.has(ProFeature.UNLIMITED_SAVE_STATES),
                canUseCheats = entitlements.has(ProFeature.CHEATS),
                speed = if (canFastForward) it.speed else 1,
            )
        }
        applyDisplay(r.display)       // CRT/LCD fall back to Sharp bilinear without Pro
        applyCoreOptions(r.display)   // so does the NTSC TV filter
        applyCheatsLocked(currentGameId)
    }

    // ------------------------------------------------------------------ speed & rewind ----

    /** 1 = normal; anything else = fast-forward at the chosen speed (sound muted). */
    fun setFastForward(on: Boolean) {
        val r = running ?: return
        if (on && !r.canFastForward) return
        val speed = if (on) r.prefs.fastForwardSpeed else 1
        NativeBridge.nativeSetSpeed(speed)
        _state.update { if (it is EmulatorState.Running) it.copy(speed = speed) else it }
    }

    fun toggleFastForward() {
        val r = running ?: return
        setFastForward(r.speed == 1)
    }

    /** Hold-to-rewind. Battery saves on disk are never overwritten by a rewind. */
    fun setRewinding(held: Boolean) {
        val r = running ?: return
        setRewindingNative(held && r.canRewind && r.prefs.rewindEnabled && !r.paused)
    }

    private fun setRewindingNative(held: Boolean) {
        if (!gameLoaded) return
        NativeBridge.nativeSetRewinding(held)
        _state.update { if (it is EmulatorState.Running && it.rewinding != held) it.copy(rewinding = held) else it }
    }

    /** Seconds of history available to rewind right now. */
    fun rewindSeconds(): Double = if (gameLoaded) NativeBridge.nativeRewindSeconds() else 0.0

    fun requestQuickMenu() {
        if (running != null) _quickMenuRequests.tryEmit(Unit)
    }

    // ------------------------------------------------------------------ input -------------

    /** Touch controls always play as player 1. */
    fun setTouchMask(mask: Int) {
        if (touchMask.getAndSet(mask) != mask) pushInput()
    }

    /** D-pad bits from tilting the phone (player 1, added to touch and controller input). */
    private val tiltMask = AtomicInteger(0)
    fun setTiltMask(mask: Int) {
        if (tiltMask.getAndSet(mask) != mask) pushInput()
    }

    /** [player] 0 = player 1 ... 4 = player 5. The core asks for player n as input port n. */
    fun setGamepadMask(player: Int, mask: Int) {
        if (player !in 0 until MAX_PLAYERS) return
        if (gamepadMasks.getAndSet(player, mask) != mask) pushInput()
    }

    private fun clearInput() {
        touchMask.set(0)
        tiltMask.set(0)
        for (i in 0 until MAX_PLAYERS) gamepadMasks.set(i, 0)
        pushInput()
    }

    private fun pushInput() {
        if (!coreReady) return
        NativeBridge.nativeSetButtons(0, touchMask.get() or tiltMask.get() or gamepadMasks.get(0))
        for (i in 1 until MAX_PLAYERS) NativeBridge.nativeSetButtons(i, gamepadMasks.get(i))
    }

    // ------------------------------------------------------------------ ports -------------

    /** How many controller players the running game has (2, or 4 with a four-player adapter). */
    fun players(): Int = running?.multitap?.players ?: 2

    /**
     * Changes the region / Zapper / four-player adapter for the running game (remembered per
     * game). The region switches the console's timing at once (FCEUmm needs no restart).
     */
    suspend fun setPortDevices(devices: PortDevices) = withContext(nativeLane) {
        val r = running ?: return@withContext
        r.saveName?.let { settingsRepo.global.setPortDevices(it, devices) }
        applyPorts(devices)
        clearInput()
        if (devices.region != r.ports.region) _messages.tryEmit("Region: ${devices.region.label}")
        _state.update {
            if (it is EmulatorState.Running) it.copy(
                ports = devices,
                zapper = devices.zapperOn(currentHeader, currentTitle),
                multitap = devices.resolvedMultitap(currentHeader, currentTitle),
            ) else it
        }
    }

    /** Header and title of the running game (for the Auto Zapper / adapter choices). */
    private var currentHeader: NesHeader? = null
    private var currentTitle: String = ""

    private fun applyPorts(p: PortDevices) {
        NativeBridge.nativeSetOption("fceumm_region", p.region.coreValue)
        val zapper = p.zapperOn(currentHeader, currentTitle)
        val multitap = p.resolvedMultitap(currentHeader, currentTitle)
        // Port 1: always a pad. Port 2: Zapper or pad. Ports 3-4: pads with the Four Score
        // (FCEUmm switches the Four Score on when a gamepad is in port 3 or 4), else Auto.
        // Port 5 (Famicom expansion): the Famicom 4-player adapter, or Auto (the core's
        // database picks Arkanoid paddles etc.).
        NativeBridge.nativeSetPortDevice(0, Devices.GAMEPAD)
        NativeBridge.nativeSetPortDevice(1, if (zapper) Devices.ZAPPER else if (p.zapper == ZapperMode.OFF) Devices.GAMEPAD else Devices.AUTO)
        val fourScore = multitap == Multitap.FOUR_SCORE
        NativeBridge.nativeSetPortDevice(2, if (fourScore) Devices.GAMEPAD else Devices.AUTO)
        NativeBridge.nativeSetPortDevice(3, if (fourScore) Devices.GAMEPAD else Devices.AUTO)
        NativeBridge.nativeSetPortDevice(4, if (multitap == Multitap.FAMICOM_4P) Devices.FC_4PLAYERS else Devices.AUTO)
    }

    // Zapper aiming and touch mouse. Plain setters: called from the UI thread.
    fun setPointer(x: Int, y: Int, down: Boolean, buttons: Int) { if (coreReady) NativeBridge.nativeSetPointer(x, y, down, buttons) }
    fun addMouseMotion(dx: Int, dy: Int) { if (coreReady && (dx != 0 || dy != 0)) NativeBridge.nativeAddMouseMotion(dx, dy) }
    fun setMouseButtons(buttons: Int) { if (coreReady) NativeBridge.nativeSetMouseButtons(buttons) }

    /** Shows a short message over the game (snackbar). */
    fun notify(message: String) { _messages.tryEmit(message) }

    // ------------------------------------------------------------------ quick save --------

    /** Controller hotkey: save to slot 1 (the slot every edition has). */
    suspend fun quickSave() {
        if (running?.saveName == null) return
        saveState(1)
    }

    /** Controller hotkey: load slot 1, if there is one. */
    suspend fun quickLoad() = withContext(nativeLane) {
        val name = running?.saveName ?: return@withContext
        if (saveStates.slots(name).none { it.slot == 1 }) {
            _messages.tryEmit("Nothing in slot 1 yet. Hold the quick-save button first.")
            return@withContext
        }
        loadState(1)
    }

    // ------------------------------------------------------------------ play time ---------

    private fun startCounting() {
        if (runningSinceNanos == 0L) runningSinceNanos = System.nanoTime()
    }

    private fun stopCounting() {
        if (runningSinceNanos != 0L) {
            playedNanos += System.nanoTime() - runningSinceNanos
            runningSinceNanos = 0L
        }
    }

    private suspend fun reportPlayTime() {
        val id = currentGameId ?: return
        val seconds = playedNanos / 1_000_000_000L
        if (seconds > 0) {
            playedNanos -= seconds * 1_000_000_000L
            runCatching { onPlayTime(id, seconds) }
        }
    }

    private companion object {
        /** Rewind history budget. Typical games: well over a minute of history at 30 snapshots/s. */
        const val REWIND_BUDGET_MB = 32
        /** Snapshot every 2nd frame (30 Hz): half the CPU cost, twice the history. */
        const val REWIND_SNAPSHOT_INTERVAL = 2
        val PRO_SHADERS = setOf(ShaderMode.CRT_SCANLINES, ShaderMode.LCD_GRID)
        /** Player 1 + players 2-5 on a multitap. */
        const val MAX_PLAYERS = 5
    }
}
