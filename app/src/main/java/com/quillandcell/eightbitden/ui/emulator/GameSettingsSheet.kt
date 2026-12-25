package com.quillandcell.eightbitden.ui.emulator

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.quillandcell.eightbitden.emu.AspectMode
import com.quillandcell.eightbitden.emu.NesPalette
import com.quillandcell.eightbitden.emu.NtscFilter
import com.quillandcell.eightbitden.emu.ShaderMode
import com.quillandcell.eightbitden.settings.GlobalSettings
import com.quillandcell.eightbitden.settings.GlobalSettings.Companion as K

/**
 * "Game settings": the settings one game can have its own value for. Each row shows
 * "This game: X" or "Same as all games: X"; picking "Same as all games" drops the game's value.
 * Changes are stored at once; [onChanged] lets a running game apply them straight away.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameSettingsSheet(
    title: String,
    prefs: GlobalSettings,
    canUseShaderPack: Boolean,
    onChanged: () -> Unit,
    onClose: () -> Unit,
    onUpgrade: () -> Unit,
    /** In a running game: opens the touch layout editor for this game only. Null from the library. */
    onEditLayout: (() -> Unit)? = null,
) {
    var version by remember { mutableIntStateOf(0) }
    var choosing by remember { mutableStateOf<Setting<*>?>(null) }
    val changed = { version++; onChanged() }
    val rows = remember { rows(canUseShaderPack) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scroll = rememberScrollState() // outside key(): keeps the place in the list after a change

    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheetState) {
        key(version) { // re-read every value after a change
        val all = prefs.allGames
        Column(
            Modifier.verticalScroll(scroll).padding(horizontal = 24.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Game settings", style = MaterialTheme.typography.titleLarge)
            Text(
                "$title · changes here apply to this game only",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            var section: String? = null
            rows.forEach { row ->
                if (row.section != section) {
                    section = row.section
                    HorizontalDivider(Modifier.padding(top = 10.dp))
                    Text(row.section, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(vertical = 4.dp))
                }
                SettingRow(row.title, subtitle(prefs.hasOwn(row.key), row.labelOf(prefs), row.labelOf(all))) { choosing = row }
            }
            // Touch layout: a picture, not a value, so it's edited in the layout editor.
            val ownLayout = prefs.hasOwn(K.TOUCH_LAYOUT)
            SettingRow(
                "Touch layout",
                if (ownLayout) "This game: its own layout" else "Same as all games: the all-games layout",
            ) { choosing = LAYOUT_ROW }

            val own = prefs.ownCount()
            if (own > 0) {
                HorizontalDivider(Modifier.padding(top = 10.dp))
                Column(
                    Modifier.fillMaxWidth().clickable { prefs.clearOwn(); changed() }.padding(vertical = 10.dp),
                ) {
                    Text("Use all-games settings", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Clears this game's $own own setting${if (own == 1) "" else "s"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        }
    }

    val row = choosing
    if (row === LAYOUT_ROW) {
        LayoutChoice(
            own = prefs.hasOwn(K.TOUCH_LAYOUT),
            onSameAsAll = { prefs.setOwn(K.TOUCH_LAYOUT, null); changed(); choosing = null },
            onEdit = onEditLayout?.let { edit -> { choosing = null; edit() } },
            onDismiss = { choosing = null },
        )
    } else if (row != null) {
        ChoiceDialog(row, prefs, onUpgrade = { choosing = null; onUpgrade() }, onDone = { choosing = null }, onChanged = changed)
    }
}

private fun subtitle(own: Boolean, mine: String, all: String) = if (own) "This game: $mine" else "Same as all games: $all"

@Composable
private fun SettingRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun <T> ChoiceDialog(row: Setting<T>, prefs: GlobalSettings, onUpgrade: () -> Unit, onDone: () -> Unit, onChanged: () -> Unit) {
    val own = prefs.hasOwn(row.key)
    val current = row.read(prefs)
    val allLabel = row.labelOf(prefs.allGames)
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(row.title) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                ChoiceLine("Same as all games ($allLabel)", selected = !own) {
                    prefs.setOwn(row.key, null); onChanged(); onDone()
                }
                row.options.forEach { v ->
                    val locked = row.locked(v)
                    ChoiceLine(row.label(v) + if (locked) "  (Pro)" else "", selected = own && v == current) {
                        if (locked) onUpgrade() else { prefs.setOwn(row.key, row.own(prefs, v)); onChanged(); onDone() }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text("Close") } },
    )
}

@Composable
private fun LayoutChoice(own: Boolean, onSameAsAll: () -> Unit, onEdit: (() -> Unit)?, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Touch layout") },
        text = {
            Column {
                ChoiceLine("Same as all games", selected = !own, onClick = onSameAsAll)
                if (onEdit != null) {
                    ChoiceLine(if (own) "Edit this game's layout…" else "Make a layout for this game…", selected = own, onClick = onEdit)
                } else {
                    Text(
                        if (own) "This game has its own layout. To change it, open the game, then the menu > Edit touch layout."
                        else "To give this game its own layout, open the game, then the menu > Edit touch layout, and choose This game only.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun ChoiceLine(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = null)
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
    }
}

/** One per-game setting: how to read it, name its values, and store a value as the game's own. */
private class Setting<T>(
    val section: String,
    val key: String,
    val title: String,
    val options: List<T>,
    val label: (T) -> String,
    val read: (GlobalSettings) -> T,
    /** The value stored for the game (in the type its SharedPreferences key uses). */
    val own: (GlobalSettings, T) -> Any,
    val locked: (T) -> Boolean = { false },
) {
    fun labelOf(p: GlobalSettings): String = label(read(p))
}

private val LAYOUT_ROW = Setting<Unit>("", K.TOUCH_LAYOUT, "Touch layout", emptyList(), { "" }, { }, { _, _ -> "" })

private fun onOff(b: Boolean) = if (b) "On" else "Off"

private fun bool(section: String, key: String, title: String, read: (GlobalSettings) -> Boolean) =
    Setting(section, key, title, listOf(true, false), ::onOff, read, { _, v -> v })

private val PRO_SHADERS = setOf(ShaderMode.CRT_SCANLINES, ShaderMode.LCD_GRID)
private val SIZES = (50..100 step 5).toList().reversed()

private fun rows(canUseShaderPack: Boolean): List<Setting<*>> {
    val picture = "Picture"
    val emulation = "Emulation"
    val play = "Controls & play"
    return listOf(
        Setting(picture, K.SHADER, "Screen filter", ShaderMode.entries.toList(), { it.label }, { it.display.shader }, { _, v -> v.name },
            locked = { it in PRO_SHADERS && !canUseShaderPack }),
        Setting(picture, K.ASPECT, "Aspect ratio", AspectMode.entries.toList(), { it.label }, { it.display.aspect }, { _, v -> v.name }),
        bool(picture, K.INTEGER_SCALE, "Integer scaling") { it.display.integerScale },
        Setting(picture, K.PALETTE, "Colour palette", NesPalette.entries.toList(), { it.label }, { it.display.palette }, { _, v -> v.name }),
        Setting(picture, K.NTSC_FILTER, "TV signal filter", NtscFilter.entries.toList(), { it.label }, { it.display.ntscFilter }, { _, v -> v.name },
            locked = { it != NtscFilter.OFF && !canUseShaderPack }),
        bool(picture, K.CROP_OVERSCAN, "Crop overscan top & bottom") { it.display.cropOverscan },
        bool(picture, K.CROP_SIDES, "Crop overscan left & right") { it.display.cropSides },
        Setting(picture, K.PICTURE_LANDSCAPE, "Picture size (sideways)", SIZES, { "$it%" }, { it.app.pictureLandscape.sizePercent },
            { p, v -> p.app.pictureLandscape.copy(sizePercent = v).encode() }),
        Setting(picture, K.PICTURE_PORTRAIT, "Picture size (upright)", SIZES, { "$it%" }, { it.app.picturePortrait.sizePercent },
            { p, v -> p.app.picturePortrait.copy(sizePercent = v).encode() }),
        bool(emulation, K.NO_SPRITE_LIMIT, "Remove sprite limit") { it.display.noSpriteLimit },
        bool(emulation, K.OVERCLOCK, "Overclock CPU") { it.display.overclock },
        bool(emulation, K.RUN_AHEAD, "Run-ahead (1 frame)") { it.display.runAhead },
        Setting(play, K.TOUCH_THEME, "Touch control style", TouchTheme.entries.toList(), { it.label }, { TouchTheme.of(it.app.touchTheme) }, { _, v -> v.name }),
        Setting(play, K.FF_SPEED, "Fast-forward speed", listOf(2, 4), { "${it}x" }, { it.app.fastForwardSpeed }, { _, v -> v }),
        bool(play, K.AUTO_RESUME, "Auto-resume") { it.app.autoResume },
    )
}
