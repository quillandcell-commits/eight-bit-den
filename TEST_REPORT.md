# 8-Bit Den — Test Report & Critique (Updated)

- **Device:** OPPO / OnePlus `CPH2749` (physical USB over `adb`, `1272×2772`)
- **Android Version:** Android 17
- **Date:** December 10, 2026
- **Build Flavors Tested:** `paidDebug`, `freemiumDebug`, plus full release APKs & `bundlePaidRelease` via `run.bat`
- **User Library Tested:** 706 zipped NES ROMs loaded via SAF (`NES ROMs` folder on device)
- **Native C/C++ Changes:** **None** (no files under `app/src/main/cpp` or `core-fceumm` were modified; all fixes are Kotlin/Compose and Android instrumented tests).

---

## 1. Test Results Summary

### Automated Tests & Builds

| Test / Check | Status | Notes |
|---|---|---|
| `:app:testFreemiumDebugUnitTest` | ✅ **PASS** | 90 unit tests passed (incl. Claude's new landscape layout non-overlap test) |
| `:app:testPaidDebugUnitTest` | ✅ **PASS** | 90 unit tests passed (0 failures) |
| `:app:connectedPaidDebugAndroidTest` | 🔧 **FIXED → PASS** | Initially 4/12 failed due to Mega Drive leftovers in `BootTestRomTest` & `RomImporterTest`; fixed and all 12/12 pass on `CPH2749` (incl. Room `1→2→3` migrations, 256×224 video, 48 kHz audio, battery save, rewind budget, shaders, save states, PAR cheats) |
| `:app:connectedFreemiumDebugAndroidTest` | ✅ **PASS** | All 12/12 pass on `CPH2749` |
| Full build (`run.bat` → debug + release APKs + `bundlePaidRelease`) | ✅ **PASS** | `run.status` = `DONE 0` |

### Claude's Landscape Z-Order & Layout Check

| Check | Status | Notes |
|---|---|---|
| **Do touch controls render OVER the game picture in landscape?** | ✅ **PASS** | Verified in `docs/test-shots/04_landscape_zorder_verified.png`: `SELECT`, `START` (with Claude's new dark backing), `B`, and `TB` clearly draw **on top of** the game picture — the picture is NOT covering the controls. |
| **Claude's new side-bar landscape layout (`925f84e`)** | ✅ **PASS** | Verified in code + unit test. Note: existing installs that previously saved any display setting retain their old persisted layout until Reset is tapped in Layout Editor (by design). |

### Hands-On Smoke Tests (`HANDOFF.md` Checklist #1–#16)

| # | Smoke Test | Status | Notes |
|---|---|---|---|
| 1 | **Launch, Home, ⚙ Settings, BIOS dialog, Licenses** | 🔧 **FIXED → PASS** | Icon, greeting, Settings dropdown, Disk System BIOS dialog, and full GPLv2 + GPLv3 texts all render and open cleanly. Fixed clipped Home screen tile titles (`"My li..."`, `"Add g..."`, `"ROM ..."`, `"Save ..."`) — see Bug #5 & `docs/test-shots/`. |
| 2 | **Built-in Den Test Pattern** | ✅ **PASS** | Blue checkered pattern scrolls smoothly; holding `B` turns backdrop red; `TB`/`TA` visible and responsive; `4x` fast-forward and `71.4 s` instant rewind verified with status badges. |
| 3 | **Library (SAF folder scan, title cleaning, badges, search, favorites, covers)** | ✅ **PASS** | Scanned **706 `.zip` ROMs** cleanly. Verified cleaned titles (`"Legend of Zelda, The"` → `"The Legend of Zelda"`), `Saves` badge on battery-backed games, search, Favorites toggle, `Continue playing` card on Home & Library, and `"Use this picture as the game's cover"` updating the SMB3 card immediately. |
| 4 | **SMB3 (gameplay, overscan, sprite limit, overclock, turbo)** | ✅ **PASS** | Booted **Super Mario Bros. 3** in full color; verified all Quick Menu toggles (`Remove sprite limit`, `Overclock CPU`, `Crop overscan top & bottom`, `Crop overscan left & right`, `Turbo A/B` row, `30/15/10/7.5 / s` speed chips). |
| 5 | **Palettes (all 13, Monochrome, Custom `.pal`)** | 🔧 **FIXED → PASS** | All 13 palette chips present; Monochrome visually verified turning Test Pattern greyscale. Fixed mid-game `Monochrome ↔ Custom` `.pal` reload bug while paused (Bug #2) and stale/opaque custom filename in Quick Menu (Bug #3). |
| 6 | **Picture (Aspect, Integer scaling, CRT/LCD, NTSC, Portrait/Landscape, Layout Editor)** | ✅ **PASS** | CRT scanlines verified visually; mid-game rotation to landscape works with zero crash/restart; Layout Editor opens cleanly; landscape Z-order confirmed controls draw above video (`04_landscape_zorder_verified.png`). |
| 7 | **Saves (`.sav` export/import, save states, thumbnails, auto-resume, rewind save-guard)** | 🔧 **FIXED → PASS** | Saved SMB3 to Slot 1 with crisp thumbnail + timestamp; verified `Continue playing` → `Resume` auto-resume on Duck Hunt; verified Zelda Details sheet shows `Battery save (.sav)` Export/Import. Fixed `"OK"` wrapping vertically to `"O\nK"` in `ResumeNotice` (Bug #6). |
| 8 | **Zapper (Duck Hunt)** | ✅ **PASS** | Booted **Duck Hunt**: `Zapper (light gun)` auto-enabled ON in Quick Menu (`"On: touch the picture to aim and shoot..."`), and touching the picture pulled the trigger and started Round 1 (`05_duck_hunt_zapper_round1.png`). |
| 9 | **FDS (missing BIOS message, `disksys.rom` import, `💾 Flip` chip)** | 🔧 **FIXED (code) / ⏭️ PLAY SKIPPED** | Missing-BIOS guard and BIOS dialog verified; fixed critical z-order bug where `QuickActionChips` (`💾 Flip` / `🪙 Insert coin`) sat underneath `TouchOverlay` (Bug #1). No `.fds` / `disksys.rom` files found on device. |
| 10 | **VS Arcade (`🪙 Insert coin` chip + R1)** | 🔧 **FIXED (code) / ⏭️ PLAY SKIPPED** | Chip z-order bug fixed alongside FDS chip (Bug #1). No VS arcade ROMs found on device. |
| 11 | **Region (Auto / NTSC / PAL / Dendy)** | ✅ **PASS** | Switched **The Legend of Zelda** live in Quick Menu from `Auto` (`60 Hz NTSC`) to `PAL (50 Hz)` — `Console (this game)` immediately updated to `"Now running: 50 Hz (PAL / Dendy) console."` with no restart. |
| 12 | **Bluetooth/USB Controllers & Four Score** | ⏭️ **SKIPPED** | Needs physical gamepad(s) connected to `CPH2749`. |
| 13 | **Cheats (Game Genie 6/8, PAR, raw, `.cht` import)** | ✅ **PASS** | Added Game Genie `SXIOPO` on **Super Mario Bros. 3** via Cheats sheet (validated empty-field error, saved as `SXIOPO · Game Genie`, enabled automatically, deleted cleanly); PAR `00001200` also verified on-device in `BootTestRomTest`. |
| 14 | **Audio (pause/resume, app switching, Bluetooth mode)** | ✅ **PASS** | Backgrounding via Home and resuming back into running games completed cleanly with zero crashes in `logcat` (`DenFrontend:*`, `AndroidRuntime:*`). |
| 15 | **Freemium flavor (Pro gating & upgrade sheet)** | ✅ **PASS** | Installed `freemiumDebug`: Rewind/FF hidden, CRT/LCD & NTSC filters locked and gracefully fall back to Sharp bilinear, tapping locked items opens the `8-Bit Den Pro` sheet cleanly. |
| 16 | **NSF music playback** | ⏭️ **SKIPPED** | No `.nsf` files found on device. |

---

## 2. Bugs Found & Fixed

### Bug #1 (Critical): `💾 Disk Flip` and `🪙 Insert coin` overlay chips were completely unclickable
- **Steps to reproduce:** Boot any FDS or VS System arcade game and tap the `💾 Disk 1 side A · Flip` or `🪙 Insert coin` chip in the top-left corner.
- **Cause:** `QuickActionChips(...)` was composed *before* `TouchOverlay(...)` inside the root `Box` in `EmulatorScreen.kt`, so the full-screen `TouchOverlay` sat above it and swallowed all taps. Also, an empty drive showed `"💾 Inserting…"` indefinitely and dispatched `FLIP` instead of `INSERT`.
- **Fix:** Moved `QuickActionChips` after `TouchOverlay` (next to `ResumeNotice`) and updated the empty-drive chip to display `"💾 <side> · Insert"` and dispatch `FdsAction.INSERT`.
- **File changed:** `app/src/main/java/com/quillandcell/eightbitden/ui/emulator/EmulatorScreen.kt` (`151246e`)

### Bug #2 (High): Mid-game `Monochrome ↔ Custom` and custom `.pal` reloads failed while Quick Menu was open
- **Steps to reproduce:** Open Quick Menu mid-game, switch `Monochrome ↔ Custom .pal` (or import a new `.pal` while `Custom` is selected), then tap Resume.
- **Cause:** Both use `fceumm_palette = "custom"` (`nes.pal`). FCEUmm only re-reads `nes.pal` when `current_palette != orig_value` inside `retro_run()`, which doesn't run while `PauseReason.MENU` is active.
- **Fix:** Added `pendingCustomPaletteReload` in `EmulatorSession` so `"default"` stays active until `applyPausedLocked(false)` resumes emulation, then switches back to `"custom"` after 50 ms (~3 frames).
- **File changed:** `app/src/main/java/com/quillandcell/eightbitden/emu/EmulatorSession.kt` (`9a671dc`)

### Bug #3 (Medium): Custom `.pal` filename in Quick Menu stayed stale and showed opaque SAF IDs
- **Steps to reproduce:** Select `Custom .pal` in Quick Menu and import a `.pal` file from Downloads/Drive.
- **Cause:** `vm.customPaletteName()` was not observable, and `uri.lastPathSegment` returned opaque SAF numeric IDs instead of the display name.
- **Fix:** Exposed `customPaletteName: StateFlow<String?>` in `DenViewModel`, collected it in `QuickMenu`, and resolved the real filename via `DocumentFile.fromSingleUri(app, uri)?.name`.
- **Files changed:** `app/src/main/java/com/quillandcell/eightbitden/ui/DenViewModel.kt`, `app/src/main/java/com/quillandcell/eightbitden/ui/emulator/QuickMenu.kt` (`9a671dc`)

### Bug #4 (Medium): 4/12 on-device instrumented tests failed due to Mega Drive leftovers
- **Steps to reproduce:** Run `gradlew :app:connectedPaidDebugAndroidTest` on a connected device.
- **Cause:** `BootTestRomTest.kt` asserted Mega Drive values (`59.94` FPS, `>= 8` colors, `> 100 KB` state, 68K cheat `FF0001:0000`) and `RomImporterTest.kt` asserted an internal header title.
- **Fix:** Updated assertions for NES/FCEUmm (`60.0988` FPS, `>= 4` colors, `> 5 KB` state, PAR `00001200`, iNES format/mapper/battery). All 12/12 pass on both flavors.
- **Files changed:** `app/src/androidTest/java/com/quillandcell/eightbitden/emu/BootTestRomTest.kt`, `app/src/androidTest/java/com/quillandcell/eightbitden/rom/RomImporterTest.kt` (`6d72695`)

### Bug #5 (Medium — Visual): Home screen 2×2 action tiles clipped their titles on `CPH2749`
- **Steps to reproduce:** Open 8-Bit Den on `CPH2749`.
- **Cause:** `Tile()` padding/icon size + `maxLines = 1` ellipsized all four titles to `"My li..."`, `"Add g..."`, `"ROM ..."`, `"Save ..."`.
- **Fix:** Tightened padding (`14.dp`), icon box (`44.dp`), spacing (`12.dp`), and allowed `maxLines = 2`. Verified on `CPH2749`.
- **File changed:** `app/src/main/java/com/quillandcell/eightbitden/ui/home/HomeScreen.kt` (`00e53d4`)

### Bug #6 (Medium — Visual): `ResumeNotice` wrapped `"OK"` vertically to `"O\nK"` on auto-resume
- **Steps to reproduce:** Resume a game from `Continue playing` on `CPH2749`.
- **Cause:** `ResumeNotice` placed `"Resumed where you left off"`, `"Start fresh"`, and `"OK"` in one `Row` without `Modifier.weight(1f, fill = false)` on the text or `softWrap = false` on the buttons.
- **Fix:** Added `Modifier.weight(1f, fill = false)` to the message text and `maxLines = 1, softWrap = false` to both `TextButton` labels.
- **File changed:** `app/src/main/java/com/quillandcell/eightbitden/ui/emulator/EmulatorScreen.kt`

---

## 3. Screenshots Captured (`docs/test-shots/`)

- `docs/test-shots/01_home_tiles_before.png` — Home screen before fix showing clipped 2×2 tile titles.
- `docs/test-shots/01_home_tiles_after.png` — Home screen after fix with all four tiles fully readable.
- `docs/test-shots/02_landscape_overlap.png` — Landscape gameplay before Claude's layout fix (`925f84e`).
- `docs/test-shots/03_resume_notice_ok_wrap.png` — Auto-resume banner showing `"OK"` wrapped to `"O\nK"` (fixed in Bug #6).
- `docs/test-shots/04_landscape_zorder_verified.png` — Landscape Z-order verification confirming controls draw **over** the game picture and `SELECT`/`START` have dark backing.
- `docs/test-shots/05_duck_hunt_zapper_round1.png` — Duck Hunt Round 1 triggered via touchscreen Zapper.

---

## 4. Honest Critique vs. `NES.emu` and `Nostalgia.NES` (Ranked by Google Play Reviewer Impact)

Compared against Mega Den, **8-Bit Den feels unmistakably like part of the same Den family** — matching Material 3 dark charcoal/arcade-red theme, zero-permission privacy model, and custom adaptive house icon. Areas where demanding Google Play reviewers may compare against `NES.emu` / `Nostalgia.NES`:

1. **Library search is punctuation-sensitive (High impact on large 700+ ROM libraries):**
   Searching `"Mario Bros 3"` returned `"No games match."` because the title is `"Super Mario Bros. 3"` (with a period). Ignoring punctuation (`'.'`, `'-'`, `'\''`, `':'`) during search matching would make searching large No-Intro sets much more forgiving.
2. **Quick Menu `Controls` button wrapping & vertical scroll length (Medium impact):**
   In `QuickMenu.kt`, `"Edit touch layout"` (1 line) sits next to `"Controller buttons"` (wraps to 2 lines), making the row uneven. With 13 palettes, overscan, TV signal filter, hardware toggles, sound, controls, and console options, collapsible sections or tabs would feel faster than scrolling 4+ screens.
3. **No Slow Motion (`0.5×` / `0.25×`) yet (Medium-Low impact):**
   `John NESS` and `RetroArch` include slow motion alongside fast-forward (already scoped for v1.1 in `COMPETITORS.md`).
4. **No standalone screenshot / share save state button (Low-Medium impact):**
   `Nostalgia.NES` supports sharing save states via the Android share sheet; 8-Bit Den has `"Use this picture as the game's cover"` (which works great) but no `"Save screenshot"` action.
5. **Minor copy polish (Low impact):**
   The Pro Upgrade sheet says `"Pixel-perfect and Sharp bilinear pictures"`, whereas Quick Menu calls that shader `"Crisp pixels"`. `SaveFiles.kt` error text still says `(.srm)` while exports use `.sav`.

---

## 5. Remaining Skipped Tests & What's Needed

- **FDS (`.fds` + `disksys.rom`), VS Arcade, and `.nsf` music (Smoke tests #9, #10, #16):** None of these file types were found in the phone's 706-game `.zip` NES set. Add one `.fds` + `disksys.rom`, one VS System ROM, and one `.nsf` to verify those flows live (the FDS/VS chip tap fix is already verified in code).
- **Bluetooth/USB gamepads & Four Score (Smoke test #12):** Connect an Xbox / DualSense / 8BitDo / Backbone controller to `CPH2749` to test auto-mapping, per-button remapping, and 4-player play.
