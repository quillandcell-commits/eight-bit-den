package com.quillandcell.eightbitden.ui.emulator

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
    var isLandscape by remember { mutableStateOf(true) }
    val proOpen by vm.proSheetOpen.collectAsStateWithLifecycle()
    val aim = remember { TouchAim(vm) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.sessionMessages.collect { snackbar.showSnackbar(it, duration = SnackbarDuration.Short) } }

    ImmersiveMode()

    // The game pauses while any menu/editor is open.
    val overlayOpen = menuOpen || editingLayout || controllerSetup || saveStatesOpen || cheatsOpen || proOpen
    LaunchedEffect(overlayOpen) { vm.setMenuOpen(overlayOpen) }
    LaunchedEffect(Unit) { vm.quickMenuRequests.collect { menuOpen = true } }
    BackHandler {
        when {
            editingLayout -> editingLayout = false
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
                        vm.updateLayouts(running.settings.layouts.with(landscape, edited))
                        editingLayout = false
                    },
                    onCancel = { editingLayout = false },
                    theme = TouchTheme.of(running.prefs.touchTheme),
                    turboRow = running.prefs.turboTouchButtons,
                )
            }

            // Drawn last so they sit above the touch layer and can be tapped.
            if (!editingLayout) {
                QuickActionChips(running, vm, Modifier.align(Alignment.TopStart).windowInsetsPadding(cutout).padding(start = 12.dp, top = 12.dp))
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
            ),
            landscape = isLandscape,
        )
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
private fun QuickActionChips(state: EmulatorState.Running, vm: DenViewModel, modifier: Modifier) {
    val drive = state.fds
    val arcade = state.header?.kind == com.quillandcell.eightbitden.rom.NesHeader.Kind.ARCADE
    if (drive == null && !arcade) return
    androidx.compose.foundation.layout.Row(modifier, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
        if (drive != null) {
            Surface(
                onClick = {
                    vm.fdsAction(
                        if (drive.empty) com.quillandcell.eightbitden.emu.FdsAction.INSERT
                        else com.quillandcell.eightbitden.emu.FdsAction.FLIP,
                    )
                },
                color = Color.Black.copy(alpha = 0.55f),
                shape = RoundedCornerShape(50),
            ) {
                Text(
                    if (drive.empty) "💾 ${drive.sideLabel} · Insert" else "💾 ${drive.sideLabel} · Flip",
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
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
