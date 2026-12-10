# 8-Bit Den — handoff (Dec 10, 2026)

For Craig and Antigravity (coach / tester / critic). New Den app: **8-Bit Den**, an NES / Famicom /
Famicom Disk System emulator, package `com.quillandcell.eightbitden`, FCEUmm core, forked from
Mega Den so it shares the family's UI, library, saves, billing and Den cross-links.

## ⚠️ Build status — read this first
| Check | Status |
|---|---|
| FCEUmm core compiles (Linux, Clang/GCC, same CMake file the app uses) | ✅ |
| Native frontend + core host tests (`native-tests`) | ✅ **266 checks, 0 failures** |
| Kotlin unit tests, `assembleDebug`, `assembleRelease`, `bundlePaidRelease` | ❌ **NOT RUN YET** |

**Why:** Gradle needs your Windows PC (Android SDK/NDK), and the PC was **locked** when I got to
the build step, so I couldn't start it remotely (the cloud machine can't download the Android SDK).
All Kotlin changes were reviewed by hand but have never been through the compiler. Expect a few
small compile errors on the first build — that is the first job tonight.

### First thing tonight (5 minutes)
1. Double-click **`run.bat`** in `C:\Users\Craig\AndroidStudioProjects\NES Emulator`.
   It runs `tools\job.bat`: both flavors' unit tests, debug + release APKs (arm64-v8a,
   armeabi-v7a, x86_64) and `bundlePaidRelease`. Output → `run.log`, result → `run.status`.
2. If it fails, ask Claude (or Antigravity) to "fix the 8-Bit Den build from run.log".
   Optional: double-click **`start-build-watcher.bat`** and leave the window open — then a
   remote session can start builds by itself (it creates `build.request`) and fix errors
   without you. Close the window to stop it. Neither file is part of the app.
3. Or open the folder in Android Studio → variant `paidDebug` → Run.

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
* Never compiled yet (see top). Most likely spots: `ui/emulator/QuickMenu.kt` (new sections),
  `emu/EmulatorSession.kt` (palette file + ports + watcher), `ui/home/HomeScreen.kt` (BIOS dialog),
  `ui/DenViewModel.kt` (imports), `data/library/LibraryScanner.kt` (disc code removed).
* `input/Players.kt` known-title lists (Zapper / Four Score) — false positives?
* `emu/EmulatorSession.writePaletteFile` — the "switch away and back" trick for re-reading nes.pal.
* `app/src/main/cpp/frontend/libretro_host.cpp` — FDS flip timing (`kFdsSwapFrames = 30`), turbo X/Y mapping.
* Room migration 2→3 (`MigrationTest` on a device).
* Run `native-tests` after any native change (Linux/WSL: see README).
