third_party/libretro-fceumm
---------------------------
FCEUmm, an NES / Famicom / Famicom Disk System emulator (FCE Ultra family), libretro port.
GNU General Public License v2 or later (see libretro-fceumm/Copying).

  Upstream:  https://github.com/libretro/libretro-fceumm
  Commit:    fb919fb6fa881aaa6279b765d480220579e5c606 (Nov 22, 2026)
  Included:  everything except .git and .github (complete corresponding source).
  Patched (already applied to the copy here):
    patches/0001-den-fds-control.patch  adds retro_den_fds_status / retro_den_fds_command to
                                        src/fds.c so the app can show and drive the disk drive.
    patches/0002-den-fds-auto-switch-fast-load.patch  adds automatic disk side switching (BIOS
                                        $E445 disk-ID check, Mesen's approach), a "drive busy"
                                        signal for fast disk loading, and direct side insert.
    patches/0003-den-fds-save-after-cartridge.patch  src/drivers/libretro/libretro.c: a disk
                                        game opened after a battery cartridge reported that
                                        cartridge's stale (freed) 8 KB save as its own.
  Licences inside: FCEUmm (GPLv2+), nes_ntsc (LGPL 2.1+), md5.c (GPL), emu2413 (permissive),
  libretro-common (MIT). No non-commercial terms.

  To update: copy a newer upstream over this folder (minus .git), re-apply patches/0001, 0002 and 0003, run
  native-tests, update the commit here and in app/src/main/assets/licenses/NOTICES.txt.

third_party/clownresampler
--------------------------
clownresampler (windowed-sinc resampler), Zero-Clause BSD. Used by the app's frontend only when a
core produces an unusual audio rate (FCEUmm is set to 48 kHz, so it is normally idle).

third_party/oboe
----------------
Google's Oboe audio library, Apache License 2.0. Version 1.10.0 (commit
a81bb9f87d4105b84b682685d3bfbb5beca371d1). Built from source by app/src/main/cpp/CMakeLists.txt
(AGP's Prefab tool fails under Android Studio's bundled JDK 25).

third_party/lz4
---------------
LZ4 compression (rewind history), BSD 2-Clause. Version 1.10.0.
