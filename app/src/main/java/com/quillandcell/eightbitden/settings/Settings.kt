package com.quillandcell.eightbitden.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.quillandcell.eightbitden.data.db.GameSettingsDao
import com.quillandcell.eightbitden.emu.AspectMode
import com.quillandcell.eightbitden.emu.NesPalette
import com.quillandcell.eightbitden.emu.NtscFilter
import com.quillandcell.eightbitden.emu.ShaderMode
import com.quillandcell.eightbitden.input.LayoutPair
import com.quillandcell.eightbitden.input.PortDevices

/**
 * Picture / emulation settings. Each can also be set for one game (see [GlobalSettings.PER_GAME]).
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

/** App preferences. A few (fast-forward speed, auto-resume, touch style, picture size) can also be set per game. */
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
    /** Disk games: run fast while the disk drive is loading (skips most of the waiting). */
    val fdsFastLoad: Boolean = true,
    /** Disk games: put the right disk side in automatically when the game asks for it. */
    val fdsAutoSwitch: Boolean = true,
) {
    fun picture(landscape: Boolean): PicturePlacement = if (landscape) pictureLandscape else picturePortrait
    fun withPicture(landscape: Boolean, p: PicturePlacement): AppPreferences =
        if (landscape) copy(pictureLandscape = p) else copy(picturePortrait = p)
}

/** Everything the emulator screen needs for one game, already resolved. */
data class GameSettings(
    val display: DisplaySettings,
    val layouts: LayoutPair,
    /** True if this game has any setting of its own. */
    val perGame: Boolean,
)

/**
 * SharedPreferences-backed settings. With a [gameId] (see [forGame]) the settings in [PER_GAME]
 * read the game's own value ("g:<gameId>:<key>") when it has one, else the all-games value; and
 * writing a setting updates the game's own value if it has one, else the all-games value.
 * Only [setOwn] gives a game its own value.
 */
class GlobalSettings private constructor(private val prefs: SharedPreferences, val gameId: Long?) {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE), null)

    /** The same settings seen from one game (null = all games). */
    fun forGame(id: Long?): GlobalSettings = if (id == gameId) this else GlobalSettings(prefs, id)

    /** The all-games values (what "Same as all games" shows). */
    val allGames: GlobalSettings get() = forGame(null)

    private fun gameKey(id: Long, key: String) = "g:$id:$key"

    /** The key to read or write [key] under: the game's own one if it has it. */
    private fun rk(key: String): String {
        val id = gameId ?: return key
        if (key !in PER_GAME) return key
        val g = gameKey(id, key)
        return if (prefs.contains(g)) g else key
    }

    fun hasOwn(key: String): Boolean = gameId?.let { prefs.contains(gameKey(it, key)) } ?: false

    /** How many settings this game has just for itself. */
    fun ownCount(): Int = gameId?.let { id -> PER_GAME.count { prefs.contains(gameKey(id, it)) } } ?: 0

    /** Gives this game its own [value] for [key], or (null) makes it follow all games again. */
    fun setOwn(key: String, value: Any?) {
        val id = gameId ?: return
        require(key in PER_GAME) { "$key can't be set per game" }
        val g = gameKey(id, key)
        prefs.edit {
            when (value) {
                null -> remove(g)
                is Boolean -> putBoolean(g, value)
                is Int -> putInt(g, value)
                is Float -> putFloat(g, value)
                is String -> putString(g, value)
                else -> error("Unsupported value for $key")
            }
        }
    }

    /** "Use all-games settings": drops every value this game has just for itself. */
    fun clearOwn() {
        val id = gameId ?: return
        prefs.edit { PER_GAME.forEach { remove(gameKey(id, it)) } }
    }

    /** A game left the library: forget its own settings. */
    fun forgetGame(id: Long) {
        val prefix = "g:$id:"
        val keys = prefs.all.keys.filter { it.startsWith(prefix) }
        if (keys.isNotEmpty()) prefs.edit { keys.forEach { remove(it) } }
    }

    /** Forgets the own settings of every game not in [ids] (games that left the library). */
    fun keepOnlyGames(ids: Set<Long>) {
        val gone = prefs.all.keys.filter { k ->
            k.startsWith("g:") && k.substringAfter("g:").substringBefore(':').toLongOrNull()?.let { it !in ids } == true
        }
        if (gone.isNotEmpty()) prefs.edit { gone.forEach { remove(it) } }
    }

    var display: DisplaySettings
        get() = DisplaySettings(
            aspect = enumOf(prefs.getString(rk("aspect"), null), AspectMode.CRT_4_3),
            integerScale = prefs.getBoolean(rk("integer_scale"), false),
            shader = enumOf(prefs.getString(rk("shader"), null), ShaderMode.SHARP_BILINEAR),
            cropOverscan = prefs.getBoolean(rk("crop_overscan"), true),
            runAhead = prefs.getBoolean(rk("run_ahead"), false),
            palette = enumOf(prefs.getString(rk("palette"), null), NesPalette.NTSC_COMPOSITE),
            cropSides = prefs.getBoolean(rk("crop_sides"), false),
            ntscFilter = enumOf(prefs.getString(rk("ntsc_filter"), null), NtscFilter.OFF),
            noSpriteLimit = prefs.getBoolean(rk("no_sprite_limit"), false),
            overclock = prefs.getBoolean(rk("overclock"), false),
        )
        set(v) = prefs.edit {
            putString(rk("aspect"), v.aspect.name)
            putBoolean(rk("integer_scale"), v.integerScale)
            putString(rk("shader"), v.shader.name)
            putBoolean(rk("crop_overscan"), v.cropOverscan)
            putBoolean(rk("run_ahead"), v.runAhead)
            putString(rk("palette"), v.palette.name)
            putBoolean(rk("crop_sides"), v.cropSides)
            putString(rk("ntsc_filter"), v.ntscFilter.name)
            putBoolean(rk("no_sprite_limit"), v.noSpriteLimit)
            putBoolean(rk("overclock"), v.overclock)
        }

    var app: AppPreferences
        get() = AppPreferences(
            rewindEnabled = prefs.getBoolean("rewind", true),
            fastForwardSpeed = prefs.getInt(rk("ff_speed"), 4).let { if (it == 2) 2 else 4 },
            haptics = prefs.getBoolean("haptics", true),
            diagonalAssist = prefs.getBoolean("diagonal_assist", true),
            touchWithController = prefs.getBoolean("touch_with_controller", false),
            autoSave = prefs.getBoolean("auto_save", true),
            autoResume = prefs.getBoolean(rk("auto_resume"), false),
            toggleShoulders = prefs.getBoolean("toggle_shoulders", false),
            turboButtons = prefs.getInt("turbo_buttons", 0),
            turboPeriod = prefs.getInt("turbo_period", 2).coerceIn(1, 4),
            turboTouchButtons = prefs.getBoolean("turbo_touch_buttons", true),
            touchTheme = prefs.getString(rk("touch_theme"), null) ?: "LAVENDER",
            pictureLandscape = PicturePlacement.decode(prefs.getString(rk("picture_landscape"), null), PicturePlacement.LANDSCAPE_DEFAULT),
            picturePortrait = PicturePlacement.decode(prefs.getString(rk("picture_portrait"), null), PicturePlacement.PORTRAIT_DEFAULT),
            volume = prefs.getInt("volume", 100).coerceIn(0, 100),
            bluetoothAudio = prefs.getBoolean("bluetooth_audio", false),
            consoleSoundFilter = prefs.getBoolean("console_sound_filter", false),
            widescreenTiles = prefs.getInt("widescreen_tiles", 0).coerceIn(0, 12),
            tiltDpad = prefs.getBoolean("tilt_dpad", false),
            fdsFastLoad = prefs.getBoolean("fds_fast_load", true),
            fdsAutoSwitch = prefs.getBoolean("fds_auto_switch", true),
        )
        set(v) = prefs.edit {
            putBoolean("rewind", v.rewindEnabled)
            putInt(rk("ff_speed"), v.fastForwardSpeed)
            putBoolean("haptics", v.haptics)
            putBoolean("diagonal_assist", v.diagonalAssist)
            putBoolean("touch_with_controller", v.touchWithController)
            putBoolean("auto_save", v.autoSave)
            putBoolean(rk("auto_resume"), v.autoResume)
            putBoolean("toggle_shoulders", v.toggleShoulders)
            putInt("turbo_buttons", v.turboButtons)
            putInt("turbo_period", v.turboPeriod)
            putBoolean("turbo_touch_buttons", v.turboTouchButtons)
            putString(rk("touch_theme"), v.touchTheme)
            putString(rk("picture_landscape"), v.pictureLandscape.encode())
            putString(rk("picture_portrait"), v.picturePortrait.encode())
            putInt("volume", v.volume)
            putBoolean("bluetooth_audio", v.bluetoothAudio)
            putBoolean("console_sound_filter", v.consoleSoundFilter)
            putInt("widescreen_tiles", v.widescreenTiles)
            putBoolean("tilt_dpad", v.tiltDpad)
            putBoolean("fds_fast_load", v.fdsFastLoad)
            putBoolean("fds_auto_switch", v.fdsAutoSwitch)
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
        get() = LayoutPair.decode(prefs.getString(rk("touch_layout"), null))
        set(v) = prefs.edit { putString(rk("touch_layout"), v.encode()) }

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

    companion object {
        const val ASPECT = "aspect"
        const val INTEGER_SCALE = "integer_scale"
        const val SHADER = "shader"
        const val CROP_OVERSCAN = "crop_overscan"
        const val CROP_SIDES = "crop_sides"
        const val PALETTE = "palette"
        const val NTSC_FILTER = "ntsc_filter"
        const val NO_SPRITE_LIMIT = "no_sprite_limit"
        const val OVERCLOCK = "overclock"
        const val RUN_AHEAD = "run_ahead"
        const val TOUCH_LAYOUT = "touch_layout"
        const val TOUCH_THEME = "touch_theme"
        const val FF_SPEED = "ff_speed"
        const val AUTO_RESUME = "auto_resume"
        const val PICTURE_LANDSCAPE = "picture_landscape"
        const val PICTURE_PORTRAIT = "picture_portrait"

        /** The settings a game can have its own value for. Everything else is all-games only. */
        val PER_GAME = setOf(
            ASPECT, INTEGER_SCALE, SHADER, CROP_OVERSCAN, CROP_SIDES, PALETTE, NTSC_FILTER,
            NO_SPRITE_LIMIT, OVERCLOCK, RUN_AHEAD, TOUCH_LAYOUT, TOUCH_THEME, FF_SPEED, AUTO_RESUME,
            PICTURE_LANDSCAPE, PICTURE_PORTRAIT,
        )
    }
}

/**
 * Resolves and stores settings for a game: its own value for a setting when it has one, otherwise
 * the all-games value (see [GlobalSettings.forGame]).
 */
class SettingsRepository(val global: GlobalSettings, private val gameSettings: GameSettingsDao) {

    fun scoped(gameId: Long?): GlobalSettings = global.forGame(gameId)

    suspend fun forGame(gameId: Long?): GameSettings {
        migrateLegacy(gameId)
        val s = scoped(gameId)
        return GameSettings(s.display, s.layouts, perGame = s.ownCount() > 0)
    }

    /** Writes each setting to the game's own value if it has one, otherwise to all games. */
    suspend fun save(gameId: Long?, settings: GameSettings) {
        val s = scoped(gameId)
        s.display = settings.display
        s.layouts = settings.layouts
    }

    /**
     * Up to 1.1.0 a game had either all its own picture settings (the game_settings table) or
     * none. Keeps the ones that differ from all games as the game's own values, then drops the row.
     */
    suspend fun migrateLegacy(gameId: Long?) {
        val id = gameId ?: return
        val row = gameSettings.get(id) ?: return
        val g = global.display
        val s = scoped(id)
        fun own(key: String, value: Any?, globalValue: Any) { if (value != null && value != globalValue) s.setOwn(key, value) }
        own(GlobalSettings.ASPECT, row.aspectMode, g.aspect.name)
        own(GlobalSettings.INTEGER_SCALE, row.integerScale, g.integerScale)
        own(GlobalSettings.SHADER, row.shader, g.shader.name)
        own(GlobalSettings.CROP_OVERSCAN, row.cropOverscan, g.cropOverscan)
        own(GlobalSettings.RUN_AHEAD, row.runAhead, g.runAhead)
        own(GlobalSettings.PALETTE, row.palette, g.palette.name)
        own(GlobalSettings.CROP_SIDES, row.cropSides, g.cropSides)
        own(GlobalSettings.NTSC_FILTER, row.ntscFilter, g.ntscFilter.name)
        own(GlobalSettings.NO_SPRITE_LIMIT, row.noSpriteLimit, g.noSpriteLimit)
        own(GlobalSettings.OVERCLOCK, row.overclock, g.overclock)
        own(GlobalSettings.TOUCH_LAYOUT, row.controllerLayout?.let { LayoutPair.decode(it).encode() }, global.layouts.encode())
        gameSettings.delete(id)
    }

    /** Moves every game's old settings over (app start). */
    suspend fun migrateAllLegacy() {
        gameSettings.allIds().forEach { migrateLegacy(it) }
    }
}
