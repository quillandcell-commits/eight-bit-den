package com.quillandcell.eightbitden.input

import com.quillandcell.eightbitden.rom.NesHeader

/** A connected game controller. [descriptor] is stable across reconnects (mappings use it). */
data class Controller(val deviceId: Int, val descriptor: String, val name: String)

/**
 * The console's region / timing. [coreValue] is FCEUmm's fceumm_region option. Auto lets the
 * core decide from the ROM (its game database, NES 2.0 header, "(E)" style names).
 */
enum class ConsoleRegion(val label: String, val coreValue: String, val pal: Boolean) {
    AUTO("Auto", "Auto", false),
    NTSC("NTSC (60 Hz)", "NTSC", false),
    PAL("PAL (50 Hz)", "PAL", true),
    DENDY("Dendy (50 Hz)", "Dendy", true),
}

/** Light gun in port 2: Auto = on for Zapper games (header or known title), else off. */
enum class ZapperMode(val label: String) { AUTO("Auto"), ON("On"), OFF("Off") }

/**
 * Four-player adapters. [players] = how many controllers the game can have.
 * The NES Four Score puts players 3 and 4 on ports 3 / 4 (libretro gamepads there); the Famicom
 * 4-player adapter goes in the expansion port (FCEUmm port 5, "4-Player Adapter").
 */
enum class Multitap(val label: String, val players: Int) {
    AUTO("Auto", 2),
    NONE("Off", 2),
    FOUR_SCORE("NES Four Score", 4),
    FAMICOM_4P("Famicom 4-player adapter", 4),
}

/**
 * The console set-up for one game: region, Zapper and four-player adapter. Stored per game
 * (keyed by its save name) in GlobalSettings; most games keep the all-Auto default.
 */
data class PortDevices(
    val region: ConsoleRegion = ConsoleRegion.AUTO,
    val zapper: ZapperMode = ZapperMode.AUTO,
    val multitap: Multitap = Multitap.AUTO,
) {
    /** Zapper plugged into port 2 for this game ([title] = file name / display title). */
    fun zapperOn(header: NesHeader?, title: String): Boolean = when (zapper) {
        ZapperMode.ON -> true
        ZapperMode.OFF -> false
        ZapperMode.AUTO -> header?.wantsZapper == true || KnownGames.isZapperGame(title)
    }

    /** The four-player adapter actually used (Auto: header or known title, else none). */
    fun resolvedMultitap(header: NesHeader?, title: String): Multitap = when (multitap) {
        Multitap.AUTO -> if (header?.wantsFourScore == true || KnownGames.isFourScoreGame(title)) Multitap.FOUR_SCORE else Multitap.NONE
        else -> multitap
    }

    /** How many controller players the game can have (2, or 4 with an adapter). */
    fun players(header: NesHeader?, title: String): Int = resolvedMultitap(header, title).players

    fun encode(): String = "nes1,${region.name},${zapper.name},${multitap.name}"

    companion object {
        val DEFAULT = PortDevices()

        fun decode(text: String?): PortDevices {
            val parts = text?.split(',') ?: return DEFAULT
            if (parts.size != 4 || parts[0] != "nes1") return DEFAULT
            return PortDevices(
                region = ConsoleRegion.entries.firstOrNull { it.name == parts[1] } ?: ConsoleRegion.AUTO,
                zapper = ZapperMode.entries.firstOrNull { it.name == parts[2] } ?: ZapperMode.AUTO,
                multitap = Multitap.entries.firstOrNull { it.name == parts[3] } ?: Multitap.AUTO,
            )
        }
    }
}

/**
 * Well-known games that need a peripheral, matched on the title (file names rarely carry an
 * NES 2.0 header that says so). FCEUmm's own database also plugs these in when the port is on
 * Auto; this list is what lets the *app* show the Zapper / four-player UI at the right time.
 */
object KnownGames {
    private val ZAPPER = listOf(
        "duck hunt", "hogan's alley", "hogans alley", "wild gunman", "gumshoe", "freedom force",
        "operation wolf", "to the earth", "shooting range", "barker bill", "mechanized attack",
        "laser invasion", "chiller", "baby boomer", "the adventures of bayou billy", "bayou billy",
        "lone ranger", "space shadow", "crime busters", "trick shooting",
        "duck maze", "the lone ranger", "master shooter", "super russian roulette",
    )
    private val FOUR_SCORE = listOf(
        "bomberman ii", "gauntlet ii", "a nightmare on elm street", "nightmare on elm street",
        "nes play action football", "r.c. pro-am ii", "rc pro-am ii", "roundball", "smash t.v", "smash tv",
        "spot - the video game", "super jeopardy", "super off road", "super spike v'ball",
        "swords and serpents", "harlem globetrotters", "kings of the beach", "magic johnson's fast break",
        "monster truck rally", "nes open tournament golf", "danny sullivan's indy heat", "indy heat",
        "four players' tennis", "top players' tennis", "championship bowling", "goal! two",
        "greg norman's golf power", "ivan 'ironman' stewart's super off road", "m.u.l.e", "mule",
    )

    private fun norm(title: String) = title.lowercase().replace(Regex("\\s*[(\\[][^)\\]]*[)\\]]"), "").replace('_', ' ').trim()

    fun isZapperGame(title: String): Boolean = norm(title).let { t -> ZAPPER.any { t.startsWith(it) || t.contains(it) } }
    fun isFourScoreGame(title: String): Boolean = norm(title).let { t -> FOUR_SCORE.any { t.startsWith(it) } }
}

/**
 * Player (0 = player 1 ... 3 = player 4) for the controller [deviceId]. Controllers are
 * players in connection order; those beyond [players] also play as player 1. One physical pad
 * that Android lists twice (same descriptor) counts once. [swap] swaps players 1 and 2.
 */
fun playerPort(controllers: List<Controller>, deviceId: Int, swap: Boolean, players: Int = 2): Int {
    val pads = controllers.map { it.descriptor }.distinct()
    val descriptor = controllers.firstOrNull { it.deviceId == deviceId }?.descriptor ?: return 0
    val index = pads.indexOf(descriptor)
    if (index < 0 || index >= players) return 0
    if (swap && players >= 2 && pads.size >= 2 && index <= 1) return 1 - index
    return index
}
