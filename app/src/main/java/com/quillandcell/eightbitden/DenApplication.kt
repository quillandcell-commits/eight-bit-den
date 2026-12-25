package com.quillandcell.eightbitden

import android.app.Application
import com.quillandcell.eightbitden.billing.ProStore
import com.quillandcell.eightbitden.billing.ProStoreFactory
import com.quillandcell.eightbitden.covers.Covers
import com.quillandcell.eightbitden.data.db.DenDatabase
import com.quillandcell.eightbitden.data.library.LibraryRepository
import com.quillandcell.eightbitden.emu.EmulatorSession
import com.quillandcell.eightbitden.input.ControllerManager
import com.quillandcell.eightbitden.data.db.GameEntity
import com.quillandcell.eightbitden.rom.PatchStore
import com.quillandcell.eightbitden.rom.RomPatcher
import com.quillandcell.eightbitden.rom.RomImporter
import com.quillandcell.eightbitden.saves.SaveFiles
import com.quillandcell.eightbitden.saves.SaveSync
import com.quillandcell.eightbitden.saves.SaveStateStore
import com.quillandcell.eightbitden.settings.Entitlements
import com.quillandcell.eightbitden.settings.GlobalSettings
import com.quillandcell.eightbitden.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Tiny manual dependency container: no DI framework needed at this size. */
class DenApplication : Application() {
    /** Lives as long as the process: library scans and saves must not die with a screen. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val database: DenDatabase by lazy { DenDatabase.create(this) }
    val library: LibraryRepository by lazy { LibraryRepository(this, database, appScope) { ids -> globalSettings.keepOnlyGames(ids) } }
    val romImporter: RomImporter by lazy { RomImporter(this) }
    val patches: PatchStore by lazy { PatchStore(this) }

    /** The save name a library game plays under: its own, or a separate one while it's patched. */
    fun saveNameFor(game: GameEntity): String =
        RomPatcher.patchedSaveName(game.saveName, patches.active(game.id)?.name)
    val globalSettings: GlobalSettings by lazy { GlobalSettings(this) }
    val settings: SettingsRepository by lazy { SettingsRepository(globalSettings, database.gameSettings()) }
    /** Free vs Pro. The paid edition is always Pro; the freemium one asks Google Play. */
    val entitlements: Entitlements by lazy { Entitlements(this, BuildConfig.PAID_UPFRONT, allowDebugOverride = BuildConfig.DEBUG) }
    val proStore: ProStore by lazy { ProStoreFactory.create(this, entitlements) }
    /** Cover art: the player's pictures, local images, downloaded box art (the app's only network use). */
    val covers: Covers by lazy { Covers(this, database.games(), globalSettings, appScope) }
    val controllers: ControllerManager by lazy { ControllerManager(this, globalSettings) }
    val saveStates: SaveStateStore by lazy { SaveStateStore(this) }
    val saveFiles: SaveFiles by lazy { SaveFiles(this, database.games()) }
    val saveSync: SaveSync by lazy { SaveSync(this, globalSettings) { saveFiles.saveDir } }
    val session: EmulatorSession by lazy {
        EmulatorSession(this, settings, entitlements, saveStates, saveFiles, database.cheats(), saveSync) { gameId, seconds ->
            library.addPlayTime(gameId, seconds)
        }
    }

    override fun onCreate() {
        super.onCreate()
        // No game can be running in a fresh process: drop any leftover temporary ROM copy
        // (off the main thread; RomImporter serialises it with a launch's own copy).
        appScope.launch(Dispatchers.IO) { romImporter.clearRunDir() }
        // Pick up games added, renamed or deleted while the app was closed (fast: unchanged
        // files aren't re-read).
        library.rescanAll()
        // 1.2.0: games' old all-or-nothing custom settings become per-setting values.
        appScope.launch(Dispatchers.IO) { runCatching { settings.migrateAllLegacy() } }
        // Restore a Pro purchase (or notice a refund) and follow changes in a running game.
        proStore.start()
        appScope.launch { entitlements.isPro.drop(1).collect { session.onEntitlementsChanged() } }
        // New games found: fetch their covers in the background (if the player said yes, on Wi-Fi).
        appScope.launch {
            library.scanStatus.map { it.running }.distinctUntilChanged().collect { running -> if (!running) covers.autoStart() }
        }
    }
}
