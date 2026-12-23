# 8-Bit Den

A modern, ad-free 8-bit console (NES / Famicom / Famicom Disk System) emulator for Android, built
on the **FCEUmm** libretro core. By Quill and Cell LLC. Licensed under the **GNU GPL v3 or later**
(see `LICENSE`; the core itself is GPLv2 or later). Part of the Den family (Cartridge Den, DS Den,
16-Bit Den, Mega Den, Disc Den, Den64).

* Bring your own files: no games, no Disk System BIOS (disksys.rom) and no box art are included.
* No ads, no tracking, no accounts. The internet is used only for optional cover-art downloads (game name in an HTTPS image request).

Read first: [`HANDOFF.md`](HANDOFF.md) · architecture: [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) ·
decisions: [`docs/DECISIONS.md`](docs/DECISIONS.md) · competitors and gaps: [`docs/COMPETITORS.md`](docs/COMPETITORS.md) ·
store listing: [`docs/STORE_LISTING.md`](docs/STORE_LISTING.md).

## Build

Open the folder in Android Studio (AGP 9.0.1, Gradle 9.1, NDK + CMake 3.22.1) and run `app`
(`paidDebug` or `freemiumDebug`). Release: `gradlew bundlePaidRelease`.
Or double-click `run.bat` (runs `tools\job.bat`: unit tests + all APKs + the AAB, log in `run.log`).

## Tests

| What | How |
|---|---|
| Kotlin JVM tests | `gradlew :app:testFreemiumDebugUnitTest :app:testPaidDebugUnitTest` |
| On a device | `gradlew :app:connectedFreemiumDebugAndroidTest` |
| Native core + frontend (Linux/macOS/WSL) | `cmake -S native-tests -B build/nt && cmake --build build/nt -j && ctest --test-dir build/nt` |

The test ROM (`app/src/main/assets/testrom/den_test_pattern.nes`) is our own homebrew, generated
by `tools/testrom/make_test_rom.py` (a tiny 6502 assembler, no toolchain needed), released as CC0.

"Nintendo", "NES" and "Famicom" are trademarks of Nintendo. This project is not affiliated with
or endorsed by Nintendo.
