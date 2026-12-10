# 8-Bit Den — engineering decisions

Made on Dec 10, 2026 while the owner was at work ("make strong, sensible decisions"). Each
entry says what was decided, why, and how to undo it.

## D1. Name and package: **8-Bit Den**, `com.quillandcell.eightbitden`
* Sits next to **16-Bit Den** in the family and says what it plays without a Nintendo trademark
  ("NES", "Nintendo", "Famicom" stay out of the name, icon, package and family badge — the family
  test `DenFamilyTest.familyIsConsistent` enforces it).
* Rename the *name* in `res/values/strings.xml` + `Brand.kt`; never change the applicationId after publishing.
* Icon: original vector art — the Den house in light console grey, slate-blue roof, black stripe,
  a flat two-button pad in the window. No Nintendo logos or controller trade dress.

## D2. Core: **FCEUmm** (libretro), GPLv2-or-later → app is **GPLv3-or-later**
* As the brief asked. Upstream `github.com/libretro/libretro-fceumm` @ `fb919fb6fa881aaa6279b765d480220579e5c606` (Nov 22, 2026),
  vendored complete in `third_party/libretro-fceumm` (minus .git/.github).
* Licence audit: core files are GPLv2+; `nes_ntsc` LGPL 2.1+; `md5.c` "GPL"; emu2413 permissive;
  libretro-common MIT. No non-commercial clause anywhere (grep for "commercial" finds only an
  MMC5 code comment).
* Oboe (Apache-2.0) is GPLv2-*incompatible* but GPLv3-compatible, so the combined app uses the
  core's "or later" option: the whole app is GPLv3+, the core stays GPLv2+ in its own folder,
  and the Licenses screen shows both full texts (GPLv2 as requested) plus Apache-2.0 and NOTICES.
* Built like upstream's Android.mk: `HAVE_NTSC_FILTER`, RGB565, `-O3`, no HD packs.
  Isolated in `:core-fceumm`; the app only `dlopen()`s `libfceumm_libretro.so`.

## D3. One core patch (`third_party/patches/0001-den-fds-control.patch`)
FCEUmm has no libretro disk-control interface (RetroArch users press L/R). The patch adds two
exported functions to `fds.c` (`retro_den_fds_status`, `retro_den_fds_command`) so the app can
show "Disk 1 side A", Flip / Eject / Insert. "Flip" ejects, waits 30 frames so the game sees an
empty drive, then inserts the next side (games that check for the swap otherwise miss it).
Native-tested with a blank two-sided disk and a stand-in BIOS generated at test time.

## D4. Frontend reused from Mega Den (fork), not rewritten
Same Kotlin/Compose app, Room library, billing flavors, saves, rewind, layouts and Den family code.
Changed: core options (`fceumm_*`), 5 input ports (Four Score + Famicom expansion), Zapper on the
pointer device, turbo with an adjustable rate and dedicated Turbo A/B (libretro X/Y, never passed to the
core), VS coin (R2 pulse), FDS drive control, core on-screen messages forwarded to the snackbar,
1024×512 texture (NTSC filter is 602 px wide), NES picture maths (4:3 / 8:7 square pixels).
The libretro.h header was updated to FCEUmm's copy (needed for the message-interface v1).

## D5. Defaults
Palette **NTSC composite** (FirebrandX "Composite Direct"), crop 8 lines top/bottom **on**, sides off,
sprite limit **on** (accurate) and overclock **off** (both one tap away), audio 48 kHz "High" quality,
RF filter off, Zapper/Four Score **Auto** (NES 2.0 header or known-title list), region Auto,
turbo 15 presses/s, Turbo A/B touch buttons shown.

## D6. Monochrome and custom palettes
FCEUmm reads a custom palette only from `<system>/nes.pal`, and only if it existed when the game
loaded. The app always keeps an `nes.pal` there (grey-scale, or the player's imported file) and,
when the palette changes mid-game, briefly switches the core away and back so the file is re-read.

## D7. Room schema v3
New nullable per-game columns `palette, crop_sides, ntsc_filter, no_sprite_limit, overclock`
(AutoMigration 2→3; `crop_overscan` now means top/bottom). Region / Zapper / Four Score per game
stay in SharedPreferences (`ports_<save name>`, format `nes1,…`).

## D8. Pro gating (same pattern as the family)
Free: every game, all palettes, overscan, sprite limit, overclock, region, turbo, Zapper, Four Score,
FDS, 1 state slot + auto-save. **Pro**: rewind, fast-forward, CRT/LCD shaders **and the NTSC signal
filter**, unlimited states, cheats, save export/backup. The paid flavor has everything and no billing library.

## D9. Things deliberately left out of v1
RAR (license), RetroAchievements and Wi-Fi play (need the network; owner's call), HD packs
(needs a 32-bit video path), slow motion (small, v1.1). See COMPETITORS.md §5.

## D10. Verification limits today
The Windows PC was locked, so Gradle could not run from here. Native code (core + frontend) was
built and tested on Linux (266 checks pass). The Kotlin port was reviewed by hand; first Gradle
build is the first item in HANDOFF.md.
