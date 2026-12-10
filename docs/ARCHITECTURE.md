# 8-Bit Den — architecture

NES / Famicom / Famicom Disk System emulator for Android, part of Quill and Cell's Den family.
Application ID `com.quillandcell.eightbitden`. Forked from Mega Den (itself from 16-Bit Den), so
the frontend is shared family code; see `DECISIONS.md` for every judgement call.

## 1. Modules

```
NES Emulator/
├─ core-fceumm/                GPLv2+ emulator core ONLY → libfceumm_libretro.so (no app code)
│   └─ src/main/cpp/CMakeLists.txt   same sources/flags as upstream's Android.mk (+ used by native-tests)
├─ third_party/libretro-fceumm/  vendored upstream + patches/0001 (applied)
├─ third_party/oboe, lz4, clownresampler
├─ app/                        the app (Kotlin + Compose) and its own native frontend
│   ├─ src/main/cpp/frontend/  portable C++ libretro host (host-tested on Linux)
│   ├─ src/main/cpp/android/   Oboe audio, GLES 3 renderer, JNI → libdenfrontend.so
│   └─ src/main/java/...       MVVM: emu/, rom/, input/, cheats/, saves/, data/db/, ui/
├─ native-tests/               desktop CMake project: core + frontend + CC0 test ROM (266 checks)
└─ tools/testrom/              6502 assembler + source of "Den Test Pattern" (CC0 NES program)
```

`libdenfrontend.so` `dlopen()`s the core and speaks only libretro (plus two optional symbols from
patch 0001). ABIs: arm64-v8a, armeabi-v7a, x86_64; 16 KB page alignment.

## 2. Native bridge

```
Kotlin EmulatorSession ──JNI──▶ jni_bridge ──▶ EmuLoop (1 thread) ──▶ retro_run()
   setButtons(port 0-4) ──▶ LibretroHost.buttons ◀── input_state (X/Y → Turbo A/B, R2 = VS coin)
   setPointer (Zapper)  ──▶ pointer x/y/pressed ◀── input_state(POINTER)
   fdsAction / fdsStatus ─▶ runFdsRequests() between frames ──▶ retro_den_fds_command/status
   pollMessage ◀────────── SET_MESSAGE(_EXT) queue ("Disk 1 Side B Inserted", BIOS errors)
 GLSurfaceView ──▶ GlRenderer (1024×512 RGB565 texture, 4 shaders) ◀── FrameBuffer (triple)
 Oboe callback ◀── AudioRing (48 kHz stereo, straight from the core: no resampling)
```

* Pacing is audio-driven at the console's rate (60.0988 Hz NTSC, 50.007 Hz PAL/Dendy), timer fallback.
* Core options the app sets: `fceumm_region`, `fceumm_palette`, `fceumm_overscan_{v_top,v_bottom,h_left,h_right}`,
  `fceumm_ntsc_filter`, `fceumm_nospritelimit`, `fceumm_overclocking`, `fceumm_sndlowpass`,
  plus fixed defaults (48 kHz, High quality, touchscreen Zapper, no crosshair, core turbo off).
* Ports (FCEUmm device ids, `emu/Devices`): 0 gamepad; 1 Zapper / gamepad / Auto; 2-3 gamepads
  with the Four Score; 4 the Famicom 4-player adapter or Auto.
* Battery saves: `RETRO_MEMORY_SAVE_RAM` ↔ `files/saves/<save name>.srm`, atomic, ~5 s after a change,
  save guard against rewinds/state loads (FDS: the disk's written data).
* Picture: `picture_rect.h` — square pixels (256×224 → 8:7), 4:3 TV, stretch; integer scale;
  NTSC-filtered frames (602 px) keep the same shape.

## 3. NES specifics (Kotlin, pure + JVM-tested)

| File | What |
|---|---|
| `rom/NesHeader.kt` | iNES 1.0 (dirty-header aware), NES 2.0 (mapper/submapper, exponent sizes, NVRAM, timing, VS/PlayChoice, default expansion device), UNIF chunks, FDS (fwNES + raw), NSF; No-Intro style CRC; region from file-name tags |
| `rom/RomFormats.kt`, `RomReader.kt`, `RomImporter.kt` | .nes .unf .unif .fds .nsf, inside .zip/.7z; .rar explained; run copy keeps the right extension |
| `rom/FdsBios.kt` | disksys.rom import: 8 KB check, strips a 16-byte header, MD5 check, atomic install |
| `emu/Palettes.kt`, `NesPalette`, `NtscFilter` | 13 palettes + generated monochrome + custom .pal (192/1536 bytes) |
| `input/Players.kt` | per-game region / Zapper / four-player adapter, known Zapper & Four Score titles |
| `input/TouchResolver.kt` | `PadBits` (B, A, Select, Start, d-pad, Turbo A/B), B/A face layout with roll zone and optional turbo row |
| `input/ControllerMapping.kt` | bottom = B, right = A, left/top = Turbo B/A, L1 flip disk, R1 coin, L2/R2 rewind/FF, L3/R3 quick load/save |
| `cheats/CheatCodes.kt`, `CheatFiles.kt` | Game Genie 6/8 (decoder identical to FCEUI_DecodeGG, plus an encoder), PAR, raw; FCEUX/NES.emu and RetroArch .cht import |
| `data/library/LibraryScanner.kt` | No-Intro title cleaning (tags stripped, ", The" moved to the front), region/kind/feature badges |

## 4. Tests

| Layer | Command | Count |
|---|---|---|
| Native core + frontend | `cmake -S native-tests -B build/nt && cmake --build build/nt -j && ctest --test-dir build/nt` | 266 checks |
| Kotlin JVM | `gradlew :app:testFreemiumDebugUnitTest :app:testPaidDebugUnitTest` | header, BIOS, palettes, cheats, cheat files, touch, ports, library, archives, patches, family |
| On device | `gradlew :app:connectedFreemiumDebugAndroidTest` | boot 256×224, 48 kHz audio, battery save, rewind, shaders, Room 1→2→3 |

The native tests boot the CC0 test ROM and check: picture 256×224 that scrolls; ~440 Hz pulse at
48 kHz; B turns the backdrop red, turbo flickers it; X/Y never reach the core; Zapper trigger turns
it green; A counts up battery RAM → atomic .srm → reloaded; no .srm for unsaved games; deterministic
states, rewind replay, save guard; Four Score ports; overscan sizes; NTSC filter 602 px; 10 palettes
differ and a custom grey nes.pal loads; sprite-limit/overclock keep timing; PAL/Dendy 50 Hz;
raw/PAR/Game Genie 6+8 (and wrong-compare) cheats; core messages; FDS 2-sided disk status, flip,
eject/insert and the missing-BIOS message.
