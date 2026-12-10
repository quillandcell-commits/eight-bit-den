# 8-Bit Den — Test Report & Critique

- **Device:** OPPO / OnePlus `CPH2749` (physical USB over `adb`, `1272×2772`)
- **Android Version:** Android 17
- **Date:** December 10, 2026
- **Build Flavors Tested:** `paidDebug`, `freemiumDebug`, plus full release APKs & `bundlePaidRelease` via `run.bat`
- **Native C/C++ Changes:** **None** (no files under `app/src/main/cpp` or `core-fceumm` were modified; all fixes are Kotlin/Compose and Android instrumented tests).

---

## 1. Test Results Summary

### Automated Tests & Builds

| Test / Check | Status | Notes |
|---|---|---|
| `:app:testFreemiumDebugUnitTest` | ✅ **PASS** | 89 unit tests passed (0 failures) |
| `:app:testPaidDebugUnitTest` | ✅ **PASS** | 89 unit tests passed (0 failures) |
| `:app:connectedPaidDebugAndroidTest` | 🔧 **FIXED → PASS** | Initially 4/12 failed due to Mega Drive leftovers in `BootTestRomTest` & `RomImporterTest`; fixed and all 12/12 pass on `CPH2749` (incl. Room `1→2→3` migrations, 256×224 video, 48 kHz audio, battery save, rewind budget, shaders, save states, PAR cheats) |
| `:app:connectedFreemiumDebugAndroidTest` | ✅ **PASS** | All 12/12 pass on `CPH2749` |
| Full build (`run.bat` → debug + release APKs + `bundlePaidRelease`) | ✅ **PASS** | `run.status` = `DONE 0` |

### Hands-On Smoke Tests (`HANDOFF.md` Checklist #1–#16)

| # | Smoke Test | Status | Notes |
|---|---|---|---|
| 1 | **Launch, Home, ⚙ Settings, BIOS dialog, Licenses** | 🔧 **FIXED → PASS** | Icon, greeting, Settings dropdown, Disk System BIOS dialog, and full GPLv2 + GPLv3 texts all render and open cleanly. Fixed clipped Home screen tile titles (`"My li..."`, `"Add g..."`, `"ROM ..."`, `"Save ..."`) — see Bug #5 & `docs/test-shots/`. |
| 2 | **Built-in Den Test Pattern** | ✅ **PASS** | Blue checkered pattern scrolls smoothly; holding `B` turns backdrop red; `TB`/`TA` visible and responsive; `4x` fast-forward and `71.4 s` instant rewind verified with status badges. |
| 3 | **Library (SAF folder scan, title cleaning, search, favorites)** | ⏭️ **SKIPPED** | Needs user ROM folder (title cleaning / scanner logic verified by JVM unit tests). |
| 4 | **SMB3 / Kirby / Mega Man 2 (B↔A roll, Turbo, Sprite Limit, Overclock, Crop L/R)** | ⚠️ **PARTIAL** | All Quick Menu toggles (`Remove sprite limit`, `Overclock CPU`, `Crop overscan top & bottom`, `Crop overscan left & right`, `Turbo A/B` row, `30/15/10/7.5 / s` speed chips) verified in UI; gameplay impact on commercial games skipped (needs user ROMs). |
| 5 | **Palettes (all 13, Monochrome, Custom `.pal`)** | 🔧 **FIXED → PASS** | All 13 palette chips present; Monochrome visually verified turning Test Pattern greyscale. Found & fixed mid-game `Monochrome ↔ Custom` `.pal` reload bug while paused (Bug #2) and stale/opaque custom filename in Quick Menu (Bug #3). |
| 6 | **Picture (Aspect, Integer scaling, CRT/LCD, NTSC, Portrait/Landscape, Layout Editor)** | ✅ **PASS** | CRT scanlines verified visually; mid-game rotation to landscape works with zero crash/restart; Layout Editor opens cleanly with draggable boxes and Size/Visibility sliders. Minor landscape `TB`/`B` overlap noted in `docs/test-shots/02_landscape_overlap.png`. |
| 7 | **Saves (`.sav` export/import, save states, thumbnails, auto-resume, rewind save-guard)** | ⚠️ **PARTIAL** | Native/instrumented tests verified atomic `.srm` save, save-state capture/load + thumbnail dimensions, and rewind on `CPH2749`; real-game `.sav` SAF export/import skipped (needs user ROM). |
| 8 | **Zapper (Duck Hunt / Hogan's Alley)** | ⏭️ **SKIPPED** | Needs user Zapper ROM (`TouchAim` & `Players.kt` audited; Zapper toggle verified in `QuickMenu.kt`). |
| 9 | **FDS (missing BIOS message, `disksys.rom` import, `💾 Flip` chip)** | 🔧 **FIXED (code) / ⏭️ PLAY SKIPPED** | Missing-BIOS guard and BIOS dialog verified; **critical bug fixed** where `QuickActionChips` (`💾 Flip` / `🪙 Insert coin`) sat underneath `TouchOverlay` and could never receive taps (Bug #1). Real `.fds` + `disksys.rom` play skipped (needs user files). |
| 10 | **VS Arcade (`🪙 Insert coin` chip + R1)** | 🔧 **FIXED (code) / ⏭️ PLAY SKIPPED** | Chip z-order bug fixed alongside FDS chip (Bug #1). Real VS ROM skipped (needs user file). |
| 11 | **Region (Auto / NTSC / PAL / Dendy)** | ⏭️ **SKIPPED** | Needs user `(Europe)` ROM (native tests verify 50 Hz PAL/Dendy timing). |
| 12 | **Bluetooth/USB Controllers & Four Score** | ⏭️ **SKIPPED** | Needs physical gamepad(s) connected to `CPH2749`. |
| 13 | **Cheats (Game Genie 6/8, PAR, raw, `.cht` import)** | ⚠️ **PARTIAL** | PAR cheat `00001200` verified freezing Test Pattern on `CPH2749` in `BootTestRomTest`; UI sheet audited; real-game `.cht` import skipped (needs user ROM). |
| 14 | **Audio (pause/resume, app switching, Bluetooth mode)** | ✅ **PASS** | Backgrounding via Home and resuming back into the running Test Pattern completed cleanly with zero crashes in `logcat` (`DenFrontend:*`, `AndroidRuntime:*`). |
| 15 | **Freemium flavor (Pro gating & upgrade sheet)** | ✅ **PASS** | Installed `freemiumDebug`: Rewind/FF buttons hidden, CRT/LCD & NTSC filters locked and gracefully fall back to Sharp bilinear, tapping locked items opens the `8-Bit Den Pro` sheet cleanly. |
| 16 | **NSF music playback** | ⏭️ **SKIPPED** | Needs user `.nsf` file. |

---

## 2. Bugs Found & Fixed

### Bug #1 (Critical): `💾 Disk Flip` and `🪙 Insert coin` overlay chips were completely unclickable
- **Steps to reproduce:** Boot any FDS or VS System arcade game and tap the `💾 Disk 1 side A · Flip` or `🪙 Insert coin` chip in the top-left corner.
- **Cause:** In `EmulatorScreen.kt`, `QuickActionChips(...)` was composed *before* `TouchOverlay(...)` inside the root `Box`. Because `TouchOverlay` fills the entire screen with a `Canvas` capturing pointer events (`Modifier.fillMaxSize().pointerInput(Unit)`), it sat above `QuickActionChips` in z-order and swallowed all taps. Additionally, when `drive.empty` was true (e.g., after tapping Eject in Quick Menu), the chip showed `"💾 Inserting…"` indefinitely and triggered `FLIP` instead of `INSERT`.
- **Fix:** Moved `QuickActionChips` after `TouchOverlay` (next to `ResumeNotice`) so it sits above the touch layer, and updated the empty-drive chip to display `"💾 <side> · Insert"` and dispatch `FdsAction.INSERT`.
- **File changed:** `app/src/main/java/com/quillandcell/eightbitden/ui/emulator/EmulatorScreen.kt`

### Bug #2 (High): Mid-game `Monochrome ↔ Custom` and custom `.pal` reloads failed while Quick Menu was open
- **Steps to reproduce:** While playing a game, open Quick Menu, select `Monochrome`, then switch to `Custom .pal` (or import a new `.pal` file while `Custom .pal` is already selected), then tap Resume.
- **Cause:** Both `MONOCHROME` and `CUSTOM` map to FCEUmm's `fceumm_palette = "custom"` (`<system>/nes.pal`). FCEUmm only calls `ResetPalette()` / re-reads `nes.pal` inside `retro_run()` when `current_palette != orig_value`. `EmulatorSession.writePaletteFile()` tried to force a reload by setting `"default"`, calling `delay(60)`, and setting `"custom"` — but because Quick Menu sets `PauseReason.MENU`, the emulation thread is paused during that 60 ms, `retro_run()` never executes, and `"default"` is overwritten back to `"custom"` before FCEUmm ever sees it.
- **Fix:** Added a `pendingCustomPaletteReload` flag in `EmulatorSession`. When a custom/monochrome palette reload occurs while paused, `"default"` stays active until `applyPausedLocked(false)` resumes emulation, which then waits 50 ms (~3 frames) before switching back to `"custom"`.
- **File changed:** `app/src/main/java/com/quillandcell/eightbitden/emu/EmulatorSession.kt`

### Bug #3 (Medium): Custom `.pal` filename in Quick Menu stayed stale and showed opaque SAF IDs
- **Steps to reproduce:** Select `Custom .pal` in Quick Menu and pick a `.pal` file from Downloads/Drive.
- **Cause:** `vm.customPaletteName()` was a plain non-observable getter reading `SharedPreferences`, so Quick Menu did not recompose after importing a file when `NesPalette.CUSTOM` was already selected. Also, `importPalette()` used `uri.lastPathSegment`, which yields opaque numeric IDs (e.g. `12345`) on modern Android SAF providers instead of the real filename.
- **Fix:** Exposed `customPaletteName: StateFlow<String?>` in `DenViewModel` (collected via `collectAsStateWithLifecycle()` in `QuickMenu`) and resolved the display filename via `DocumentFile.fromSingleUri(app, uri)?.name` with `lastPathSegment` fallback.
- **Files changed:** `app/src/main/java/com/quillandcell/eightbitden/ui/DenViewModel.kt`, `app/src/main/java/com/quillandcell/eightbitden/ui/emulator/QuickMenu.kt`

### Bug #4 (Medium): 4/12 on-device instrumented tests failed due to Mega Drive leftovers
- **Steps to reproduce:** Run `gradlew :app:connectedPaidDebugAndroidTest` on a connected device.
- **Cause:** `BootTestRomTest.kt` still asserted Mega Drive values (`59.94` FPS instead of NES `60.0988`, `colors >= 8` instead of `>= 4`, state size `> 100_000` instead of `> 5_000`, and 68K RAM cheat `FF0001:0000` instead of NES `00001200`). `RomImporterTest.kt` asserted an embedded header title (`"DEN TEST PATTERN"`), which iNES ROMs do not have.
- **Fix:** Updated `BootTestRomTest.kt` and `RomImporterTest.kt` to match the NES test ROM and FCEUmm specifications. All 12/12 tests now pass on both `paidDebug` and `freemiumDebug`.
- **Files changed:** `app/src/androidTest/java/com/quillandcell/eightbitden/emu/BootTestRomTest.kt`, `app/src/androidTest/java/com/quillandcell/eightbitden/rom/RomImporterTest.kt`

### Bug #5 (Medium — Visual): Home screen 2×2 action tiles clipped their titles on `CPH2749`
- **Steps to reproduce:** Open 8-Bit Den on `CPH2749` (or any phone with elevated font scale / narrower dp width).
- **Cause:** `Tile()` in `HomeScreen.kt` used `16.dp` padding, a `52.dp` icon box, `14.dp` spacing, and `maxLines = 1` on `titleMedium`, causing all four titles to clip to `"My li..."`, `"Add g..."`, `"ROM ..."`, and `"Save ..."`.
- **Fix:** Tightened padding (`14.dp`), icon box (`44.dp`), spacing (`12.dp`), subtitle style (`bodySmall`), and allowed `maxLines = 2` on the tile title. Verified on `CPH2749` — all four tiles now read cleanly with zero ellipsis.
- **File changed:** `app/src/main/java/com/quillandcell/eightbitden/ui/home/HomeScreen.kt`
- **Screenshots:** `docs/test-shots/01_home_tiles_before.png` vs `docs/test-shots/01_home_tiles_after.png`

---

## 3. Screenshots Captured (`docs/test-shots/`)

- `docs/test-shots/01_home_tiles_before.png` — Home screen before fix showing clipped 2×2 tile titles (`"My li..."`, `"Add g..."`, `"ROM ..."`, `"Save ..."`).
- `docs/test-shots/01_home_tiles_after.png` — Home screen after fix with all four tiles fully readable.
- `docs/test-shots/02_landscape_overlap.png` — Landscape gameplay showing slight overlap of `TB`/`B` onto the right edge of the 4:3 picture and low contrast of translucent `SELECT`/`START` pills over bright white backgrounds.

---

## 4. Honest Critique vs. `NES.emu` and `Nostalgia.NES` (Ranked by Google Play Reviewer Impact)

Compared against Mega Den, **8-Bit Den feels unmistakably like part of the same Den family** — identical Material 3 dark charcoal/arcade-red palette, clean Quick Menu, zero-permission privacy model, and crisp custom adaptive house icon. However, looking through the eyes of demanding Google Play NES reviewers:

1. **Landscape touch button contrast & edge overlap (High impact for touch-only players):**
   In `docs/test-shots/02_landscape_overlap.png`, `TB`/`B` sit slightly over the right edge of the 4:3 frame on 20:9 phones, and `SELECT`/`START` become nearly invisible over pure-white game backgrounds. `NES.emu` and `Nostalgia.NES` keep default landscape face buttons further into the black side pillars and give `SELECT`/`START` a darker backing pill so they remain legible on bright screens (like Kirby or Mario sky levels).
2. **Quick Menu `Controls` button wrapping & long scroll (Medium impact):**
   In `QuickMenu.kt`, `"Edit touch layout"` (1 line) sits next to `"Controller buttons"` (wraps to 2 lines), making the row look uneven. Also, with 13 palettes, overscan, TV signal filter, hardware toggles, sound, controls, and console options, the Quick Menu sheet is getting quite tall — grouping into collapsible sections or tabs (Play / Picture / Controls / Console) would feel snappier than scrolling 4+ screen heights.
3. **No Slow Motion (`0.5×` / `0.25×`) yet (Medium-Low impact):**
   `John NESS` and `RetroArch` offer slow motion alongside fast-forward; NES platformers (Battletoads, Ninja Gaiden, Mega Man) are famously brutal and casual mobile players love a slow-mo toggle. Already noted for v1.1 in `COMPETITORS.md`.
4. **No built-in screenshot / share save state action (Low-Medium impact):**
   `Nostalgia.NES` lets users share save states directly via Android's share sheet, and many reviewers like a 1-tap screenshot button (8-Bit Den has "Use this picture as the game's cover", which is great, but no "Save screenshot to gallery").
5. **Minor copy polish (Low impact):**
   The Pro Upgrade sheet says `"Pixel-perfect and Sharp bilinear pictures"`, whereas the Quick Menu calls that shader `"Crisp pixels"`. `SaveFiles.kt` error text still says `(.srm)` while exports use `.sav`.

---

## 5. What Could Not Be Tested & What's Needed From You

- **Real commercial ROMs (Smoke tests #3, #4, #7, #8, #9, #10, #11, #13, #16):** Skipped because no user ROM folder or `disksys.rom` was provided (strict BYOF policy). Provide a folder on your PC or phone with your own `.nes`, `.fds` + `disksys.rom`, VS arcade, `.nsf`, and `.pal` files to complete end-to-end verification of Zapper shooting, FDS disk flipping, VS coin insert, PAL 50 Hz auto-detection, `.sav` export/import, and `.cht` import.
- **Physical Bluetooth/USB gamepads (Smoke test #12):** Skipped because no controller was paired/plugged into `CPH2749`. Connect an Xbox / DualSense / 8BitDo / Backbone controller to verify auto-mapping, per-button remapping, and Four Score 4-player play.
