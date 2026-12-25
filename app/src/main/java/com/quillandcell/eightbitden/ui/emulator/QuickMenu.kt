package com.quillandcell.eightbitden.ui.emulator

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.quillandcell.eightbitden.emu.AspectMode
import com.quillandcell.eightbitden.emu.EmulatorState
import com.quillandcell.eightbitden.emu.ShaderMode
import com.quillandcell.eightbitden.input.Controller
import com.quillandcell.eightbitden.input.PadBits
import com.quillandcell.eightbitden.input.ConsoleRegion
import com.quillandcell.eightbitden.input.Multitap
import com.quillandcell.eightbitden.input.ZapperMode
import com.quillandcell.eightbitden.emu.FdsAction
import com.quillandcell.eightbitden.emu.NesPalette
import com.quillandcell.eightbitden.emu.NtscFilter
import com.quillandcell.eightbitden.rom.NesHeader
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.quillandcell.eightbitden.settings.PicturePlacement
import kotlin.math.roundToInt
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Things the Quick Menu can ask for. */
class QuickMenuActions(
    val onResume: () -> Unit,
    val onReset: () -> Unit,
    val onQuit: () -> Unit,
    val onEditLayout: () -> Unit,
    val onControllerSetup: () -> Unit,
    val onSaveStates: () -> Unit,
    val onCheats: () -> Unit,
    val onUseFrameAsCover: () -> Unit,
    /** A locked Pro feature was tapped: show what Pro includes. */
    val onUpgrade: () -> Unit,
    /** Opens the Game settings sheet (settings just for this game). */
    val onGameSettings: () -> Unit,
)

/**
 * Quick Menu (corner ☰ button, Back, or Home / L3+R3 / Select+Start on a controller).
 * The game is paused while it's open.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickMenu(
    state: EmulatorState.Running,
    controllers: List<Controller>,
    vm: com.quillandcell.eightbitden.ui.DenViewModel,
    actions: QuickMenuActions,
    /** Which way the phone is held: picture size/position are kept separately for each. */
    landscape: Boolean,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val d = state.display
    val p = state.prefs

    ModalBottomSheet(onDismissRequest = actions.onResume, sheetState = sheetState) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(state.title, style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = actions.onResume) { Text("Resume") }
                FilledTonalButton(onClick = actions.onReset) { Text("Reset") }
                OutlinedButton(onClick = actions.onQuit) { Text("Quit game") }
            }

            // ------------------------------------------------------------ disk / arcade / Zapper
            state.fds?.let { drive ->
                Section("Disk")
                Text(
                    if (drive.empty) "Drive empty (${drive.sideLabel} is next)" else "${drive.sideLabel} is in the drive",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.fdsAction(FdsAction.FLIP); actions.onResume() }) { Text("Flip disk") }
                    if (drive.empty) {
                        FilledTonalButton(onClick = { vm.fdsAction(FdsAction.INSERT) }) { Text("Insert") }
                        OutlinedButton(onClick = { vm.fdsAction(FdsAction.NEXT_SIDE) }) { Text("Next side") }
                    } else {
                        FilledTonalButton(onClick = { vm.fdsAction(FdsAction.EJECT) }) { Text("Eject") }
                    }
                }
                if (drive.sides > 2) {
                    Text("Put in a side", style = MaterialTheme.typography.bodyLarge)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        drive.allSides.forEach { side ->
                            FilterChip(
                                selected = !drive.empty && drive.selectedSide == side,
                                onClick = { vm.fdsInsertSide(side); actions.onResume() },
                                label = { Text(drive.labelOf(side)) },
                            )
                        }
                    }
                }
                SettingSwitch(
                    "Switch sides automatically",
                    "When the game asks for another side (\"Set side B\"), the right one goes in by itself",
                    p.fdsAutoSwitch,
                ) { on -> vm.updatePrefs { it.copy(fdsAutoSwitch = on) } }
                SettingSwitch(
                    "Fast disk loading",
                    "Skips most of the waiting while the disk loads. Turn off to hear the real loading times.",
                    p.fdsFastLoad,
                ) { on -> vm.updatePrefs { it.copy(fdsFastLoad = on) } }
                Text(
                    "Tap the disk button at the top of the screen to flip between side A and side B; hold it to pick any side. " +
                        "On a controller: L1. Your disk saves are kept separately: the game file itself is never changed.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.header?.kind == NesHeader.Kind.ARCADE) {
                Section("Arcade")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { vm.insertCoin(); actions.onResume() }) { Text("Insert coin") }
                    Text("VS System game: add a credit, then press Start. On a controller: R1.", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (state.saveName != null) {
                SettingSwitch(
                    "Zapper (light gun)",
                    if (state.zapper) "On: touch the picture to aim and shoot. Touch outside the picture to shoot off-screen."
                    else "For Duck Hunt, Hogan's Alley, Wild Gunman and other light-gun games",
                    state.zapper,
                ) { on -> vm.setPortDevices(state.ports.copy(zapper = if (on) ZapperMode.ON else ZapperMode.OFF)) }
            }

            // ------------------------------------------------------------ saves & cheats
            if (state.saveName != null) {
                Section("Saves")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = actions.onSaveStates) { Text("Save states") }
                    if (state.gameId != null) {
                        FilledTonalButton(onClick = if (state.canUseCheats) actions.onCheats else actions.onUpgrade) {
                            Text(if (state.canUseCheats) "Cheats" else "Cheats (Pro)")
                        }
                    }
                }
                if (state.gameId != null) {
                    OutlinedButton(onClick = actions.onUseFrameAsCover) { Text("Use this picture as the game's cover") }
                }
                SettingSwitch(
                    "Auto-save when leaving",
                    "Keeps your exact spot (auto-save slot) whenever you quit or switch apps",
                    p.autoSave,
                ) { on -> vm.updatePrefs { it.copy(autoSave = on) } }
                SettingSwitch(
                    "Auto-resume",
                    "Start games from the auto-save instead of the title screen",
                    p.autoResume,
                ) { on -> vm.updatePrefs { it.copy(autoResume = on) } }
            }

            // ------------------------------------------------------------ play
            Section("Play")
            if (!state.canFastForward || !state.canRewind) {
                OutlinedButton(onClick = actions.onUpgrade) { Text("Rewind & fast-forward (Pro)") }
            }
            if (state.canFastForward) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Fast-forward speed", modifier = Modifier.weight(1f))
                    listOf(2, 4).forEach { speed ->
                        FilterChip(
                            selected = p.fastForwardSpeed == speed,
                            onClick = { vm.updatePrefs { it.copy(fastForwardSpeed = speed) } },
                            label = { Text("${speed}x") },
                        )
                    }
                }
            }
            if (state.canRewind) {
                SettingSwitch(
                    "Rewind",
                    "Hold ⏪ (or L2) to go back in time. Your in-game saves are never rewound.",
                    p.rewindEnabled,
                ) { on -> vm.updatePrefs { it.copy(rewindEnabled = on) } }
            }

            // ------------------------------------------------------------ picture
            Section("Picture")
            ShaderMode.entries.forEach { mode ->
                val locked = mode in setOf(ShaderMode.CRT_SCANLINES, ShaderMode.LCD_GRID) && !state.canUseShaderPack
                Row(
                    Modifier.fillMaxWidth()
                        .selectable(
                            selected = d.shader == mode,
                            onClick = { if (locked) actions.onUpgrade() else vm.updateDisplay { it.copy(shader = mode) } },
                        )
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = d.shader == mode, onClick = null, enabled = !locked)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(mode.label + if (locked) "  (Pro)" else "", style = MaterialTheme.typography.bodyLarge)
                        Text(mode.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AspectMode.entries.forEach { mode ->
                    FilterChip(selected = d.aspect == mode, onClick = { vm.updateDisplay { it.copy(aspect = mode) } }, label = { Text(mode.label) })
                }
            }
            if (d.aspect == AspectMode.STRETCH) {
                Text(
                    "Fills the whole screen in landscape. Pixels get stretched, so circles look a little wide.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SettingSwitch(
                "Integer scaling",
                if (d.aspect == AspectMode.STRETCH) "Not used with Stretch to fill" else "Every console pixel the same size (may leave black borders)",
                d.integerScale,
            ) { on ->
                vm.updateDisplay { it.copy(integerScale = on) }
            }
            val placement = p.picture(landscape)
            val where = if (landscape) "landscape" else "portrait"
            Text("Picture size ($where): ${placement.sizePercent}%", style = MaterialTheme.typography.bodyLarge)
            Slider(
                value = placement.sizePercent.toFloat(),
                onValueChange = { v ->
                    val size = (v / 5f).roundToInt() * 5
                    vm.updatePrefs { it.withPicture(landscape, it.picture(landscape).copy(sizePercent = size.coerceIn(50, 100))) }
                },
                valueRange = 50f..100f,
                steps = 9,
            )
            Text("Picture position ($where)", style = MaterialTheme.typography.bodyLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Top", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = placement.position,
                    onValueChange = { v -> vm.updatePrefs { it.withPicture(landscape, it.picture(landscape).copy(position = v)) } },
                    valueRange = 0f..1f,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Text("Bottom", style = MaterialTheme.typography.bodySmall)
            }
            Text(
                "Moves the picture up or down when it doesn't fill the screen. Handy with clip-on controllers and foldables.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val defaults = if (landscape) PicturePlacement.LANDSCAPE_DEFAULT else PicturePlacement.PORTRAIT_DEFAULT
            if (placement != defaults) {
                TextButton(onClick = { vm.updatePrefs { it.withPicture(landscape, defaults) } }) { Text("Reset size and position") }
            }
            Text("Colour palette", style = MaterialTheme.typography.bodyLarge)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NesPalette.entries.forEach { pal ->
                    FilterChip(selected = d.palette == pal, onClick = { vm.updateDisplay { it.copy(palette = pal) } }, label = { Text(pal.label) })
                }
            }
            Text(d.palette.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (d.palette == NesPalette.CUSTOM) {
                val customName by vm.customPaletteName.collectAsStateWithLifecycle()
                val pickPalette = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.importPalette(it) } }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { pickPalette.launch(arrayOf("*/*")) }) { Text("Choose .pal file") }
                    Text(customName ?: "No palette file yet (showing grey until you pick one)", style = MaterialTheme.typography.bodySmall)
                }
            }
            SettingSwitch(
                "Crop overscan top & bottom",
                "Hides the 8 lines at the top and bottom that TVs never showed (and many games fill with garbage)",
                d.cropOverscan,
            ) { on -> vm.updateDisplay { it.copy(cropOverscan = on) } }
            SettingSwitch(
                "Crop overscan left & right",
                "Hides 8 pixels at each side: no more flickering, garbled edges when games like Super Mario Bros. 3 scroll",
                d.cropSides,
            ) { on -> vm.updateDisplay { it.copy(cropSides = on) } }
            Text("TV signal filter" + if (state.canUseShaderPack) "" else "  (Pro)", style = MaterialTheme.typography.bodyLarge)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NtscFilter.entries.forEach { f ->
                    FilterChip(
                        selected = d.ntscFilter == f,
                        onClick = { if (f != NtscFilter.OFF && !state.canUseShaderPack) actions.onUpgrade() else vm.updateDisplay { it.copy(ntscFilter = f) } },
                        label = { Text(f.label) },
                    )
                }
            }
            Text(
                "Recreates the colour bleed and softness of a real TV cable (Blargg's NTSC filter). Pairs well with Sharp bilinear.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // ------------------------------------------------------------ hardware
            Section("Hardware enhancements")
            SettingSwitch(
                "Remove sprite limit",
                "The NES shows only 8 sprites per line, so busy scenes flicker. This removes the limit (a few games use it for effects).",
                d.noSpriteLimit,
            ) { on -> vm.updateDisplay { it.copy(noSpriteLimit = on) } }
            SettingSwitch(
                "Overclock CPU",
                "Less slowdown in busy scenes (Mega Man, Gradius, Kirby). Rarely, a game runs too fast or glitches: turn it off then.",
                d.overclock,
            ) { on -> vm.updateDisplay { it.copy(overclock = on) } }

            // ------------------------------------------------------------ sound
            Section("Sound")
            Text("Game volume: ${p.volume}%", style = MaterialTheme.typography.bodyLarge)
            Slider(
                value = p.volume.toFloat(),
                onValueChange = { v -> vm.updatePrefs { it.copy(volume = v.roundToInt().coerceIn(0, 100)) } },
                valueRange = 0f..100f,
            )
            SettingSwitch(
                "Bluetooth headphones",
                "Buffers a little more sound so wireless audio doesn't crackle or skip. Adds a few hundredths of a second of delay.",
                p.bluetoothAudio,
            ) { on -> vm.updatePrefs { it.copy(bluetoothAudio = on) } }
            SettingSwitch(
                "RF filter",
                "The softer, muffled sound of a console on an antenna (RF) connection. Off = crisp, like an AV cable.",
                p.consoleSoundFilter,
            ) { on -> vm.updatePrefs { it.copy(consoleSoundFilter = on) } }

            // ------------------------------------------------------------ controls
            Section("Controls")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = actions.onEditLayout) { Text("Edit touch layout") }
                FilledTonalButton(onClick = actions.onControllerSetup) { Text("Controller buttons") }
            }
            if (state.gameId != null) {
                val own = vm.gamePrefs.ownCount()
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = actions.onGameSettings).padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Game settings", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            if (own > 0) "$own setting${if (own == 1) "" else "s"} just for this game"
                            else "Picture, speed and touch controls just for ${state.title}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            SettingSwitch(
                "Touch controls with a controller",
                if (controllers.isEmpty()) "No controller connected" else "Connected: ${controllers.joinToString { it.name }}",
                p.touchWithController,
            ) { on -> vm.updatePrefs { it.copy(touchWithController = on) } }
            SettingSwitch(
                "Tilt to steer",
                "Tilt the phone to press the D-pad. Hold it the way you like when you turn this on or open a game: that's level.",
                p.tiltDpad,
            ) { on -> vm.updatePrefs { it.copy(tiltDpad = on) } }
            SettingSwitch("Diagonal assist", "Makes D-pad diagonals easier to hit", p.diagonalAssist) { on ->
                vm.updatePrefs { it.copy(diagonalAssist = on) }
            }
            SettingSwitch(
                "Turbo A / Turbo B buttons",
                "Adds two auto-fire buttons above B and A on the touch controls (controllers: X and Y)",
                p.turboTouchButtons,
            ) { on -> vm.updatePrefs { it.copy(turboTouchButtons = on) } }
            Text("Turbo speed", style = MaterialTheme.typography.bodyLarge)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TURBO_SPEEDS.forEach { (label, period) ->
                    FilterChip(selected = p.turboPeriod == period, onClick = { vm.updatePrefs { it.copy(turboPeriod = period) } }, label = { Text(label) })
                }
            }
            Text("Make the normal buttons auto-fire too", style = MaterialTheme.typography.bodyLarge)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TURBO_BUTTONS.forEach { (label, bit) ->
                    val on = p.turboButtons and bit != 0
                    FilterChip(
                        selected = on,
                        onClick = { vm.updatePrefs { it.copy(turboButtons = it.turboButtons xor bit) } },
                        label = { Text(label) },
                    )
                }
            }
            Text("Touch control style", style = MaterialTheme.typography.bodyLarge)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TouchTheme.entries.forEach { t ->
                    FilterChip(
                        selected = TouchTheme.of(p.touchTheme) == t,
                        onClick = { vm.updatePrefs { it.copy(touchTheme = t.name) } },
                        label = { Text(t.label) },
                    )
                }
            }
            val pads = controllers.distinctBy { it.descriptor }
            if (pads.size >= 2) {
                val swap by vm.swapPlayers.collectAsStateWithLifecycle()
                val (p1, p2) = if (swap) pads[1] to pads[0] else pads[0] to pads[1]
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Player 1: ${p1.name}", style = MaterialTheme.typography.bodyLarge)
                        Text("Player 2: ${p2.name}", style = MaterialTheme.typography.bodyLarge)
                    }
                    OutlinedButton(onClick = { vm.setSwapPlayers(!swap) }) { Text("Swap") }
                }
            }
            if (controllers.isNotEmpty()) {
                Text(
                    "Controller (default buttons): bottom = B, right = A, left / top = Turbo B / Turbo A. L1 flips a disk, R1 adds a coin. " +
                        "Hold R3 ½ s to quick save to slot 1, L3 to load it. L2 rewinds, R2 fast-forwards. Select + Start (1 s) opens this menu. " +
                        "Change any of these under Controller buttons.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SettingSwitch("Vibration", "A light tick when you press a touch button", p.haptics) { on ->
                vm.updatePrefs { it.copy(haptics = on) }
            }

            // ------------------------------------------------------------ this game's console
            if (state.saveName != null) {
                Section("Console (this game)")
                Text(
                    "Now running: ${if (state.fiftyHz) "50 Hz (PAL / Dendy)" else "60 Hz (NTSC)"} console" +
                        (if (state.multitap.players > 2) ", ${state.multitap.label} (4 players)" else "") +
                        (if (state.zapper) ", Zapper in port 2" else "") + ".",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OptionRow("Region", ConsoleRegion.entries, state.ports.region, { it.label }) { v -> vm.setPortDevices(state.ports.copy(region = v)) }
                Text(
                    "Auto follows the game. European releases run at 50 Hz (PAL); Dendy is the Russian clone's timing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OptionRow("Zapper", ZapperMode.entries, state.ports.zapper, { it.label }) { v -> vm.setPortDevices(state.ports.copy(zapper = v)) }
                OptionRow("Four-player adapter", Multitap.entries, state.ports.multitap, { it.label }) { v -> vm.setPortDevices(state.ports.copy(multitap = v)) }
                Text(
                    "For 3-4 player games (Bomberman II, Gauntlet II, Super Spike V'Ball...): Four Score for NES releases, " +
                        "the 4-player adapter for Famicom ones. Connect a controller per player.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // ------------------------------------------------------------ advanced
            Section("Advanced")
            SettingSwitch(
                "Run-ahead (1 frame)",
                "Cuts one frame of input lag. Uses about twice the battery and CPU.",
                d.runAhead,
            ) { on -> vm.updateDisplay { it.copy(runAhead = on) } }
        }
    }
}

@Composable
private fun <T> OptionRow(label: String, options: List<T>, selected: T, name: (T) -> String, onPick: (T) -> Unit) {
    Text(label, style = MaterialTheme.typography.bodyLarge)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { d -> FilterChip(selected = d == selected, onClick = { onPick(d) }, label = { Text(name(d)) }) }
    }
}

private val TURBO_BUTTONS = listOf("A" to PadBits.A, "B" to PadBits.B)

private val TURBO_SPEEDS = listOf("30 / s" to 1, "15 / s" to 2, "10 / s" to 3, "7.5 / s" to 4)

@Composable
private fun Section(title: String) {
    HorizontalDivider(Modifier.padding(top = 6.dp))
    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
internal fun SettingSwitch(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
