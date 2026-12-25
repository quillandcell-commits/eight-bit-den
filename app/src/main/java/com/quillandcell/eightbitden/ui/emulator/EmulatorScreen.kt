package com.quillandcell.eightbitden.ui.emulator

import com.quillandcell.eightbitden.settings.GlobalSettings
import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quillandcell.eightbitden.emu.EmulatorState
import com.quillandcell.eightbitden.emu.EmulatorSurfaceView
import com.quillandcell.eightbitden.input.ControlId
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import com.quillandcell.eightbitden.input.TouchState
import com.quillandcell.eightbitden.ui.DenViewModel
import kotlinx.coroutines.delay

/**
 * Immersive game screen: full-screen picture, NES touch controls drawn over it, and a corner
 * ☰ button (or Back, or a controller hotkey) for the Quick Menu. No permanent toolbar.
 */
@Composable
fun EmulatorScreen(state: EmulatorState, vm: DenViewModel) {
    val running = state as? EmulatorState.Running
    val controllers by vm.controllers.collectAsStateWithLifecycle()
    var menuOpen by remember { mutableStateOf(false) }
    var editingLayout by remember { mutableStateOf(false) }
    var controllerSetup by remember { mutableStateOf(false) }
    var saveStatesOpen by remember { mutableStateOf(false) }
    var cheatsOpen by remember { mutableStateOf(false) }
    var sidePickerOpen by remember { mutableStateOf(false) }
    var gameSettingsOpen by remember { mutableStateOf(false) }
    // Layout editor opened from Game settings: saves just for this game without asking.
    var layoutForGame by remember { mutableStateOf(false) }
    // A new touch layout waiting for "This game only" / "All games".
    var pendingLayout by remember { mutableStateOf<com.quillandcell.eightbitden.input.LayoutPair?>(null) }
    var isLandscape by remember { mutableStateOf(true) }
    val proOpen by vm.proSheetOpen.collectAsStateWithLifecycle()
    val aim = remember { TouchAim(vm) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.sessionMessages.collect { snackbar.showSnackbar(it, duration = SnackbarDuration.Short) } }

    ImmersiveMode()

    // The game pauses while any menu/editor is open.
    val overlayOpen = menuOpen || editingLayout || controllerSetup || saveStatesOpen || cheatsOpen || proOpen ||
        gameSettingsOpen || pendingLayout != null || sidePickerOpen
    LaunchedEffect(overlayOpen) { vm.setMenuOpen(overlayOpen) }
    LaunchedEffect(Unit) { vm.quickMenuRequests.collect { menuOpen = true } }
    BackHandler {
        when {
            editingLayout -> editingLayout = false
            pendingLayout != null -> pendingLayout = null
            sidePickerOpen -> sidePickerOpen = false
            gameSettingsOpen -> gameSettingsOpen = false
            controllerSetup -> controllerSetup = false
            saveStatesOpen -> saveStatesOpen = false
            cheatsOpen -> cheatsOpen = false
            else -> menuOpen = !menuOpen
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (running == null) {
            CircularProgressIndicator(Modifier.align(Alignment.Center))
            return@Box
        }

        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Zapper games: touching the picture aims and fires (Quick Menu > Zapper turns it on/off).
            aim.mode = if (running.zapper) AimMode.ZAPPER else AimMode.NONE
            val landscape = maxWidth > maxHeight
            val layout = running.settings.layouts.forOrientation(landscape)
            val controllerConnected = controllers.isNotEmpty()
            // A Bluetooth/USB controller hides the touch controls (Quick Menu can keep them on).
            val touchVisible = !controllerConnected || running.prefs.touchWithController

            // The picture fills the screen's view; the renderer sizes and places it inside (aspect,
            // integer scaling, and the size/position the player picked for this orientation).
            // Defaults: portrait across the top, controls below; landscape centred, full height.
            val cutout = WindowInsets.displayCutout
            val trackView = Modifier.onGloballyPositioned { aim.gameViewOrigin = it.positionInRoot() }
            LaunchedEffect(landscape) { isLandscape = landscape; vm.setPictureOrientation(landscape) }
            if (landscape) {
                GameView(Modifier.fillMaxSize().windowInsetsPadding(cutout).then(trackView))
            } else {
                GameView(
                    Modifier
                        .windowInsetsPadding(cutout.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                        .fillMaxSize()
                        .then(trackView),
                )
            }

            StatusBadge(running, vm, Modifier.align(Alignment.TopCenter).windowInsetsPadding(cutout).padding(top = 12.dp))

            // Tilt to steer: only with touch controls, and paused while a menu is open.
            TiltDpadEffect(enabled = running.prefs.tiltDpad && touchVisible && !running.paused, onMask = vm::setTiltMask)

            if (!editingLayout) {
                val visible = when {
                    touchVisible -> buildSet {
                        addAll(ControlId.entries)
                        if (!running.canRewind || !running.prefs.rewindEnabled) remove(ControlId.REWIND)
                        if (!running.canFastForward) remove(ControlId.FAST_FORWARD)
                    }
                    else -> setOf(ControlId.MENU) // controller in use: only the menu button stays
                }
                TouchOverlay(
                    layout = layout,
                    visible = visible,
                    diagonalAssist = running.prefs.diagonalAssist,
                    turboRow = running.prefs.turboTouchButtons,
                    haptics = running.prefs.haptics,
                    fastForwardOn = running.speed > 1,
                    rewinding = running.rewinding,
                    onTouch = vm::onTouch,
                    onMenu = { menuOpen = true },
                    onFastForward = vm::toggleFastForward,
                    modifier = Modifier.windowInsetsPadding(cutout),
                    aim = aim.takeIf { it.mode != AimMode.NONE },
                    theme = TouchTheme.of(running.prefs.touchTheme),
                )
                // Landscape: along the top of the picture. Portrait: in the gap under the picture.
                AimButtons(
                    aim,
                    if (landscape) {
                        Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = 56.dp)
                    } else {
                        Modifier.align(Alignment.Center)
                    },
                )
            } else {
                LayoutEditor(
                    initial = layout,
                    landscape = landscape,
                    onSave = { edited ->
                        val layouts = running.settings.layouts.with(landscape, edited)
                        // Asks only when the game doesn't already have its own layout.
                        when {
                            running.gameId == null -> vm.saveLayouts(layouts, thisGameOnly = false)
                            layoutForGame || vm.gamePrefs.hasOwn(GlobalSettings.TOUCH_LAYOUT) -> vm.saveLayouts(layouts, thisGameOnly = true)
                            else -> pendingLayout = layouts
                        }
                        editingLayout = false
                        layoutForGame = false
                    },
                    onCancel = { editingLayout = false; layoutForGame = false },
                    theme = TouchTheme.of(running.prefs.touchTheme),
                    turboRow = running.prefs.turboTouchButtons,
                )
            }

            // Drawn last so they sit above the touch layer and can be tapped.
            // Hidden while rewinding: the "⏪ Rewinding" label sits at the top centre then.
            if (!editingLayout && !running.rewinding) {
                QuickActionChips(
                    running, vm, Modifier.align(Alignment.TopStart).windowInsetsPadding(cutout).padding(start = 12.dp, top = 12.dp),
                    onChooseSide = { sidePickerOpen = true },
                )
            }
            if (running.resumedFromAutoSave) {
                ResumeNotice(vm, Modifier.align(Alignment.Center))
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.Center))
        }
    }

    LaunchedEffect(overlayOpen) {
        if (overlayOpen) { vm.onTouch(TouchState()); aim.reset() } // nothing stays pressed under a menu
    }
    if (menuOpen && running != null) {
        QuickMenu(
            state = running,
            controllers = controllers,
            vm = vm,
            actions = QuickMenuActions(
                onResume = { menuOpen = false },
                onReset = { vm.reset(); menuOpen = false },
                onQuit = { menuOpen = false; vm.closeGame() },
                onEditLayout = { menuOpen = false; editingLayout = true },
                onControllerSetup = { menuOpen = false; controllerSetup = true },
                onSaveStates = { menuOpen = false; saveStatesOpen = true },
                onCheats = { menuOpen = false; cheatsOpen = true },
                onUseFrameAsCover = { vm.useCurrentFrameAsCover() },
                onUpgrade = { menuOpen = false; vm.openPro() },
                onGameSettings = { menuOpen = false; gameSettingsOpen = true },
            ),
            landscape = isLandscape,
        )
    }
    if (gameSettingsOpen && running != null) {
        GameSettingsSheet(
            title = running.title,
            prefs = vm.gamePrefs,
            canUseShaderPack = running.canUseShaderPack,
            onChanged = { vm.reloadSettings() },
            onClose = { gameSettingsOpen = false }, // closing resumes play
            onUpgrade = { gameSettingsOpen = false; vm.openPro() },
            onEditLayout = { gameSettingsOpen = false; layoutForGame = true; editingLayout = true },
        )
    }
    pendingLayout?.let { layouts ->
        if (running != null) {
            LayoutScopeDialog(
                gameTitle = running.title,
                onPick = { thisGameOnly -> vm.saveLayouts(layouts, thisGameOnly); pendingLayout = null },
                onDismiss = { pendingLayout = null },
            )
        }
    }
    val pickerDrive = running?.fds
    if (sidePickerOpen && pickerDrive != null) {
        DiskSidePicker(pickerDrive, onPick = { side -> vm.fdsInsertSide(side); sidePickerOpen = false }, onDismiss = { sidePickerOpen = false })
    }
    if (controllerSetup) {
        ControllerSetup(controllers, vm, onClose = { controllerSetup = false })
    }
    if (saveStatesOpen && running != null) {
        SaveStatesSheet(running, vm, onClose = { saveStatesOpen = false }, onUpgrade = { saveStatesOpen = false; vm.openPro() })
    }
    val cheatGameId = running?.gameId
    if (cheatsOpen && cheatGameId != null) {
        CheatsSheet(cheatGameId, vm, onClose = { cheatsOpen = false })
    }
}

@Composable
private fun GameView(modifier: Modifier) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var view by remember { mutableStateOf<EmulatorSurfaceView?>(null) }

    // The GL view follows the activity. (Pausing the game itself for the background is done by
    // MainActivity, so it also covers a game that is still loading.)
    DisposableEffect(lifecycleOwner, view) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> view?.onPause()
                Lifecycle.Event.ON_RESUME -> view?.onResume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    AndroidView(factory = { ctx -> EmulatorSurfaceView(ctx).also { view = it } }, modifier = modifier)
}

/** "⏪ Rewinding · 12.4 s", "⏩ 4x" or "Paused". */
@Composable
private fun StatusBadge(state: EmulatorState.Running, vm: DenViewModel, modifier: Modifier) {
    var seconds by remember { mutableDoubleStateOf(0.0) }
    LaunchedEffect(state.rewinding) {
        while (state.rewinding) {
            seconds = vm.rewindSeconds()
            delay(150)
        }
    }
    val text = when {
        state.rewinding -> if (seconds > 0.05) "⏪ Rewinding · %.1f s".format(seconds) else "⏪ Oldest moment reached"
        state.speed > 1 -> "⏩ ${state.speed}x"
        else -> null
    } ?: return
    Surface(color = Color.Black.copy(alpha = 0.6f), shape = RoundedCornerShape(50), modifier = modifier) {
        Text(text, color = Color.White, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
    }
}

/** "💾 Disk 1 side A · Flip" for disk games and "🪙 Insert coin" for VS arcade games. */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun QuickActionChips(state: EmulatorState.Running, vm: DenViewModel, modifier: Modifier, onChooseSide: () -> Unit) {
    val drive = state.fds
    val arcade = state.header?.kind == com.quillandcell.eightbitden.rom.NesHeader.Kind.ARCADE
    if (drive == null && !arcade) return
    androidx.compose.foundation.layout.Row(modifier, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
        if (drive != null) {
            // Tap: flip A <-> B (or insert when the drive is empty). Hold: pick any side.
            val label = when {
                drive.empty -> "💾 Insert disk"
                drive.loading && state.prefs.fdsFastLoad -> "💾 ${drive.shortLabel} · Loading fast…"
                drive.loading -> "💾 ${drive.shortLabel} · Loading…"
                drive.sides > 1 -> "💾 ${drive.shortLabel} · Flip ⇄"
                else -> "💾 ${drive.shortLabel}"
            }
            Text(
                label,
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .combinedClickable(
                        onClickLabel = if (drive.empty) "Insert disk" else "Flip disk",
                        onLongClickLabel = "Choose disk side",
                        onClick = {
                            vm.fdsAction(
                                if (drive.empty) com.quillandcell.eightbitden.emu.FdsAction.INSERT
                                else com.quillandcell.eightbitden.emu.FdsAction.FLIP,
                            )
                        },
                        onLongClick = { if (drive.sides > 1) onChooseSide() },
                    )
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
        if (arcade) {
            Surface(onClick = { vm.insertCoin() }, color = Color.Black.copy(alpha = 0.55f), shape = RoundedCornerShape(50)) {
                Text("🪙 Insert coin", color = Color.White, style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
            }
        }
    }
}

/** Hides the status and navigation bars while playing; a swipe from the edge shows them briefly. */
@Composable
private fun ImmersiveMode() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

/** After an auto-resume: "Resumed where you left off · Start fresh". Goes away on its own. */
@Composable
private fun ResumeNotice(vm: DenViewModel, modifier: Modifier) {
    LaunchedEffect(Unit) {
        delay(8000)
        vm.dismissResumeNotice()
    }
    Surface(color = Color.Black.copy(alpha = 0.75f), shape = RoundedCornerShape(16.dp), modifier = modifier.padding(horizontal = 16.dp, vertical = 24.dp)) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Resumed where you left off",
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f, fill = false).padding(end = 4.dp),
            )
            TextButton(onClick = { vm.startFresh() }) { Text("Start fresh", maxLines = 1, softWrap = false) }
            TextButton(onClick = { vm.dismissResumeNotice() }) { Text("OK", maxLines = 1, softWrap = false) }
        }
    }
}

/** "This game only" or "All games" for a setting the game doesn't have its own value for yet. */
@Composable
private fun LayoutScopeDialog(gameTitle: String, onPick: (thisGameOnly: Boolean) -> Unit, onDismiss: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Use this touch layout for…") },
        text = {
            androidx.compose.foundation.layout.Column {
                ScopeChoice("This game only", gameTitle) { onPick(true) }
                ScopeChoice("All games", "Every game without its own layout") { onPick(false) }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ScopeChoice(title: String, subtitle: String, onClick: () -> Unit) {
    androidx.compose.foundation.layout.Column(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
    ) {
        Text(title, style = androidx.compose.material3.MaterialTheme.typography.bodyLarge)
        Text(
            subtitle,
            style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** "Which side goes in?" for disk games (hold the disk button). */
@Composable
private fun DiskSidePicker(drive: com.quillandcell.eightbitden.emu.FdsDrive, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Put in a disk side") },
        text = {
            androidx.compose.foundation.layout.Column(
                Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()),
            ) {
                drive.allSides.forEach { side ->
                    val current = !drive.empty && drive.selectedSide == side
                    androidx.compose.foundation.layout.Row(
                        Modifier.fillMaxWidth().clickable { onPick(side) }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.RadioButton(selected = current, onClick = null)
                        Text(
                            drive.labelOf(side) + if (current) "  (in the drive)" else "",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
