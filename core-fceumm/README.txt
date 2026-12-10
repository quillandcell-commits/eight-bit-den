core-fceumm
===========

This module builds ONE thing: libfceumm_libretro.so, the FCEUmm NES / Famicom / Famicom Disk
System emulator core (libretro port), from ../third_party/libretro-fceumm.

* License: GNU GPL v2 or later (../third_party/libretro-fceumm/Copying). The app as a whole is
  GPLv3 or later (../LICENSE); see docs/DECISIONS.md D2.
* Upstream: https://github.com/libretro/libretro-fceumm (commit fb919fb6fa881aaa6279b765d480220579e5c606)
* Our only change: ../third_party/patches/0001-den-fds-control.patch (disk drive status/control).
* No ROMs, no BIOS (disksys.rom) and no box art are in this repository.

The app never links against this library: its JNI frontend (app/src/main/cpp) opens it with
dlopen() and uses only the libretro C API (+ the two patch functions, looked up optionally).
The same CMakeLists.txt is used by native-tests on a desktop.
