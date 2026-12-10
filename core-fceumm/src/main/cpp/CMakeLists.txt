# ---------------------------------------------------------------------------------------------
# libfceumm_libretro.so: the FCEUmm NES / Famicom (+ Famicom Disk System) emulator core,
# libretro port, GNU GPL v2 or later. Same sources and flags as upstream's Android build
# (jni/Android.mk + Makefile.common): HAVE_NTSC=1 (Blargg NTSC filter), RGB565 output,
# no HD texture packs. This file is also used by native-tests on a desktop.
# ---------------------------------------------------------------------------------------------
cmake_minimum_required(VERSION 3.22.1)
project(fceumm_core C)

set(FCEUMM_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/libretro-fceumm")
set(SRC "${FCEUMM_DIR}/src")
set(LRC "${SRC}/drivers/libretro/libretro-common")

file(GLOB FCEUMM_BOARDS "${SRC}/boards/*.c")
file(GLOB FCEUMM_INPUT "${SRC}/input/*.c")

add_library(fceumm_libretro SHARED
    ${FCEUMM_BOARDS}
    ${FCEUMM_INPUT}
    ${SRC}/ntsc/nes_ntsc.c
    ${SRC}/drivers/libretro/libretro.c
    ${SRC}/drivers/libretro/libretro_dipswitch.c
    ${SRC}/cart.c ${SRC}/cheat.c ${SRC}/crc32.c ${SRC}/fceu-endian.c ${SRC}/fceu-memory.c
    ${SRC}/fceu.c ${SRC}/fds.c ${SRC}/fds_apu.c ${SRC}/file.c ${SRC}/filter.c ${SRC}/general.c
    ${SRC}/input.c ${SRC}/md5.c ${SRC}/nsf.c ${SRC}/palette.c ${SRC}/ppu.c ${SRC}/sound.c
    ${SRC}/state.c ${SRC}/video.c ${SRC}/vsuni.c ${SRC}/ines.c ${SRC}/unif.c ${SRC}/x6502.c
    ${LRC}/compat/compat_posix_string.c ${LRC}/compat/compat_snprintf.c
    ${LRC}/compat/compat_strcasestr.c ${LRC}/compat/compat_strl.c ${LRC}/compat/fopen_utf8.c
    ${LRC}/encodings/encoding_utf.c ${LRC}/file/file_path.c ${LRC}/file/file_path_io.c
    ${LRC}/streams/file_stream.c ${LRC}/streams/file_stream_transforms.c
    ${LRC}/string/stdstring.c ${LRC}/time/rtime.c ${LRC}/vfs/vfs_implementation.c)

target_include_directories(fceumm_libretro PRIVATE
    ${SRC}/drivers/libretro ${LRC}/include ${SRC} ${SRC}/input ${SRC}/boards ${SRC}/ntsc)
target_compile_definitions(fceumm_libretro PRIVATE
    __LIBRETRO__ PATH_MAX=1024 FCEU_VERSION_NUMERIC=9900 FRONTEND_SUPPORTS_RGB565
    HAVE_NTSC_FILTER PSS_STYLE=1 GIT_VERSION=" fb919fb")
set_target_properties(fceumm_libretro PROPERTIES C_STANDARD 99 C_VISIBILITY_PRESET hidden)
# The 6502 / PPU interpreters are the hot paths. Old C code: keep the warnings quiet.
target_compile_options(fceumm_libretro PRIVATE -O3 -fno-strict-aliasing -w)
target_link_libraries(fceumm_libretro m)

# Only the libretro API is exported.
if(NOT APPLE)
  target_link_options(fceumm_libretro PRIVATE
      "-Wl,--version-script=${SRC}/drivers/libretro/link.T"
      # 16 KB page-size alignment, required for Play uploads targeting Android 15+.
      "-Wl,-z,max-page-size=16384")
endif()
