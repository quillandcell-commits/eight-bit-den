# 8-Bit Den — competitor analysis, review mining and gap check

Researched Dec 10, 2026 (Google Play listings, store-review summaries, issue trackers, forum
threads and roundups). Brief: **zero meaningful feature gaps** against the top Android NES
emulators unless technically infeasible, plus every important feature from our own Den apps.

## 1. The market

| App | Price / model | Engine | Notes from listings & roundups |
|---|---|---|---|
| **NES.emu** (Robert Broglia) | $3.99 paid | FCEUX | The paid benchmark ("best NES emulator" in Android Authority / TechWiser roundups). 100K+ installs, ~4.3★ / 2.8K ratings, updated Mar 2026. .nes/.unf/.fds, ZIP/RAR/7Z, FDS (BIOS chosen in options), VS UniSystem (Start = coin), FCEU .cht cheats with editing, Zapper by touch (touch outside the picture = off-screen shot), on-screen layout editor, any HID pad, SAF storage. |
| **Nostalgia.NES / Pro** | free + ads / €4.69 Pro | FCEUX (GPLv3) | ~4.5★ / 2.6K (Pro). 8 manual slots with screenshots + autosave, share save states, rewind, Wi-Fi controller mode (phones as pads, up to 4 players), Zapper, cheats, auto-finds ROMs. Lite version: ads; saves/rewind only work while online (ads shown). |
| **Lemuroid** | free, no ads (GPLv3) | libretro FCEUmm | Multi-system. Auto save/restore, ROM scanning, quick save/load, LCD/CRT simulation, tilt-to-stick, touch size/position, Google Drive cloud save sync, local multiplayer, Android TV. |
| **RetroArch** (FCEUmm / Mesen / Nestopia cores) | free / $4.49 Plus | libretro | Has *everything* (shaders, run-ahead, netplay, achievements, NTSC filters, HD packs) but reviews' #1 complaint is that it is too hard to use. |
| **John NESS** | free + ads / remove-ads IAP | own | NES/SNES. Custom layout, turbo buttons, screenshot, fast-forward **and slow motion (×0.25–×16)**, Dropbox sync (needs John DataSync). |
| **Retro8**, **Super8Plus**, ad-funded "NES Emulator" clones | free + ads | various | Retro8 2.2★: instability, update loops. Clone apps: reviews dominated by ads and paywalls. |
| NESd, iNES (komkon) | free | own | Small. iNES was removed from Play. |

## 2. What reviewers complain about → what 8-Bit Den does

| Complaint (source) | 8-Bit Den |
|---|---|
| Ads, forced online for saves/rewind (Nostalgia Lite), ad-funded clones | No ads, no account, **no internet permission**; paid edition or one-time Pro. |
| "Lost several hours … save doesn't register if you don't quit with the in-app exit" (Lemuroid reviews; GitHub issue #594) | Battery RAM written atomically within ~5 s of an in-game save and on pause/background/exit; auto-save slot on background; rewinds and state loads can never overwrite a newer battery save (native-tested). |
| Quick-load hotkey loads instantly with no confirmation (NES.emu review) | Quick load needs a ½-second hold; the auto-save slot keeps "where you were". |
| Controller mapping randomly changes / settings don't stick (NES.emu, RetroArch "remaps don't apply after reconnect", Backbone) | Mappings stored per physical controller (InputDevice.descriptor), survive reconnects; defaults for Xbox / PlayStation / 8BitDo / Backbone; one-tap reset. |
| Touch controls unresponsive / imprecise (Nostalgia, Lemuroid summaries) | Multi-touch resolver: fingers own the control they land on (slide across D-pad and B↔A), B+A roll zone, diagonal assist, enlarged hit areas, haptics, per-orientation layout editor. |
| Too complicated, confusing menus, hard to exit a game (RetroArch threads) | One Quick Menu (☰ / Back / Select+Start), plain-language settings with explanations, Quit button. |
| Sprite flicker in busy games | "Remove sprite limit" toggle. |
| Slowdown in Mega Man, Gradius, Kirby | "Overclock CPU" toggle (2× post-render, the compatible method). |
| Garbled scrolling edges (SMB3 & co.) | Overscan crop: top/bottom (default on) and left/right toggles. |
| Washed-out / wrong colours | 13 palettes incl. NTSC composite (default), Sony CXA2025AS, Smooth, Wavebeam, Classic RGB, Monochrome, custom .pal import. |
| Audio crackle, especially on Bluetooth | Core renders at 48 kHz (no resampling); Oboe low-latency output; audio-driven pacing with timer fallback; Bluetooth-headphones buffer mode. |
| FDS setup confusing ("BIOS missing") | Guided import in ⚙ > Disk System BIOS (size check, header stripping, MD5 verification); clear message if a disk game is opened without it; 1-tap "Flip disk" chip over the game. |

## 3. Feature matrix

✅ has it · ⚠️ partial · ❌ missing. Last column = this build.

| Feature | NES.emu | Nostalgia Pro | Lemuroid | RetroArch | **8-Bit Den** |
|---|---|---|---|---|---|
| No ads / no tracking | ✅ | ✅ (Pro) | ✅ | ✅ | ✅ (no internet permission at all) |
| .nes iNES + NES 2.0, .unf/.unif | ✅ | ⚠️ (.nes) | ✅ | ✅ | ✅ (header parser, mapper/board/battery/timing shown) |
| .fds Disk System + flip control | ✅ | ❌ | ✅ | ✅ | ✅ guided BIOS import + MD5, 1-tap Flip chip, Eject/Insert/Next side, L1 hotkey |
| .nsf music | ❌ | ❌ | ⚠️ | ✅ | ✅ (core's NSF player; library badge "Music") |
| .zip / .7z | ✅ | ⚠️ zip | ✅ zip | ✅ | ✅ |
| .rar | ✅ | ❌ | ❌ | ❌ | ❌ explained in-app (RAR license, family decision) |
| VS System (coin) | ✅ | ❌ | ⚠️ | ✅ | ✅ "Insert coin" chip + R1 hotkey |
| Palettes + custom .pal | ⚠️ | ❌ | ❌ | ✅ | ✅ 13 presets + custom + monochrome |
| NTSC signal filter (composite/S-Video/RGB) | ❌ | ❌ | ❌ | ✅ | ✅ (Pro) |
| Overscan crop (V and H) | ✅ | ⚠️ | ❌ | ✅ | ✅ |
| Aspect 4:3 / 8:7 / integer / fill | ✅ | ⚠️ | ⚠️ | ✅ | ✅ + picture size & position (foldables, clip-on pads) |
| Shaders: sharp bilinear, CRT, LCD | ⚠️ | ❌ | ✅ | ✅ | ✅ |
| No sprite limit | ✅ | ❌ | ❌ | ✅ | ✅ |
| Overclock | ❌ | ❌ | ❌ | ✅ | ✅ |
| Region NTSC / PAL / Dendy | ✅ | ❌ | ❌ | ✅ | ✅ per game |
| Turbo A / Turbo B + adjustable rate | ✅ | ✅ | ❌ | ⚠️ | ✅ (30 / 15 / 10 / 7.5 per s), on touch and pads |
| Zapper by touch | ✅ | ✅ | ⚠️ | ⚠️ | ✅ auto for known titles + toggle; off-screen shot |
| Four Score / Famicom 4-player | ✅ | ✅ (Wi-Fi pads) | ⚠️ | ✅ | ✅ (auto for known titles, per-game override) |
| Controller auto-map + per-button remap | ✅ | ✅ | ✅ | ✅ | ✅ |
| Rewind | ✅ | ✅ | ❌ | ✅ | ✅ 32 MB ring ≈ minutes of NES history (state 15.7 KB, 3 µs capture) |
| Fast-forward | ✅ | ✅ | ✅ | ✅ | ✅ 2× / 4× |
| Slow motion | ❌ | ❌ | ❌ | ✅ | ❌ → v1.1 (see §5) |
| Save states + thumbnails | ✅ | ✅ 8 slots | ✅ | ✅ | ✅ unlimited (Pro) |
| Auto-save / auto-resume | ✅ | ✅ | ✅ | ✅ | ✅ |
| Battery .sav export / import | ⚠️ | ❌ | ❌ | ⚠️ | ✅ (.sav, compatible with FCEUX/Mesen/flash carts) |
| Save sync between devices | ❌ | ⚠️ share states | ✅ Drive | ⚠️ | ✅ any synced folder (no internet permission) |
| Cheats: Game Genie 6/8 + PAR + raw | ✅ | ✅ | ⚠️ | ✅ | ✅ + .cht import (FCEUX/NES.emu and RetroArch) |
| ROM patches (IPS/BPS/UPS) | ❌ | ❌ | ❌ | ✅ | ✅ |
| Run-ahead (input lag) | ❌ | ❌ | ❌ | ✅ | ✅ |
| Tilt D-pad | ❌ | ❌ | ✅ | ❌ | ✅ |
| Library: favorites, recent, search, covers from screenshots | ⚠️ | ✅ | ✅ | ⚠️ | ✅ + clean titles ("Legend of Zelda, The (USA)" → "The Legend of Zelda") |
| Netplay / Wi-Fi multiplayer | ❌ | ✅ (phones as pads) | ❌ | ✅ | ❌ → deliberate for v1 (see §5) |
| RetroAchievements | ❌ | ❌ | ❌ | ✅ | ❌ (needs internet + account; conflicts with our no-network promise) |
| HD texture packs | ❌ | ❌ | ❌ | ✅ (Mesen) | ❌ (core supports it; needs 32-bit video path, see §5) |

## 4. Features carried over from the Den family

Everything from Mega Den / 16-Bit Den: SAF folder library with fast rescans and CRC-keyed saves,
Continue card, play time, covers from your own screenshots, favourites/recent/search, thumbnailed
states, rewind save-guard, auto-save slot, run-ahead, IPS/BPS/UPS patches, save-sync folder,
.srm/.sav backup, per-controller mappings and hotkeys, 2-player swap, layout editor (portrait and
landscape, per game), touch themes, tilt D-pad, picture size/position, Bluetooth audio mode,
audio-focus handling, Play Billing flavors (freemium one-time Pro / paid no-billing), Den family
cross-links, Open source licenses screen, edge-to-edge + predictive back, no permissions.

## 5. Gap verdict

* **Closed in this build:** every NES-specific feature the brief listed and every daily-use feature
  any competitor has (formats, FDS, VS, palettes, overscan, aspect, filters, sprite limit,
  overclock, region, turbo, Zapper, Four Score, controllers, rewind, FF, states, .sav, cheats).
* **Feasible, deferred to v1.1 (not done tonight, ranked by value):**
  1. *Slow motion* (John NESS, RetroArch): ×0.5 / ×0.25 is a small EmuLoop pacing change.
  2. *Local Wi-Fi multiplayer / phones as controllers* (Nostalgia): needs the INTERNET permission
     and a lockstep netplay layer; it changes our "no network" promise, so it should be the owner's call.
  3. *Share a save state* via the Android share sheet (Nostalgia): small.
  4. *HD packs* (FCEUmm supports Mesen packs): needs XRGB8888 frames + PNG decoding in the frontend.
* **Excluded on purpose:** RetroAchievements (account + network), .rar (license).
* **Infeasible:** none for the NES feature set; FCEUmm covers 200+ mappers, UNIF boards, FDS, VS and NSF.
