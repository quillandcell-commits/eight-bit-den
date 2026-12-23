package com.quillandcell.eightbitden.settings

import android.content.Context
import androidx.core.content.edit
import com.quillandcell.eightbitden.data.db.GameSettingsDao
import com.quillandcell.eightbitden.data.db.GameSettingsEntity
import com.quillandcell.eightbitden.emu.AspectMode
import com.quillandcell.eightbitden.emu.NesPalette
import com.quillandcell.eightbitden.emu.NtscFilter
import com.quillandcell.eightbitden.emu.ShaderMode
import com.quillandcell.eightbitden.input.LayoutPair
import com.quillandcell.eightbitden.input.PortDevices

/**
 * Picture / emulation settings that can be set globally or per game.
 * Per-game values live in the game_settings table; global ones in SharedPreferences.
 */
data class DisplaySettings(
    val aspect: AspectMode = AspectMode.CRT_4_3,
    val integerScale: Boolean = false,
    val shader: ShaderMode = ShaderMode.SHARP_BILINEAR,
    /** Crop 8 lines at the top and bottom (TVs hid them; games put garbage there). On by default. */
    val cropOverscan: Boolean = true,
    /** 1 frame of run-ahead: lower input lag, about twice the CPU. Off by default. */
    val runAhead: Boolean = false,
    val palette: NesPalette = NesPalette.NTSC_COMPOSITE,
    /** Also crop 8 pixels left and right (hides the scrolling garbage in Super Mario Bros. 3 & co.). */
    val cropSides: Boolean = false,
    val ntscFilter: NtscFilter = NtscFilter.OFF,
    /** Remove the 8-sprites-per-scanline limit: much less flicker (a few games use it for effects). */
    val noSpriteLimit: Boolean = false,
    /** Run the CPU twice as fast during the frame's idle time: less slowdown in busy scenes. */
    val overclock: Boolean = false,
)

/** Global-only preferences (not per game). */
data class AppPreferences(
    val rewindEnabled: Boolean = true,
    /** Speed used by the fast-forward button / R2: 2 or 4. */
    val fastForwardSpeed: Int = 4,
    val haptics: Boolean = true,
    val diagonalAssist: Boolean = true,
    /** Keep showing touch controls even while a controller is connected. */
    val touchWithController: Boolean = false,
    /** Save state slot 0 whenever the game is left or sent to the background. */
    val autoSave: Boolean = true,
    /** Start games from that auto-save instead of from power-on. */
    val autoResume: Boolean = false,
    /** (Kept for settings compatibility with the Den family; 8-Bit Den has no shoulder buttons.) */
    val toggleShoulders: Boolean = false,
    /** Pad buttons (PadBits) that auto-fire while held, from touch or a controller. */
    val turboButtons: Int = 0,
    /** Turbo speed: frames pressed, then frames released (1 = 30 / s, 2 = 15 / s, 3 = 10 / s, 4 = 7.5 / s). */
    val turboPeriod: Int = 2,
    /** Show the dedicated Turbo A / Turbo B touch buttons. */
    val turboTouchButtons: Boolean = true,
    /** "RF filter": the muffled sound of a console on an RF / antenna connection. Off = crisp. */
    val consoleSoundFilter: Boolean = false,
    /** Widescreen hack: extra 16-pixel columns each side (0 = off). Experimental: some games glitch. */
    val widescreenTiles: Int = 0,
    /** Tilt the phone to press the D-pad (touch controls only). */
    val tiltDpad: Boolean = false,
    /** Colour style of the touch controls (TouchTheme name). */
    val touchTheme: String = "LAVENDER",
    val pictureLandscape: PicturePlacement = PicturePlacement.LANDSCAPE_DEFAULT,
    val picturePortrait: PicturePlacement = PicturePlacement.PORTRAIT_DEFAULT,
    /** Game volume, 0-100 %. */
    val volume: Int = 100,
    /** Extra audio buffering for Bluetooth headphones (a little more delay, no crackle). */
    val bluetoothAudio: Boolean = false,
) {
    fun picture(landscape: Boolean): PicturePlacement = if (landscape) pictureLandscape else picturePortrait
    fun withPicture(landscape: Boolean, p: PicturePlacement): AppPreferences =
        if (landscape) copy(pictureLandscape = p) else copy(picturePortrait = p)
}

/** Everything the emulator screen needs for one game, already resolved. */
data class GameSettings(
    val display: DisplaySettings,
    val layouts: LayoutPair,
    /** True if this game has its own settings (otherwise it follows the global defaults). */
    val perGame: Boolean,
)

/** SharedPreferences-backed global settings. */
class GlobalSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var display: DisplaySettings
        get() = DisplaySettings(
            aspect = enumOf(prefs.getString("aspect", null), AspectMode.CRT_4_3),
            integerScale = prefs.getBoolean("integer_scale", false),
            shader = enumOf(prefs.getString("shader", null), ShaderMode.SHARP_BILINEAR),
            cropOverscan = prefs.getBoolean("crop_overscan", true),
            runAhead = prefs.getBoolean("run_ahead", false),
            palette = enumOf(prefs.getString("palette", null), NesPalette.NTSC_COMPOSITE),
            cropSides = prefs.getBoolean("crop_sides", false),
            ntscFilter = enumOf(prefs.getString("ntsc_filter", null), NtscFilter.OFF),
            noSpriteLimit = prefs.getBoolean("no_sprite_limit", false),
            overclock = prefs.getBoolean("overclock", false),
        )
        set(v) = prefs.edit {
            putString("aspect", v.aspect.name)
            putBoolean("integer_scale", v.integerScale)
            putString("shader", v.shader.name)
            putBoolean("crop_overscan", v.cropOverscan)
            putBoolean("run_ahead", v.runAhead)
            putString("palette", v.palette.name)
            putBoolean("crop_sides", v.cropSides)
            putString("ntsc_filter", v.ntscFilter.name)
            putBoolean("no_sprite_limit", v.noSpriteLimit)
            putBoolean("overclock", v.overclock)
        }

    var app: AppPreferences
        get() = AppPreferences(
            rewindEnabled = prefs.getBoolean("rewind", true),
            fastForwardSpeed = prefs.getInt("ff_speed", 4).let { if (it == 2) 2 else 4 },
            haptics = prefs.getBoolean("haptics", true),
            diagonalAssist = prefs.getBoolean("diagonal_assist", true),
            touchWithController = prefs.getBoolean("touch_with_controller", false),
            autoSave = prefs.getBoolean("auto_save", true),
            autoResume = prefs.getBoolean("auto_resume", false),
            toggleShoulders = prefs.getBoolean("toggle_shoulders", false),
            turboButtons = prefs.getInt("turbo_buttons", 0),
            turboPeriod = prefs.getInt("turbo_period", 2).coerceIn(1, 4),
            turboTouchButtons = prefs.getBoolean("turbo_touch_buttons", true),
            touchTheme = prefs.getString("touch_theme", null) ?: "LAVENDER",
            pictureLandscape = PicturePlacement.decode(prefs.getString("picture_landscape", null), PicturePlacement.LANDSCAPE_DEFAULT),
            picturePortrait = PicturePlacement.decode(prefs.getString("picture_portrait", null), PicturePlacement.PORTRAIT_DEFAULT),
            volume = prefs.getInt("volume", 100).coerceIn(0, 100),
            bluetoothAudio = prefs.getBoolean("bluetooth_audio", false),
            consoleSoundFilter = prefs.getBoolean("console_sound_filter", false),
            widescreenTiles = prefs.getInt("widescreen_tiles", 0).coerceIn(0, 12),
            tiltDpad = prefs.getBoolean("tilt_dpad", false),
        )
        set(v) = prefs.edit {
            putBoolean("rewind", v.rewindEnabled)
            putInt("ff_speed", v.fastForwardSpeed)
            putBoolean("haptics", v.haptics)
            putBoolean("diagonal_assist", v.diagonalAssist)
            putBoolean("touch_with_controller", v.touchWithController)
            putBoolean("auto_save", v.autoSave)
            putBoolean("auto_resume", v.autoResume)
            putBoolean("toggle_shoulders", v.toggleShoulders)
            putInt("turbo_buttons", v.turboButtons)
            putInt("turbo_period", v.turboPeriod)
            putBoolean("turbo_touch_buttons", v.turboTouchButtons)
            putString("touch_theme", v.touchTheme)
            putString("picture_landscape", v.pictureLandscape.encode())
            putString("picture_portrait", v.picturePortrait.encode())
            putInt("volume", v.volume)
            putBoolean("bluetooth_audio", v.bluetoothAudio)
            putBoolean("console_sound_filter", v.consoleSoundFilter)
            putInt("widescreen_tiles", v.widescreenTiles)
            putBoolean("tilt_dpad", v.tiltDpad)
        }

    /** Library layout: "GRID" (cover tiles) or "LIST". */
    var libraryView: String
        get() = prefs.getString("library_view", null) ?: "GRID"
        set(v) = prefs.edit { putString("library_view", v) }

    /** Library order: LibrarySort name. */
    var librarySort: String
        get() = prefs.getString("library_sort", null) ?: "A_Z"
        set(v) = prefs.edit { putString("library_sort", v) }

    /** "Download cover art" (Settings). On by default; nothing is fetched before the first-launch question is answered. */
    var coverDownload: Boolean
        get() = prefs.getBoolean("cover_download", true)
        set(v) = prefs.edit { putBoolean("cover_download", v) }

    /** The one-time "Download cover art for your games?" question was answered. */
    var coverPromptAnswered: Boolean
        get() = prefs.getBoolean("cover_prompt_answered", false)
        set(v) = prefs.edit { putBoolean("cover_prompt_answered", v) }

    /** The first-run "how it works" cards have been seen (or skipped). */
    var welcomeSeen: Boolean
        get() = prefs.getBoolean("welcome_seen", false)
        set(v) = prefs.edit { putBoolean("welcome_seen", v) }

    /** Den family: files for sister apps found by the last full scan ("pkg=n;..."). */
    var familyFound: String
        get() = prefs.getString("family_found", "") ?: ""
        set(v) = prefs.edit { putString("family_found", v) }

    /** Den family: "found games for X" notes the player closed. */
    var familyDismissed: Set<String>
        get() = prefs.getStringSet("family_dismissed", emptySet())?.toSet() ?: emptySet()
        set(v) = prefs.edit { putStringSet("family_dismissed", v) }

    var layouts: LayoutPair
        get() = LayoutPair.decode(prefs.getString("touch_layout", null))
        set(v) = prefs.edit { putString("touch_layout", v.encode()) }

    /** Per-controller button mappings, keyed by InputDevice.descriptor. */
    fun controllerMapping(descriptor: String): String? = prefs.getString("pad_$descriptor", null)
    fun setControllerMapping(descriptor: String, encoded: String?) =
        prefs.edit { if (encoded == null) remove("pad_$descriptor") else putString("pad_$descriptor", encoded) }

    /** Folder (SAF tree URI) that battery saves are mirrored to, or null. */
    var syncFolder: String?
        get() = prefs.getString("sync_folder", null)
        set(v) = prefs.edit { if (v == null) remove("sync_folder") else putString("sync_folder", v) }

    /** File name of the imported custom palette (in files/system/custom.pal), or null. */
    var customPaletteName: String?
        get() = prefs.getString("custom_palette_name", null)
        set(v) = prefs.edit { if (v == null) remove("custom_palette_name") else putString("custom_palette_name", v) }

    /** Region, Zapper and Four Score for one game (keyed by its save name). */
    fun portDevices(saveName: String): PortDevices = PortDevices.decode(prefs.getString("ports_$saveName", null))
    fun setPortDevices(saveName: String, devices: PortDevices) =
        prefs.edit { if (devices == PortDevices.DEFAULT) remove("ports_$saveName") else putString("ports_$saveName", devices.encode()) }

    private inline fun <reified T : Enum<T>> enumOf(name: String?, default: T): T =
        name?.let { n -> enumValues<T>().firstOrNull { it.name == n } } ?: default
}

/** Resolves and stores settings: per-game override when present, otherwise global. */
class SettingsRepository(val global: GlobalSettings, private val gameSettings: GameSettingsDao) {

    suspend fun forGame(gameId: Long?): GameSettings {
        val global = global.display
        val row = gameId?.let { gameSettings.get(it) }
        if (row == null) return GameSettings(global, this.global.layouts, perGame = false)
        return GameSettings(
            display = DisplaySettings(
                aspect = row.aspectMode?.let { n -> AspectMode.entries.firstOrNull { it.name == n } } ?: global.aspect,
                integerScale = row.integerScale ?: global.integerScale,
                shader = row.shader?.let { n -> ShaderMode.entries.firstOrNull { it.name == n } } ?: global.shader,
                cropOverscan = row.cropOverscan ?: global.cropOverscan,
                runAhead = row.runAhead ?: global.runAhead,
                palette = row.palette?.let { n -> NesPalette.entries.firstOrNull { it.name == n } } ?: global.palette,
                cropSides = row.cropSides ?: global.cropSides,
                ntscFilter = row.ntscFilter?.let { n -> NtscFilter.entries.firstOrNull { it.name == n } } ?: global.ntscFilter,
                noSpriteLimit = row.noSpriteLimit ?: global.noSpriteLimit,
                overclock = row.overclock ?: global.overclock,
            ),
            layouts = row.controllerLayout?.let { LayoutPair.decode(it) } ?: this.global.layouts,
            perGame = true,
        )
    }

    /** Saves to the game's own settings if it has them, otherwise to the global defaults. */
    suspend fun save(gameId: Long?, settings: GameSettings) {
        if (gameId != null && settings.perGame) {
            gameSettings.upsert(settings.toEntity(gameId))
        } else {
            global.display = settings.display
            global.layouts = settings.layouts
        }
    }

    /** Turns "custom settings for this game" on (copying the current values) or off. */
    suspend fun setPerGame(gameId: Long, enabled: Boolean, current: GameSettings): GameSettings =
        if (enabled) {
            val s = current.copy(perGame = true)
            gameSettings.upsert(s.toEntity(gameId))
            s
        } else {
            gameSettings.delete(gameId)
            GameSettings(global.display, global.layouts, perGame = false)
        }

    private fun GameSettings.toEntity(gameId: Long) = GameSettingsEntity(
        gameId = gameId,
        aspectMode = display.aspect.name,
        integerScale = display.integerScale,
        shader = display.shader.name,
        controllerLayout = layouts.encode(),
        cropOverscan = display.cropOverscan,
        runAhead = display.runAhead,
        palette = display.palette.name,
        cropSides = display.cropSides,
        ntscFilter = display.ntscFilter.name,
        noSpriteLimit = display.noSpriteLimit,
        overclock = display.overclock,
    )
}
