# 8-Bit Den — handoff (updated Dec 25, 2026: 1.3.1)

## 1.3.1 (versionCode 7) — ships instead of 1.3.0 (never released)
* **Fix (found by Antigravity's retest):** a disk game opened after a battery-save cartridge in
  the same session got that cartridge's stale 8 KB save (freed memory) as its disk save.
  Core patch `third_party/patches/0003-den-fds-save-after-cartridge.patch` (libretro.c: disk games
  answered first in retro_get_memory_*, cartridge battery info cleared in retro_unload_game).
  Frontend guard (`LibretroHost::readSrmIntoCore`): a disk game's .srm must be exactly the disk
  size, otherwise it's ignored (protects players who already got a wrong 8 KB file).
  Verified headless (cartridge → disk game = 131000 bytes) and on the emulator.
* Disk chip hidden while rewinding (it crowded the "⏪ Rewinding" label in portrait).
* Antigravity 1.3.0 retest: 13/14 PASS, #10 (controller L1) skipped (no gamepad). Please re-run
  #7 and #9 after playing a battery cartridge first (e.g. Den Cartridge Test) in the same session.


## NEW in 1.3.0 (versionCode 6): full Famicom Disk System support
**Core patch** `third_party/patches/0002-den-fds-auto-switch-fast-load.patch` (applied in
`third_party/libretro-fceumm/src/fds.c`), exports used via dlopen (optional symbols):
* `retro_den_fds_busy()` — 1 while the drive moves data (any $4031 read / $4024 write in the last
  ~4 frames, or a seek with the motor on). Frontend (`LibretroHost::runFrame`) then runs up to 7
  extra frames per frame with picture + sound dropped = **fast disk loading** (pref, default on;
  skipped while rewinding or during a flip).
* `retro_den_fds_set_auto(on)` + read hook on **$E445** (BIOS "check disk header"): reads the
  10-byte disk ID the game wants (pointer at $00/$01, $FF = wildcard), finds the ONE matching side
  (header bytes $0F-$18) and puts it in the drive = **automatic side switching** (Mesen's approach;
  disabled for that game if 2+ sides match). Pref, default on.
* `retro_den_fds_insert_side(n)` — direct insert (not used by the UI path yet; UI uses command 3).
**Frontend:** `FdsAction.InsertSide` (eject → 30 frames → select side n → insert); **Flip** now
goes to the other side of the same disk (A↔B) instead of "next side". JNI: `nativeFdsInsertSide`,
`nativeSetFdsOptions(fast, auto)`, `nativeFdsLoading`.
**UI:**
* 💾 chip (top-left in game): "Side A · Flip ⇄" / "Disk 2 · B" / "Loading fast…" / "Insert disk".
  Tap = flip/insert, **long-press = side picker** dialog (all sides).
* Quick Menu › Disk: side chips (multi-disk games), switches **Switch sides automatically** and
  **Fast disk loading**, explanation text.
* Snackbar "Disk 1 side B is in (switched automatically)" when the core switched without a request.
* **First-time BIOS prompt:** playing a disk game (library chip DISK or .fds name) with no BIOS
  shows "This is a disk game" (what disksys.rom is, why we can't include it) + *Choose disksys.rom*;
  after a successful import the game starts. Settings path unchanged (home ⚙ › Disk System BIOS).
  BIOS hash check unchanged (MD5 ca30b50f880eb660a320674ed365ef7a → "Verified", other 8 KB → warning).
* Library sheet for disk games: "Disk saves: <name>.srm (your .fds file is never changed)",
  export/import of that save allowed (same Pro rule as battery saves).
**Saves:** FCEUmm exposes the whole modified disk image as SAVE_RAM; we already write it atomically
as `<saveName>.srm` (RetroArch-compatible). The .fds in the user's folder is never written. Save
states / rewind store the disk *diff* (core PreSave/PostSave XOR), so they work with disk writes.

### Test kit (no Nintendo files; all CC0, made by `tools/fds-test-kit/make_fds_test_kit.py`)
`test-media/fds/`: `den-test-bios.rom` (8 KB stand-in BIOS — a tiny test program, NOT Nintendo's;
the app will say it's "not the standard BIOS dump", which is expected), `Den FDS Test (2 sides).fds`,
`Den FDS Test (2 sides).zip`, `Den FDS Test (2 disks).fds`. On screen: disk/side in the drive, a
counter saved on the disk; **A** = save +1 to the disk, **B** = ask the BIOS ($E445) for the other
side (auto switching answers it), **SELECT** = 4-second load (fast loading shortens it).
Real games need Craig's own disksys.rom (never bundled, never downloaded).

### For Antigravity — please check
1. Import `den-test-bios.rom` from the first-time prompt; the disk game then starts by itself.
2. Disk chip: tap flips A↔B (screen shows SIDE B after ~0.5 s); hold → side picker (2-disk image).
3. B on the test disk with auto switching on → SIDE changes + snackbar; off → stays.
4. A a few times → counter rises; quit + reopen → counter kept; original .fds unchanged (size/date).
5. Save state after saving to disk, press A again, load state → counter goes back; rewind works.
6. SELECT with fast loading on vs off (chip shows "Loading fast…" / "Loading…").
7. Zipped .fds opens; library shows the Disk badge; no crash portrait/landscape.

## 1.2.0 (versionCode 5): per-game settings
Same design as DS Den 1.2.0: `GlobalSettings.forGame(id)` reads/writes "g:<id>:<key>" overrides
for PER_GAME keys (picture, palette, filters, crop, sprite limit, overclock, run-ahead, touch
layout/style, fast-forward speed, auto-resume, picture size). `GameSettingsSheet` from the library
long-press and the in-game menu; layout editor asks "This game only / All games"; old 1.1.0
game_settings rows migrate on start; games leaving the library lose their overrides.

---

## Original handoff (Dec 10, 2026)

For Craig and Antigravity (coach / tester / critic). New Den app: **8-Bit Den**, an NES / Famicom /
Famicom Disk System emulator, package `com.quillandcell.eightbitden`, FCEUmm core, forked from
Mega Den so it shares the family's UI, library, saves, billing and Den cross-links.

## Build status (Dec 10, 2026, 2:27 pm, on Craig's PC via run.bat)
| Check | Status |
|---|---|
| Native frontend + core host tests (`native-tests`, Linux) | ✅ **266 checks, 0 failures** |
| `testFreemiumDebugUnitTest` / `testPaidDebugUnitTest` | ✅ **89 tests × 2 flavors, 0 failures** |
| `assembleFreemiumDebug` / `assemblePaidDebug` | ✅ (30 MB APKs, arm64-v8a + armeabi-v7a + x86_64) |
| `assembleFreemiumRelease` / `assemblePaidRelease` (R8 + NDK release, unsigned) | ✅ 14 MB APKs |
| `bundlePaidRelease` | ✅ `app/build/outputs/bundle/paidRelease/app-paid-release.aab` (11 MB) |
| Release APK contents | `libfceumm_libretro.so` + `libdenfrontend.so` for all 3 ABIs, CC0 test ROM, no INTERNET permission |
| On-device tests (`connectedFreemiumDebugAndroidTest`) and manual play | ⏳ not run (no phone connected) |

The first Gradle run found 3 leftovers in unit tests (an old Mega Drive mapping test, B/A buttons a
little too far apart for the B+A roll zone, and a test whose "junk" word NONSENSE turned out to be a
valid Game Genie code). All fixed; the second run was clean.

### Building again
* Double-click **`run.bat`** (unit tests + all APKs + the AAB; log in `run.log`, result in `run.status`).
* `start-build-watcher.bat` is running in a console window on your PC right now: while it's open, a
  remote Claude session can start builds by creating `build.request`. Close the window to stop it.
  Neither file is part of the app.
* Install on your phone: Android Studio → variant `paidDebug` → Run (or `gradlew installPaidDebug`).

## What was built
* **Core:** `third_party/libretro-fceumm` (upstream commit fb919fb, GPLv2+) in `:core-fceumm`,
  one small patch for disk-drive control (`third_party/patches/0001`). App is GPLv3+ (Oboe is
  Apache-2.0, which GPLv2-only can't combine with). Licenses screen: GPLv2 + GPLv3 full texts,
  Apache-2.0, NOTICES, source links.
* **Formats:** .nes (iNES 1.0 + NES 2.0, dirty headers), .unf/.unif, .fds (fwNES + raw), .nsf, in
  .zip/.7z. Library badges: Saves / Disk / Music / Arcade / Zapper / 4 players; region from file name;
  clean titles ("Legend of Zelda, The (USA) (Rev 1)" → "The Legend of Zelda").
* **FDS:** ⚙ → *Disk System BIOS*: pick `disksys.rom` (8 KB check, strips 16-byte header, MD5
  `ca30b50f880eb660a320674ed365ef7a` = "Verified", other 8 KB dumps accepted with a warning).
  In game: a **💾 "Disk 1 side A · Flip"** chip (one tap), Quick Menu Disk section (Flip / Eject /
  Insert / Next side), L1 on controllers. Opening an .fds without the BIOS gives a clear message.
* **Picture:** 13 palettes (default **NTSC composite**; Sony CXA2025AS, Smooth, Wavebeam, Classic RGB,
  NES Classic, PVM, NESCAP, Virtual Console, FCEUX, PAL, **Monochrome**, **Custom .pal import**),
  overscan crop top/bottom (on) and left/right, 4:3 / 8:7 raw pixels / Stretch + integer scaling,
  Sharp bilinear / Crisp / CRT scanlines / LCD grid, NTSC cable filter (composite/S-Video/RGB, Pro).
* **Hardware:** Remove sprite limit, Overclock CPU, Region Auto/NTSC/PAL/Dendy (per game, no restart).
* **Controls:** NES touch pad (B left, A right, roll zone), optional **Turbo B / Turbo A** row,
  turbo speed 30/15/10/7.5 per second, Select/Start; **Zapper** by touch (auto for known light-gun
  titles + toggle; touch outside the picture = off-screen shot); Four Score / Famicom 4-player
  adapter (auto for known titles); VS arcade "🪙 Insert coin" chip + R1; controller defaults
  bottom = B, right = A, left/top = Turbo B/A, remapping per controller.
* **Inherited family features:** rewind (NES state 15.7 KB, 3 µs capture → minutes of history),
  2×/4× FF, unlimited thumbnailed states, auto-save/resume, run-ahead, save guard, atomic battery
  saves (export now named **.sav**), sync folder, cheats (Game Genie 6/8, PAR, raw, FCEUX + RetroArch
  .cht import), IPS/BPS/UPS, layout editor, tilt, themes, Bluetooth audio, billing flavors, Den family.
* **Audio:** core renders at 48 kHz "High" quality straight into Oboe (no resampling); RF filter option.
* **Icon:** original adaptive vector (grey Den house, slate-blue roof, two-button pad) + family icon copies.
* **Docs:** `docs/COMPETITORS.md` (market, review mining, feature matrix, gap verdict),
  `docs/DECISIONS.md`, `docs/ARCHITECTURE.md`, `docs/STORE_LISTING.md`, `docs/privacy-eight-bit-den.html`.

## Assumptions / decisions to confirm
1. Name **8-Bit Den** (pairs with 16-Bit Den; no Nintendo trademark). Rename = strings.xml + Brand.kt.
2. App license GPLv3+ (core GPLv2+). Source must be public at release (repo name in Brand.kt).
3. Pro gating identical to the family; the NTSC filter sits in the Pro "shader pack".
4. Not in v1 (see COMPETITORS.md §5): slow motion, Wi-Fi multiplayer (needs internet permission —
   your call), HD packs, RetroAchievements, .rar.
5. The disksys.rom MD5 above is the widely published value; double-check against your own dump.
6. Den family: 8-Bit Den was added to both family files (`listed = false`) here. Copy
   `den/DenFamily.kt`, `family/DenFamily.kt`, `den_icon_eightbitden_bg/fg.xml` and the
   `<queries>` entry to the sister apps in their next update (I didn't touch other projects).

## Smoke tests (phone, paidDebug)
1. **Launch:** icon looks right; home screen; ⚙ menu has *Disk System BIOS* and *Open source licenses*
   (GPLv2 text opens).
2. **Test pattern:** Library ⋮ → boot the Den Test Pattern: blue checkered screen scrolling, steady
   ~440 Hz tone, B turns the backdrop red, Turbo B flickers it.
3. **Library:** add your NES folder → titles cleaned, region and badges correct; search, favourite.
4. **SMB3 / Kirby / Mega Man 2:** touch feel (B↔A roll), turbo row + speed chips, **Remove sprite
   limit** (less flicker), **Overclock** (less slowdown), crop left & right (SMB3 edge garbage gone).
5. **Palettes:** cycle all 13 in-game; Monochrome is grey; import a .pal (Custom) applies at once.
6. **Picture:** 4:3 / 8:7 / Stretch, integer scaling, CRT/LCD, NTSC composite filter, portrait + landscape,
   picture size/position, foldable unfold/fold mid-game.
7. **Saves:** Zelda or Final Fantasy: save in game → quit → relaunch → save there. Export → `.sav`
   name; import it back. Save state slots with thumbnails; auto-resume; rewind (hold ⏪) never
   loses the in-game save.
8. **Zapper:** Duck Hunt — auto-on, touch ducks to shoot (also try Hogan's Alley); toggle in Quick Menu.
9. **FDS:** without BIOS → clear message. Add disksys.rom ("Verified"?). Zelda no Densetsu / Metroid
   (FDS): when asked for side B, tap the 💾 chip; L1 on a pad.
10. **VS arcade** (e.g. VS. Super Mario Bros.): 🪙 Insert coin then Start.
11. **Region:** a (Europe) game in Auto runs 50 Hz; force NTSC/PAL/Dendy in Quick Menu.
12. **Controllers:** Xbox / DualSense / 8BitDo / Backbone: auto-map, remap a button, unplug/replug keeps
    it; 2 pads → player 2; Bomberman II with 4 pads → Four Score.
13. **Cheats:** SMB `SXIOPO` (infinite lives), an 8-letter code, a raw `075A:09`-style code, import a .cht.
14. **Audio:** pause/resume and app switching without crackle; Bluetooth headphones mode.
15. **Freemium flavor:** Pro items locked → sheet; debug ⋮ toggle Pro.
16. **NSF:** open an .nsf: music plays (the core's player UI; D-pad changes track).

## For Antigravity — where bugs would most likely hide
* Newest UI (not yet seen on a screen): `ui/emulator/QuickMenu.kt` (Disk / Arcade / palette /
  hardware sections), the 💾 / 🪙 chips in `EmulatorScreen.kt`, the BIOS dialog in `HomeScreen.kt`.
* `input/Players.kt` known-title lists (Zapper / Four Score) — false positives?
* `emu/EmulatorSession.writePaletteFile` — the "switch away and back" trick for re-reading nes.pal.
* `app/src/main/cpp/frontend/libretro_host.cpp` — FDS flip timing (`kFdsSwapFrames = 30`), turbo X/Y mapping.
* Room migration 2→3 (`MigrationTest` on a device).
* Run `native-tests` after any native change (Linux/WSL: see README).
