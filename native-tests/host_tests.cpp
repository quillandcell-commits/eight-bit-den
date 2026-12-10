// 8-Bit Den - host tests for the native frontend + FCEUmm core.
// Copyright (C) 2026 Quill and Cell LLC. Licensed under the GNU GPL v3 or later (see LICENSE).
//
// Usage: den_host_tests <path/to/libfceumm_libretro.so> <path/to/den_test_pattern.nes> <scratch dir>
#include <sys/stat.h>

#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <functional>
#include <string>
#include <thread>
#include <vector>
#include <algorithm>

#include "audio_gain.h"
#include "audio_resampler.h"
#include "audio_ring.h"
#include "emu_loop.h"
#include "frame_buffer.h"
#include "libretro_host.h"
#include "picture_rect.h"
#include "rewind_buffer.h"

using namespace den;

namespace {
int g_failures = 0;
int g_checks = 0;

#define CHECK(cond, ...)                                                    \
    do {                                                                    \
        ++g_checks;                                                         \
        if (!(cond)) {                                                      \
            ++g_failures;                                                   \
            std::fprintf(stderr, "  FAIL %s:%d: %s -- ", __FILE__, __LINE__, #cond); \
            std::fprintf(stderr, __VA_ARGS__);                              \
            std::fprintf(stderr, "\n");                                     \
        }                                                                   \
    } while (0)

void runTest(const char* name, const std::function<void()>& fn) {
    const int before = g_failures;
    std::fprintf(stderr, "[ RUN  ] %s\n", name);
    fn();
    std::fprintf(stderr, "[ %s ] %s\n", g_failures == before ? " OK " : "FAIL", name);
}

uint64_t frameHash(const Frame& f) {
    uint64_t h = 1469598103934665603ull;  // FNV-1a
    for (int i = 0; i < f.width * f.height; ++i) {
        h ^= f.pixels[i];
        h *= 1099511628211ull;
    }
    return h;
}

// The test ROM's backdrop colours (NES $16 red with B held, $1A green with the Zapper trigger)
// in RGB565, whatever the palette's exact shade: red / green clearly dominate. No tile uses them.
bool isRed(uint16_t p) {
    const int r = ((p >> 11) & 31) * 255 / 31, g = ((p >> 5) & 63) * 255 / 63, b = (p & 31) * 255 / 31;
    return r > 140 && g < 100 && b < 90;
}
bool isGreen(uint16_t p) {
    const int r = ((p >> 11) & 31) * 255 / 31, g = ((p >> 5) & 63) * 255 / 63, b = (p & 31) * 255 / 31;
    return g > 110 && r < 90 && b < 90;
}
double fraction(const Frame& f, bool (*pred)(uint16_t)) {
    int n = 0;
    for (int i = 0; i < f.width * f.height; ++i) n += pred(f.pixels[i]);
    return (f.width * f.height) != 0 ? double(n) / (f.width * f.height) : 0.0;
}
double redFraction(const Frame& f) { return fraction(f, isRed); }
double greenFraction(const Frame& f) { return fraction(f, isGreen); }

// A NES Game Genie code (6 letters, or 8 with a compare value) for [addr] = [val].
std::string gameGenie(uint16_t addr, uint8_t val, int cmp = -1) {
    static const char* kLetters = "APZLGITYEOXUKSVN";
    int n[8];
    n[0] = (val & 7) | ((val >> 4) & 8);
    n[1] = ((val >> 4) & 7) | ((addr >> 4) & 8);
    n[2] = ((addr >> 4) & 7) | (cmp >= 0 ? 8 : 0);
    n[3] = ((addr >> 12) & 7) | (addr & 8);
    n[4] = (addr & 7) | ((addr >> 8) & 8);
    n[5] = ((addr >> 8) & 7) | ((cmp >= 0 ? cmp : val) & 8);
    std::string out;
    if (cmp < 0) {
        for (int i = 0; i < 6; ++i) out += kLetters[n[i]];
        return out;
    }
    n[6] = (cmp & 7) | ((cmp >> 4) & 8);
    n[7] = ((cmp >> 4) & 7) | (val & 8);
    for (int i = 0; i < 8; ++i) out += kLetters[n[i]];
    return out;
}

int distinctColors(const Frame& f) {
    std::vector<bool> seen(65536, false);
    int n = 0;
    for (int i = 0; i < f.width * f.height; ++i) {
        if (!seen[f.pixels[i]]) { seen[f.pixels[i]] = true; ++n; }
    }
    return n;
}

struct AudioStats { size_t frames; double rms; int zeroCrossings; };

AudioStats drainAudio(AudioRing& ring) {
    std::vector<int16_t> buf(4096 * 2);
    AudioStats s{0, 0.0, 0};
    double sumSq = 0;
    int16_t prev = 0;
    for (;;) {
        size_t n = ring.read(buf.data(), 4096);
        for (size_t i = 0; i < n; ++i) {
            const int16_t l = buf[i * 2];
            sumSq += double(l) * l;
            if ((prev < 0 && l >= 0) || (prev >= 0 && l < 0)) ++s.zeroCrossings;
            prev = l;
        }
        s.frames += n;
        if (n < 4096) break;
    }
    s.rms = s.frames ? std::sqrt(sumSq / s.frames) : 0.0;
    return s;
}

const Frame* runFrames(LibretroHost& host, int n) {
    const Frame* latest = nullptr;
    for (int i = 0; i < n; ++i) {
        host.runFrame();
        if (const Frame* f = host.frames().acquireNewest()) latest = f;
    }
    return latest ? latest : &host.frames().frontFrame();
}

bool readFile(const std::string& path, std::vector<uint8_t>& out) {
    std::ifstream in(path, std::ios::binary);
    if (!in) return false;
    out.assign(std::istreambuf_iterator<char>(in), {});
    return true;
}
}  // namespace

int main(int argc, char** argv) {
    if (argc < 4) {
        std::fprintf(stderr, "usage: %s <core.so> <test.nes> <scratch dir>\n", argv[0]);
        return 2;
    }
    const std::string corePath = argv[1];
    const std::string romPath = argv[2];
    const std::string scratch = argv[3];
    const std::string saveDir = scratch + "/saves";
    mkdir(scratch.c_str(), 0755);
    mkdir(saveDir.c_str(), 0755);
    std::remove((saveDir + "/den_test_pattern.srm").c_str());

    // ---------------- pure data-structure tests ---------------------------------------------
    runTest("Picture placement: aspect, integer scale, stretch, size and position", [] {
        // Landscape 2400x1080, 256x224 frame (overscan cropped), square pixels, integer: scale
        // floor(1080/224)=4 -> 1024x896, centred.
        PictureRect r = computePictureRect(2400, 1080, 256, 224, AspectMode::PixelPerfect8x7, true, 100, 0.5f);
        CHECK(r.w == 1024 && r.h == 896, "8:7 integer %dx%d", r.w, r.h);
        CHECK(r.x == 688 && r.top == 92, "centred at %d,%d", r.x, r.top);
        CHECK(computePictureRect(2400, 1080, 256, 224, AspectMode::PixelPerfect8x7, true, 100, 0.f).top == 0, "top");
        CHECK(computePictureRect(2400, 1080, 256, 224, AspectMode::PixelPerfect8x7, true, 100, 1.f).top == 184, "bottom");
        // 4:3 without integer scaling fills the height.
        r = computePictureRect(2400, 1080, 256, 224, AspectMode::Crt4x3, false, 100, 0.5f);
        CHECK(r.h == 1080 && r.w == 1440, "4:3 %dx%d", r.w, r.h);
        // Full 240 lines at 4:3: still 4:3.
        r = computePictureRect(2400, 1080, 256, 240, AspectMode::Crt4x3, false, 100, 0.5f);
        CHECK(r.h == 1080 && r.w == 1440, "4:3 240 lines %dx%d", r.w, r.h);
        // Side overscan cropped (240 wide): 4:3 narrows by the same share instead of stretching.
        r = computePictureRect(2400, 1080, 240, 224, AspectMode::Crt4x3, false, 100, 0.5f);
        CHECK(r.h == 1080 && r.w == 1350, "4:3 side-cropped %dx%d", r.w, r.h);
        // NTSC filter output (602 wide) has the same shape as the 256-wide picture.
        r = computePictureRect(2400, 1080, 602, 224, AspectMode::Crt4x3, false, 100, 0.5f);
        CHECK(r.h == 1080 && r.w == 1440, "NTSC filter 4:3 %dx%d", r.w, r.h);
        r = computePictureRect(2400, 1080, 602, 224, AspectMode::PixelPerfect8x7, false, 100, 0.5f);
        CHECK(r.h == 1080 && std::abs(r.w - 1234) <= 1, "NTSC filter square pixels %dx%d", r.w, r.h);
        // Stretch: whole screen in landscape, integer scaling ignored.
        r = computePictureRect(2400, 1080, 256, 224, AspectMode::Stretch, true, 100, 0.5f);
        CHECK(r.x == 0 && r.top == 0 && r.w == 2400 && r.h == 1080, "stretch landscape %d,%d %dx%d", r.x, r.top, r.w, r.h);
        // Stretch in portrait: full width, 4:3 tall, at the top by default.
        r = computePictureRect(1080, 2400, 256, 224, AspectMode::Stretch, false, 100, 0.f);
        CHECK(r.w == 1080 && r.h == 810 && r.top == 0, "stretch portrait %dx%d top %d", r.w, r.h, r.top);
        // Portrait 8:7 at the top.
        r = computePictureRect(1080, 2400, 256, 224, AspectMode::PixelPerfect8x7, false, 100, 0.f);
        CHECK(r.w == 1080 && r.h == 945 && r.top == 0, "portrait 8:7 %dx%d", r.w, r.h);
        // Size 50 % (and out-of-range values clamp).
        r = computePictureRect(2400, 1080, 256, 224, AspectMode::Crt4x3, false, 50, 0.5f);
        CHECK(r.h == 540, "50%% height %d", r.h);
        CHECK(computePictureRect(2400, 1080, 256, 224, AspectMode::Crt4x3, false, 10, 0.5f).h == 540, "size clamps at 50");
        CHECK(computePictureRect(2400, 1080, 256, 224, AspectMode::Crt4x3, false, 100, 7.f).top == 0, "full height: no free space");
        CHECK(computePictureRect(0, 0, 256, 224, AspectMode::Crt4x3, false, 100, 0.5f).w == 0, "no surface yet");
    });

    runTest("Game volume: squared curve, mute, full volume untouched", [] {
        CHECK(volumeToGainQ15(100) == 32768 && volumeToGainQ15(0) == 0, "ends");
        CHECK(volumeToGainQ15(50) == 8192, "50%% -> quarter gain, got %d", volumeToGainQ15(50));
        CHECK(volumeToGainQ15(150) == 32768 && volumeToGainQ15(-3) == 0, "clamped");
        int16_t s[4] = {1000, -1000, 32767, -32768};
        applyGainQ15(s, 4, 32768);
        CHECK(s[0] == 1000 && s[3] == -32768, "100%% must not change samples");
        applyGainQ15(s, 4, 16384);
        CHECK(s[0] == 500 && s[1] == -500 && s[2] == 16383 && s[3] == -16384, "half gain %d %d %d %d", s[0], s[1], s[2], s[3]);
        applyGainQ15(s, 4, 0);
        CHECK(s[0] == 0 && s[2] == 0, "mute");
    });

    runTest("AudioRing keeps order, pads underruns with silence, drops overflow", [] {
        AudioRing ring(8);
        CHECK(ring.capacityFrames() == 8, "capacity %zu", ring.capacityFrames());
        int16_t in[20];
        for (int i = 0; i < 20; ++i) in[i] = int16_t(i + 1);
        CHECK(ring.write(in, 10) == 8, "should accept only 8 frames");
        CHECK(ring.droppedFrames() == 2, "dropped %llu", (unsigned long long)ring.droppedFrames());
        int16_t out[24] = {};
        CHECK(ring.read(out, 12) == 8, "should read 8");
        CHECK(out[0] == 1 && out[1] == 2 && out[15] == 16, "order broken");
        CHECK(out[16] == 0 && out[23] == 0, "underrun not silent");
        CHECK(ring.underrunFrames() == 4, "underrun count");
    });

    runTest("FrameBuffer hands the newest frame to the reader exactly once", [] {
        FrameBuffer fb;
        CHECK(fb.acquireNewest() == nullptr, "nothing published yet");
        fb.backFrame().width = 1; fb.publish();
        fb.backFrame().width = 2; fb.publish();
        const Frame* f = fb.acquireNewest();
        CHECK(f && f->width == 2 && f->serial == 2, "expected newest frame");
        CHECK(fb.acquireNewest() == nullptr, "same frame returned twice");
        fb.backFrame().width = 3; fb.publish();
        f = fb.acquireNewest();
        CHECK(f && f->width == 3, "third frame");
    });

    runTest("FrameBuffer::newestPublished finds the last published frame from the writer side", [] {
        FrameBuffer fb;
        CHECK(fb.newestPublished() == nullptr, "nothing published yet");
        fb.backFrame().width = 7; fb.publish();
        CHECK(fb.newestPublished() && fb.newestPublished()->width == 7, "first frame");
        fb.backFrame().width = 8; fb.publish();
        (void)fb.acquireNewest();                // the reader takes frame 8 to the front
        fb.backFrame().width = 9;                // being drawn, not yet published
        CHECK(fb.newestPublished() && fb.newestPublished()->width == 8, "must not return the unpublished back frame");
        fb.publish();
        CHECK(fb.newestPublished() && fb.newestPublished()->width == 9, "after publishing 9");
    });

    runTest("AudioResampler: 223.7 kHz -> 48 kHz keeps the tone's pitch and level, in any chunking", [] {
        AudioResampler rs;
        rs.configure(223721.0, 48000.0);
        CHECK(rs.active(), "should be active");
        // 1 s of a 440 Hz sine at 223.7 kHz, fed in uneven chunks like a core does per frame.
        const int inFrames = 223721;
        std::vector<int16_t> in(inFrames * 2);
        for (int i = 0; i < inFrames; ++i) {
            const int16_t v = int16_t(8000.0 * std::sin(2.0 * M_PI * 440.0 * i / 223721.0));
            in[i * 2] = v; in[i * 2 + 1] = int16_t(-v);
        }
        std::vector<int16_t> all, part;
        size_t pos = 0; int chunk = 3733;
        while (pos < size_t(inFrames)) {
            const size_t n = std::min<size_t>(chunk, inFrames - pos);
            rs.process(&in[pos * 2], n, part);
            all.insert(all.end(), part.begin(), part.end());
            pos += n; chunk = chunk == 3733 ? 3734 : 3733;
        }
        const size_t outFrames = all.size() / 2;
        int crossings = 0; double sumSq = 0; bool mirrored = true;
        for (size_t i = 1000; i < outFrames; ++i) {
            const int16_t a = all[(i - 1) * 2], b = all[i * 2];
            if ((a < 0) != (b < 0)) ++crossings;
            sumSq += double(b) * b;
            if (std::abs(all[i * 2] + all[i * 2 + 1]) > 2) mirrored = false;
        }
        const double rms = std::sqrt(sumSq / double(outFrames - 1000));
        std::fprintf(stderr, "       %zu output frames, %d crossings, rms %.0f\n", outFrames, crossings, rms);
        CHECK(outFrames > 47800 && outFrames <= 48000, "output frames %zu", outFrames);
        CHECK(crossings > 845 && crossings < 890, "pitch drifted: %d crossings (expect ~870)", crossings);
        CHECK(rms > 5400 && rms < 5900, "level %.0f (expect ~5657)", rms);
        CHECK(mirrored, "channels mixed up");
        AudioResampler same;
        same.configure(48000.0, 48000.0);
        CHECK(!same.active(), "48k -> 48k needs no conversion");
    });

    runTest("Turbo: adjustable rate; X / Y are Turbo A / Turbo B and never reach the core", [] {
        const uint32_t held = kPadB | kPadA, turbo = kPadB;
        int on = 0;
        for (uint64_t f = 0; f < 8; ++f) {
            uint32_t m = LibretroHost::applyTurbo(held, turbo, f);
            CHECK(m & kPadA, "non-turbo A released on frame %llu", (unsigned long long)f);
            if (m & kPadB) ++on;
        }
        CHECK(on == 4, "B pressed on %d of 8 frames", on);
        CHECK(LibretroHost::applyTurbo(held, turbo, 0) & kPadB, "frames 0-1 pressed");
        CHECK(!(LibretroHost::applyTurbo(held, turbo, 2) & kPadB), "frames 2-3 released");
        CHECK(LibretroHost::applyTurbo(0, turbo, 0) == 0, "nothing held, nothing pressed");
        // Rate 1 = 30 presses a second, rate 4 = 7.5.
        CHECK(!(LibretroHost::applyTurbo(kPadB, kPadB, 1, 1) & kPadB) && (LibretroHost::applyTurbo(kPadB, kPadB, 2, 1) & kPadB), "period 1");
        CHECK((LibretroHost::applyTurbo(kPadB, kPadB, 3, 4) & kPadB) && !(LibretroHost::applyTurbo(kPadB, kPadB, 4, 4) & kPadB), "period 4");
        // Dedicated Turbo A (X) / Turbo B (Y) buttons.
        int aOn = 0, bOn = 0;
        for (uint64_t f = 0; f < 12; ++f) {
            const uint32_t m = LibretroHost::applyTurbo(kPadX | kPadY, 0, f, 3);
            CHECK(!(m & (kPadX | kPadY)), "X/Y leaked to the core on frame %llu", (unsigned long long)f);
            aOn += (m & kPadA) != 0;
            bOn += (m & kPadB) != 0;
        }
        CHECK(aOn == 6 && bOn == 6, "turbo A %d / turbo B %d of 12 frames", aOn, bOn);
        CHECK(LibretroHost::applyTurbo(kPadA | kPadX, 0, 3, 3) & kPadA, "a held A stays pressed during turbo A's off frames");
    });

    runTest("RewindBuffer steps back through exact past states, within its byte budget", [] {
        const size_t kSize = 300000;
        std::vector<std::vector<uint8_t>> history;
        std::vector<uint8_t> state(kSize, 0);
        RewindBuffer rb(64 * 1024);
        uint32_t seed = 12345;
        for (int i = 0; i < 200; ++i) {
            for (int k = 0; k < 500; ++k) {  // a few hundred bytes change per "frame"
                seed = seed * 1664525u + 1013904223u;
                state[seed % kSize] = uint8_t(seed >> 24);
            }
            history.push_back(state);
            rb.push(state.data(), state.size());
        }
        CHECK(rb.bytesUsed() <= rb.byteBudget(), "over budget: %zu", rb.bytesUsed());
        const size_t kept = rb.snapshotsAvailable();
        std::fprintf(stderr, "       64 KB budget keeps %zu of 199 deltas (%.0f bytes each)\n", kept, double(rb.bytesUsed()) / kept);
        CHECK(kept > 0 && kept < 199, "eviction didn't happen (%zu)", kept);
        bool exact = true;
        for (size_t step = 1; step <= kept; ++step) {
            const uint8_t* p = nullptr; size_t n = 0;
            if (!rb.stepBack(p, n) || n != kSize || std::memcmp(p, history[history.size() - 1 - step].data(), kSize) != 0) {
                exact = false; break;
            }
        }
        CHECK(exact, "a rewound state differs from the original");
        const uint8_t* p = nullptr; size_t n = 0;
        CHECK(!rb.stepBack(p, n), "stepped past the oldest snapshot");
    });

    // ---------------- core + frontend ------------------------------------------------------
    LibretroHost& host = LibretroHost::get();
    host.setDirectories(scratch, saveDir);
    std::string error;
    bool opened = host.openCore(corePath, error);
    runTest("FCEUmm core opens through dlopen", [&] {
        CHECK(opened, "%s", error.c_str());
    });
    if (!opened) return 1;

    bool loaded = host.loadGame(romPath, error);
    runTest("homebrew test ROM loads (NTSC)", [&] {
        CHECK(loaded, "%s", error.c_str());
        CHECK(std::fabs(host.fps() - 60.0988) < 0.01, "fps %.4f (expected NTSC ~60.10)", host.fps());
        CHECK(host.coreSampleRate() == 48000.0 && host.sampleRate() == 48000.0, "core %.0f Hz, output %.0f Hz (expected 48000, no resampling)", host.coreSampleRate(), host.sampleRate());
        std::fprintf(stderr, "       %.4f fps, core %.0f Hz -> %.0f Hz\n", host.fps(), host.coreSampleRate(), host.sampleRate());
    });
    if (!loaded) return 1;

    runTest("NO SAVE CLUTTER: a game that never wrote battery RAM gets no .srm", [&] {
        runFrames(host, 10);
        CHECK(host.flushSram(), "flushSram unsupported");
        std::vector<uint8_t> srm;
        CHECK(!readFile(saveDir + "/den_test_pattern.srm", srm), ".srm written although nothing was saved");
    });

    runTest("VIDEO: boots, draws the pattern (256x224, overscan cropped), picture scrolls", [&] {
        const Frame* f = runFrames(host, 120);
        std::fprintf(stderr, "       frame size %dx%d, %d colors\n", f->width, f->height, distinctColors(*f));
        CHECK(f->width == 256 && f->height == 224, "frame %dx%d", f->width, f->height);
        CHECK(distinctColors(*f) >= 3, "only %d colors: picture is blank", distinctColors(*f));
        const uint64_t h1 = frameHash(*f);
        const Frame* f2 = runFrames(host, 1);
        CHECK(frameHash(*f2) != h1, "consecutive frames identical: game not running");
        CHECK(host.framesRun() == 131, "framesRun %llu", (unsigned long long)host.framesRun());
    });

    runTest("AUDIO: the APU plays a ~440 Hz square wave at 48 kHz; PCM is valid stereo", [&] {
        drainAudio(host.audio());
        AudioStats s{0, 0.0, 0};
        double sumSq = 0;
        for (int i = 0; i < 60; ++i) {
            runFrames(host, 1);
            AudioStats part = drainAudio(host.audio());
            s.frames += part.frames;
            s.zeroCrossings += part.zeroCrossings;
            sumSq += part.rms * part.rms * double(part.frames);
        }
        s.rms = s.frames ? std::sqrt(sumSq / double(s.frames)) : 0.0;
        const double expected = host.sampleRate() * 60.0 / host.fps();
        std::fprintf(stderr, "       %zu frames, rms %.0f, %d zero crossings\n", s.frames, s.rms, s.zeroCrossings);
        CHECK(std::isfinite(s.rms), "rms is not a number");
        CHECK(std::fabs(double(s.frames) - expected) < expected * 0.05, "got %zu audio frames, expected ~%.0f", s.frames, expected);
        CHECK(s.rms > 300.0, "rms %.1f: silent", s.rms);
        CHECK(s.zeroCrossings > 700 && s.zeroCrossings < 1100, "%d crossings (expect ~880 for 440 Hz)", s.zeroCrossings);
    });

    runTest("INPUT: holding B turns the background red; turbo flickers it", [&] {
        CHECK(redFraction(*runFrames(host, 2)) < 0.01, "red before pressing B");
        host.setButtons(0, kPadB);
        const double red = redFraction(*runFrames(host, 3));
        CHECK(red > 0.04, "only %.3f red while B held", red);
        host.setButtons(0, 0);
        CHECK(redFraction(*runFrames(host, 3)) < 0.01, "still red after release");

        host.setTurbo(kPadB);
        host.setButtons(0, kPadB);
        int redFrames = 0, plainFrames = 0;
        for (int i = 0; i < 16; ++i) (redFraction(*runFrames(host, 1)) > 0.04 ? redFrames : plainFrames)++;
        host.setButtons(0, 0);
        host.setTurbo(0);
        runFrames(host, 3);
        CHECK(redFrames >= 4 && plainFrames >= 4, "turbo B: %d red / %d plain frames", redFrames, plainFrames);
    });

    // Index of the battery-RAM byte the test ROM's "in-game save" changes (found by diffing).
    int saveIndex = -1;
    const std::string srm = saveDir + "/den_test_pattern.srm";
    auto diskByte = [&]() -> int { std::vector<uint8_t> b; return saveIndex >= 0 && readFile(srm, b) && int(b.size()) > saveIndex ? b[saveIndex] : -1; };
    auto memByte = [&]() -> int { auto v = host.sramSnapshot(); return saveIndex >= 0 && int(v.size()) > saveIndex ? v[saveIndex] : -1; };

    runTest("SAVE: holding A writes battery RAM; it is flushed to <game>.srm atomically", [&] {
        const std::vector<uint8_t> before = host.sramSnapshot();
        CHECK(!before.empty(), "no battery RAM exposed (RETRO_MEMORY_SAVE_RAM)");
        host.setButtons(0, kPadA); runFrames(host, 3); host.setButtons(0, 0); runFrames(host, 2);
        const std::vector<uint8_t> after = host.sramSnapshot();
        for (size_t i = 0; i < std::min(before.size(), after.size()); ++i)
            if (before[i] != after[i]) { saveIndex = int(i); break; }
        std::fprintf(stderr, "       battery RAM %zu bytes, save byte at index %d\n", after.size(), saveIndex);
        CHECK(saveIndex >= 0, "pressing A didn't change battery RAM");
        CHECK(host.flushSram(), "flushSram failed");
        std::vector<uint8_t> file;
        CHECK(readFile(srm, file), "no .srm written in %s", saveDir.c_str());
        CHECK(file == after, ".srm doesn't match battery RAM (%zu bytes)", file.size());
        std::vector<uint8_t> t;
        CHECK(!readFile(srm + ".tmp", t), "temporary .srm.tmp left behind");
    });

    runTest("SAVE: the .srm is loaded back into battery RAM when the game starts again", [&] {
        const int saved = memByte();
        host.unloadGame();
        std::string err;
        CHECK(host.loadGame(romPath, err), "reload: %s", err.c_str());
        CHECK(memByte() == saved && saved >= 0, "battery RAM after reload %d, saved %d", memByte(), saved);
        runFrames(host, 5);
        CHECK(memByte() == saved, "game start wiped battery RAM (%d)", memByte());
    });

    runTest("STATE: save state round-trips deterministically (rewind foundation)", [&] {
        runFrames(host, 30);
        std::vector<uint8_t> state;
        CHECK(host.serialize(state), "serialize failed");
        std::fprintf(stderr, "       state size %zu bytes\n", state.size());
        const uint64_t a = frameHash(*runFrames(host, 30));
        CHECK(host.unserialize(state.data(), state.size()), "unserialize failed");
        const uint64_t b = frameHash(*runFrames(host, 30));
        CHECK(a == b, "replay after loading state diverged");
    });
    runTest("EmuLoop: timer pacing runs at ~60 fps and accepts posted tasks", [&] {
        EmuLoop loop(host);
        const uint64_t start = host.framesRun();
        loop.start();
        std::this_thread::sleep_for(std::chrono::milliseconds(1000));
        bool taskRan = false;
        loop.runAndWait([&] { taskRan = true; });
        loop.setPaused(true);
        std::this_thread::sleep_for(std::chrono::milliseconds(100));
        const uint64_t ran = host.framesRun() - start;
        std::this_thread::sleep_for(std::chrono::milliseconds(200));
        CHECK(host.framesRun() - start == ran, "frames advanced while paused");
        loop.stop();
        std::fprintf(stderr, "       %llu frames in ~1.1 s\n", (unsigned long long)ran);
        CHECK(taskRan, "posted task never ran");
        CHECK(ran >= 55 && ran <= 75, "ran %llu frames", (unsigned long long)ran);
    });

    runTest("EmuLoop: audio pacing tracks a real-time audio consumer", [&] {
        host.audio().clear();  // as after loading a game: no stale backlog
        EmuLoop loop(host);
        loop.setAudioDriven(true);
        loop.setAudioActiveProbe([] { return true; });
        std::atomic<bool> draining{true};
        std::thread consumer([&] {  // stands in for the Oboe callback: 48 kHz in 10 ms bursts
            std::vector<int16_t> buf(480 * 2);
            auto next = std::chrono::steady_clock::now();
            while (draining.load()) {
                host.audio().read(buf.data(), 480);
                next += std::chrono::milliseconds(10);
                std::this_thread::sleep_until(next);
            }
        });
        const uint64_t start = host.framesRun();
        loop.start();
        std::this_thread::sleep_for(std::chrono::milliseconds(2000));
        const uint64_t ran = host.framesRun() - start;
        const bool stalled = loop.audioStalled();
        loop.stop();
        draining.store(false);
        consumer.join();
        std::fprintf(stderr, "       %llu frames in 2 s (audio-paced)\n", (unsigned long long)ran);
        CHECK(!stalled, "loop thinks audio stalled while it was draining");
        CHECK(ran >= 112 && ran <= 132, "ran %llu frames (expected ~120)", (unsigned long long)ran);
    });

    runTest("EmuLoop: falls back to timer pacing when audio stops draining or dies", [&] {
        host.audio().clear();
        // 1) Stream reports active but nobody reads the ring (stalled output).
        EmuLoop loop(host);
        loop.setAudioDriven(true);
        loop.setAudioActiveProbe([] { return true; });
        uint64_t start = host.framesRun();
        loop.start();
        std::this_thread::sleep_for(std::chrono::milliseconds(1500));
        uint64_t ran = host.framesRun() - start;
        CHECK(loop.audioStalled(), "stall not detected");
        loop.stop();
        std::fprintf(stderr, "       stalled output: %llu frames in 1.5 s\n", (unsigned long long)ran);
        CHECK(ran >= 80 && ran <= 100, "ran %llu frames (expected ~90, not ~20)", (unsigned long long)ran);

        // 2) Stream died and couldn't reopen: probe says inactive -> straight to timer pacing.
        host.audio().clear();
        EmuLoop loop2(host);
        loop2.setAudioDriven(true);
        loop2.setAudioActiveProbe([] { return false; });
        start = host.framesRun();
        loop2.start();
        std::this_thread::sleep_for(std::chrono::milliseconds(1000));
        ran = host.framesRun() - start;
        loop2.stop();
        std::fprintf(stderr, "       dead stream: %llu frames in 1 s\n", (unsigned long long)ran);
        CHECK(ran >= 55 && ran <= 66, "ran %llu frames", (unsigned long long)ran);
    });

    runTest("REWIND: real core states replay identically after stepping back", [&] {
        RewindBuffer rb;
        std::vector<uint8_t> st;
        std::vector<std::vector<uint16_t>> picAfter;  // picture one frame after each capture
        std::vector<int> micros;
        for (int i = 0; i < 60; ++i) {
            auto t0 = std::chrono::steady_clock::now();
            CHECK(host.serialize(st), "serialize");
            rb.push(st.data(), st.size());
            micros.push_back(int(std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now() - t0).count()));
            const Frame* f = runFrames(host, 1);
            picAfter.emplace_back(f->pixels.begin(), f->pixels.begin() + f->width * f->height);
            runFrames(host, 1);  // capture every 2nd frame, like the app
        }
        long sum = 0; for (int m : micros) sum += m;
        std::fprintf(stderr, "       capture %ld us avg (serialize+XOR+LZ4), %zu bytes for %zu deltas\n",
                     sum / long(micros.size()), rb.bytesUsed(), rb.snapshotsAvailable());
        CHECK(sum / long(micros.size()) < 4000, "capture too slow");
        // Allow a stray scanline in case a state is taken mid-frame. Everything else must match.
        int worstRows = 0;
        bool ok = true;
        for (int back = 1; back <= 59; ++back) {
            const uint8_t* p = nullptr; size_t n = 0;
            if (!rb.stepBack(p, n) || !host.unserialize(p, n)) { ok = false; break; }
            const Frame* f = runFrames(host, 1);
            const auto& want = picAfter[59 - back];
            int rows = 0;
            for (int y = 0; y < f->height; ++y)
                if (std::memcmp(&f->pixels[y * f->width], &want[y * f->width], f->width * 2) != 0) ++rows;
            worstRows = std::max(worstRows, rows);
        }
        std::fprintf(stderr, "       worst rewound frame differs in %d of 224 rows\n", worstRows);
        CHECK(ok, "stepping back failed");
        CHECK(worstRows <= 2, "rewound picture doesn't match the original timeline (%d rows)", worstRows);
    });

    runTest("REWIND: EmuLoop records history, and holding rewind walks back in time", [&] {
        EmuLoop loop(host);
        loop.clearRewindHistory();
        loop.start();
        std::this_thread::sleep_for(std::chrono::milliseconds(1500));
        const double before = loop.rewindSecondsAvailable();
        loop.setRewindHeld(true);
        std::this_thread::sleep_for(std::chrono::milliseconds(500));
        const double during = loop.rewindSecondsAvailable();
        loop.setRewindHeld(false);
        std::this_thread::sleep_for(std::chrono::milliseconds(300));
        const double after = loop.rewindSecondsAvailable();
        const int capture = loop.rewindCaptureMicros();
        loop.stop();
        std::fprintf(stderr, "       history %.2f s -> %.2f s while rewinding -> %.2f s after; capture ~%d us\n", before, during, after, capture);
        CHECK(before > 1.2 && before < 1.7, "history %.2f s after 1.5 s of play", before);
        CHECK(during < before - 0.6, "rewind didn't consume history (%.2f -> %.2f)", before, during);
        CHECK(after > during, "recording didn't resume after release");
    });

    runTest("SAVE GUARD: rewinding never overwrites a newer battery save on disk", [&] {
        auto diskByte4 = diskByte;
        auto memByte4 = memByte;
        auto pressA = [&] { host.setButtons(0, kPadA); runFrames(host, 2); host.setButtons(0, 0); runFrames(host, 2); };
        RewindBuffer rb;
        std::vector<uint8_t> st;
        auto playAndRecord = [&](int frames) {
            for (int i = 0; i < frames; ++i) { runFrames(host, 1); if (i % 2 == 0 && host.serialize(st)) rb.push(st.data(), st.size()); }
        };
        auto rewind = [&](int steps) {
            host.beginRewind();
            for (int i = 0; i < steps; ++i) { const uint8_t* p; size_t n; if (rb.stepBack(p, n)) { host.unserialize(p, n); runFrames(host, 1); } }
            host.endRewind();
        };

        playAndRecord(40);
        const int oldByte = memByte4();
        pressA();                       // the "in-game save"
        const int saved = memByte4();
        CHECK(saved != oldByte, "pressing A didn't change SRAM (%d)", saved);
        playAndRecord(40);
        rewind(40);                     // back to before the save
        CHECK(memByte4() == oldByte, "rewind didn't revert SRAM in memory (%d vs %d)", memByte4(), oldByte);
        CHECK(host.saveGuardActive(), "guard not active after reverting SRAM");
        CHECK(diskByte4() == saved, "beginRewind didn't put the save on disk (%d)", diskByte4());

        CHECK(host.flushSram(), "flush");  // e.g. app paused right after rewinding
        CHECK(diskByte4() == saved, "pause after rewind overwrote the newer save with %d", diskByte4());

        runFrames(host, 3);
        pressA();                       // player saves again after rewinding: that one wins
        const int second = memByte4();
        CHECK(host.flushSram(), "flush 2");
        CHECK(diskByte4() == second, "new save after rewind wasn't written (%d vs %d)", diskByte4(), second);
        CHECK(!host.saveGuardActive(), "guard still active after a real save");

        playAndRecord(20);
        rb.clear(); playAndRecord(20);  // fresh history that starts before the next save
        pressA();
        const int third = memByte4();
        host.flushSram();
        playAndRecord(10);
        rewind(30);
        CHECK(host.saveGuardActive(), "guard not active (2)");
        host.unloadGame();              // the host saves on unload: the guard must skip that
        CHECK(diskByte4() == third, "unload after rewind overwrote the save (%d vs %d)", diskByte4(), third);
        { std::vector<uint8_t> t; CHECK(!readFile(srm + ".tmp", t), "temporary .srm.tmp left behind"); }
        std::string err;
        CHECK(host.loadGame(romPath, err), "reload: %s", err.c_str());
    });

    runTest("SAVE STATES: files round-trip, are guarded like rewind, and reject damaged files", [&] {
        const std::string statePath = scratch + "/slot1.state";
        auto diskByte4 = diskByte;
        auto memByte4 = memByte;
        runFrames(host, 10);
        std::string err;
        CHECK(host.saveStateFile(statePath, err), "save: %s", err.c_str());
        const Frame* f = runFrames(host, 2);
        std::vector<uint16_t> want(f->pixels.begin(), f->pixels.begin() + f->width * f->height);
        const int before = memByte4();

        host.setButtons(0, kPadA); runFrames(host, 2); host.setButtons(0, 0); runFrames(host, 20);  // in-game save
        const int saved = memByte4();
        CHECK(saved != before, "A didn't save");
        CHECK(host.loadStateFile(statePath, err), "load: %s", err.c_str());
        CHECK(memByte4() == before, "state didn't restore RAM");
        CHECK(diskByte4() == saved, "loading a state didn't keep the newer battery save on disk (%d)", diskByte4());
        CHECK(host.flushSram() && diskByte4() == saved, "flush after load overwrote the save");

        const Frame* g = runFrames(host, 2);
        int rows = 0;
        for (int y = 0; y < g->height; ++y)
            if (std::memcmp(&g->pixels[y * g->width], &want[y * g->width], g->width * 2) != 0) ++rows;
        CHECK(rows <= 2, "picture after loading differs in %d rows", rows);

        std::vector<uint16_t> px; int w = 0, h = 0;
        CHECK(host.copyLastFrame(px, w, h) && w == 256 && h == 224 && px.size() == 256u * 224u, "thumbnail frame %dx%d", w, h);

        { FILE* bad = std::fopen((scratch + "/bad.state").c_str(), "wb"); std::fputs("not a state", bad); std::fclose(bad); }
        CHECK(!host.loadStateFile(scratch + "/bad.state", err), "damaged file accepted");
        CHECK(!host.loadStateFile(scratch + "/missing.state", err), "missing file accepted");
    });

    runTest("INPUT: players 1-4 reach the core (Four Score); X / Y never do; VS coin pulses R2", [&] {
        host.setButtons(3, kPadStart);
        CHECK(LibretroHost::inputStateForTest(3, RETRO_DEVICE_JOYPAD, 0, RETRO_DEVICE_ID_JOYPAD_START) == 1, "player 4 Start");
        CHECK(LibretroHost::inputStateForTest(2, RETRO_DEVICE_JOYPAD, 0, RETRO_DEVICE_ID_JOYPAD_START) == 0, "player 3 unaffected");
        CHECK(LibretroHost::inputStateForTest(7, RETRO_DEVICE_JOYPAD, 0, RETRO_DEVICE_ID_JOYPAD_START) == 0, "out-of-range port");
        host.setButtons(3, 0);
        host.setButtons(0, kPadX | kPadY);
        CHECK(LibretroHost::inputStateForTest(0, RETRO_DEVICE_JOYPAD, 0, RETRO_DEVICE_ID_JOYPAD_X) == 0, "raw X reached the core");
        CHECK(LibretroHost::inputStateForTest(0, RETRO_DEVICE_JOYPAD, 0, RETRO_DEVICE_ID_JOYPAD_Y) == 0, "raw Y reached the core");
        host.setButtons(0, 0);
        host.insertCoin();
        CHECK(LibretroHost::inputStateForTest(0, RETRO_DEVICE_JOYPAD, 0, RETRO_DEVICE_ID_JOYPAD_R2) == 1, "coin not pressed");
        runFrames(host, 8);
        CHECK(LibretroHost::inputStateForTest(0, RETRO_DEVICE_JOYPAD, 0, RETRO_DEVICE_ID_JOYPAD_R2) == 0, "coin still pressed after 8 frames");
        // Four Score: gamepads in ports 3 and 4 (libretro "Gamepad" = JOYPAD subclass 1).
        const unsigned gamepad = RETRO_DEVICE_SUBCLASS(RETRO_DEVICE_JOYPAD, 1);
        host.setPortDevice(2, gamepad);
        host.setPortDevice(3, gamepad);
        runFrames(host, 5);
        host.setButtons(0, kPadB);
        const double red = redFraction(*runFrames(host, 3));
        host.setButtons(0, 0);
        CHECK(red > 0.02, "player 1 B ignored with the Four Score plugged in (%.3f)", red);
        host.setPortDevice(2, RETRO_DEVICE_JOYPAD);
        host.setPortDevice(3, RETRO_DEVICE_JOYPAD);
        runFrames(host, 5);
    });

    runTest("ZAPPER: a touch on port 2's Zapper pulls the trigger (backdrop turns green)", [&] {
        const unsigned zapper = RETRO_DEVICE_SUBCLASS(RETRO_DEVICE_MOUSE, 0);
        host.setPortDevice(1, zapper);
        runFrames(host, 3);
        CHECK(greenFraction(*runFrames(host, 2)) < 0.01, "green before touching");
        host.setPointer(0, 0, true, 0);    // touch the middle of the picture
        const double green = greenFraction(*runFrames(host, 3));
        host.setPointer(0, 0, false, 0);
        std::fprintf(stderr, "       %.3f of the picture green while touching\n", green);
        CHECK(green > 0.04, "trigger not seen (%.3f green)", green);
        CHECK(greenFraction(*runFrames(host, 3)) < 0.01, "still green after letting go");
        host.setPortDevice(1, RETRO_DEVICE_JOYPAD);
        runFrames(host, 3);
    });

    runTest("OVERSCAN: the crop options change the picture size (and back)", [&] {
        CHECK(runFrames(host, 2)->height == 224, "default crops 8 lines top and bottom");
        host.setOption("fceumm_overscan_v_top", "0");
        host.setOption("fceumm_overscan_v_bottom", "0");
        const Frame* f = runFrames(host, 2);
        CHECK(f->width == 256 && f->height == 240, "uncropped %dx%d", f->width, f->height);
        host.setOption("fceumm_overscan_h_left", "8");
        host.setOption("fceumm_overscan_h_right", "8");
        host.setOption("fceumm_overscan_v_top", "8");
        host.setOption("fceumm_overscan_v_bottom", "8");
        f = runFrames(host, 2);
        CHECK(f->width == 240 && f->height == 224, "all sides cropped %dx%d", f->width, f->height);
        host.setOption("fceumm_overscan_h_left", "0");
        host.setOption("fceumm_overscan_h_right", "0");
        f = runFrames(host, 2);
        CHECK(f->width == 256 && f->height == 224, "default again %dx%d", f->width, f->height);
    });

    runTest("NTSC FILTER: composite output is 602 wide and colourful; off restores 256", [&] {
        host.setOption("fceumm_ntsc_filter", "composite");
        const Frame* f = runFrames(host, 3);
        std::fprintf(stderr, "       NTSC filter frame %dx%d, %d colors\n", f->width, f->height, distinctColors(*f));
        CHECK(f->width == 602 && f->height == 224, "filtered frame %dx%d", f->width, f->height);
        CHECK(distinctColors(*f) > 8, "composite blending should add colours (%d)", distinctColors(*f));
        host.setOption("fceumm_ntsc_filter", "disabled");
        CHECK(runFrames(host, 2)->width == 256, "filter off");
    });

    runTest("PALETTES: every palette preset runs; they change the colours; custom nes.pal loads", [&] {
        const char* presets[] = {"default", "sony-cxa2025as-us", "smooth-fbx", "wavebeam", "rgb", "composite-direct-fbx",
                                 "ntsc-hardware-fbx", "pal", "nescap", "raw"};
        std::vector<uint64_t> hashes;
        for (const char* p : presets) {
            host.setOption("fceumm_palette", p);
            runFrames(host, 1);
            // same picture position: freeze the scroll so only colours differ
            host.cheatReset();
            host.cheatSet(0, true, "0012:00");
            hashes.push_back(frameHash(*runFrames(host, 2)));
        }
        host.cheatReset();
        std::sort(hashes.begin(), hashes.end());
        const int unique = int(std::unique(hashes.begin(), hashes.end()) - hashes.begin());
        std::fprintf(stderr, "       %d presets -> %d different pictures\n", int(sizeof(presets) / sizeof(*presets)), unique);
        CHECK(unique >= 8, "palettes don't change the picture (%d unique)", unique);
        // A grey-scale nes.pal in the system folder, picked as "custom", must show only greys.
        {
            FILE* pal = std::fopen((scratch + "/nes.pal").c_str(), "wb");
            for (int i = 0; i < 64; ++i) { const uint8_t g = uint8_t((i & 0x30) * 4 + (i & 0x0F) * 4); const uint8_t rgb[3] = {g, g, g}; std::fwrite(rgb, 1, 3, pal); }
            std::fclose(pal);
        }
        host.unloadGame();
        std::string err;
        CHECK(host.loadGame(romPath, err), "reload: %s", err.c_str());
        host.setOption("fceumm_palette", "custom");
        const Frame* f = runFrames(host, 3);
        int colourful = 0;
        for (int i = 0; i < f->width * f->height; ++i) {
            const uint16_t p = f->pixels[i];
            const int r = (p >> 11) & 31, g = ((p >> 5) & 63) >> 1, b = p & 31;
            if (std::abs(r - g) > 1 || std::abs(g - b) > 1) ++colourful;
        }
        CHECK(colourful == 0, "custom grey palette ignored (%d coloured pixels)", colourful);
        host.setOption("fceumm_palette", "default");
        runFrames(host, 2);
        std::remove((scratch + "/nes.pal").c_str());
    });

    runTest("HACKS: no-sprite-limit and overclock options keep the game running in step", [&] {
        host.setOption("fceumm_nospritelimit", "enabled");
        host.setOption("fceumm_overclocking", "2x-Postrender");
        const uint64_t h1 = frameHash(*runFrames(host, 10));
        CHECK(frameHash(*runFrames(host, 1)) != h1, "stopped scrolling with the hacks on");
        drainAudio(host.audio());
        size_t audio = 0;
        for (int i = 0; i < 30; ++i) { runFrames(host, 1); audio += drainAudio(host.audio()).frames; }
        CHECK(audio > 22000 && audio < 26000, "overclock changed the sound timing (%zu frames for 30)", audio);
        host.setOption("fceumm_nospritelimit", "disabled");
        host.setOption("fceumm_overclocking", "disabled");
        runFrames(host, 3);
    });

    runTest("RUN-AHEAD: the picture is one frame ahead, the timeline and sound are unchanged", [&] {
        runFrames(host, 5);
        std::vector<uint8_t> start;
        CHECK(host.serialize(start), "serialize");
        // Reference: frames 1..6 without run-ahead.
        std::vector<uint64_t> ref;
        for (int i = 0; i < 6; ++i) ref.push_back(frameHash(*runFrames(host, 1)));
        std::vector<uint8_t> refEnd;
        host.serialize(refEnd);
        CHECK(host.unserialize(start.data(), start.size()), "unserialize");
        drainAudio(host.audio());
        host.setRunAhead(true);
        const uint64_t before = host.framesRun();
        int ahead = 0;
        for (int i = 0; i < 5; ++i) ahead += frameHash(*runFrames(host, 1)) == ref[i + 1];
        const size_t audioFrames = drainAudio(host.audio()).frames;
        std::vector<uint8_t> raEnd;
        host.serialize(raEnd);
        // After 5 run-ahead frames the timeline is at frame 5 (= reference state after 5 frames).
        CHECK(host.unserialize(start.data(), start.size()), "unserialize 2");
        host.setRunAhead(false);
        runFrames(host, 5);
        std::vector<uint8_t> ref5;
        host.serialize(ref5);
        std::fprintf(stderr, "       %d/5 shown frames were one ahead; %zu audio frames for 5 frames\n", ahead, audioFrames);
        CHECK(ahead == 5, "only %d of 5 frames were one frame ahead", ahead);
        CHECK(host.framesRun() - before >= 5, "frames counted");
        CHECK(raEnd == ref5, "run-ahead changed the game's timeline");
        CHECK(audioFrames > 3500 && audioFrames < 4500, "audio frames %zu (expect ~4000 for 5 frames)", audioFrames);
    });

    runTest("REGION: PAL and Dendy run at 50 Hz; back to NTSC restores 60", [&] {
        host.setOption("fceumm_region", "PAL");
        runFrames(host, 2);
        const double pal = host.fps();
        host.setOption("fceumm_region", "Dendy");
        runFrames(host, 2);
        const double dendy = host.fps();
        host.setOption("fceumm_region", "NTSC");
        runFrames(host, 2);
        std::fprintf(stderr, "       PAL %.3f fps, Dendy %.3f fps, NTSC %.3f fps\n", pal, dendy, host.fps());
        CHECK(std::fabs(pal - 50.007) < 0.05, "PAL fps %.3f", pal);
        CHECK(std::fabs(dendy - 50.007) < 0.05, "Dendy fps %.3f", dendy);
        CHECK(std::fabs(host.fps() - 60.0988) < 0.01, "NTSC fps %.3f", host.fps());
        host.setOption("fceumm_region", "Auto");
        runFrames(host, 2);
    });

    runTest("AUTO-SAVE: an in-game save reaches the .srm within ~5 s, unchanged RAM isn't rewritten", [&] {
        auto diskByte4 = diskByte;
        auto memByte4 = memByte;
        const int period = static_cast<int>(LibretroHost::kAutoFlushFrames);
        // (The previous test loaded a state, so the save guard keeps the newer save on disk
        // until the game saves again: disk and memory may differ here, on purpose.)
        const int before = diskByte4();
        host.setButtons(0, kPadA); runFrames(host, 2); host.setButtons(0, 0);  // the game saves
        const int saved = memByte4();
        CHECK(saved != before, "test needs the save to differ from disk first (%d)", saved);
        runFrames(host, period + 5);
        CHECK(diskByte4() == saved, "in-game save not written automatically (disk %d, memory %d)", diskByte4(), saved);
        std::remove(srm.c_str());
        runFrames(host, period + 5);                   // nothing changed: no write
        { std::vector<uint8_t> t; CHECK(!readFile(srm, t), "unchanged battery RAM was written again"); }
        CHECK(host.flushSram() && diskByte4() == saved, "put the file back");
        { std::vector<uint8_t> t; CHECK(!readFile(srm + ".tmp", t), "temporary .srm.tmp left behind"); }
    });

    runTest("CHEATS: raw / PAR RAM codes freeze the scroll; Game Genie (6 + 8) and raw ROM codes patch the ROM", [&] {
        auto twoFramesSame = [&] { uint64_t a = frameHash(*runFrames(host, 1)); return a == frameHash(*runFrames(host, 1)); };
        CHECK(!twoFramesSame(), "picture should be moving before the cheat");
        host.cheatReset();
        host.cheatSet(0, true, "0012:00");      // raw RAM code: the scroll counter
        runFrames(host, 2);
        CHECK(twoFramesSame(), "raw RAM cheat had no effect");
        host.cheatReset();
        runFrames(host, 2);
        CHECK(!twoFramesSame(), "cheat still active after reset");
        host.cheatSet(0, true, "00001200");     // Pro Action Replay: same address, value 00
        runFrames(host, 2);
        CHECK(twoFramesSame(), "PAR cheat had no effect");
        host.cheatReset();
        runFrames(host, 2);
        // ROM: the blue backdrop's LDA operand at $C0F7 -> $16 (red) without pressing B.
        CHECK(redFraction(*runFrames(host, 2)) < 0.01, "red before the ROM cheat");
        const std::string gg6 = gameGenie(0xC0F7, 0x16);
        const std::string gg8 = gameGenie(0xC0F7, 0x16, 0x12);
        const std::string gg8wrong = gameGenie(0xC0F7, 0x16, 0x99);
        std::fprintf(stderr, "       Game Genie codes: %s, %s\n", gg6.c_str(), gg8.c_str());
        host.cheatSet(0, true, gg6);
        CHECK(redFraction(*runFrames(host, 2)) > 0.04, "6-letter Game Genie %s had no effect", gg6.c_str());
        host.cheatReset();
        host.cheatSet(0, true, gg8);
        CHECK(redFraction(*runFrames(host, 2)) > 0.04, "8-letter Game Genie %s (compare 12) had no effect", gg8.c_str());
        host.cheatReset();
        host.cheatSet(0, true, gg8wrong);
        CHECK(redFraction(*runFrames(host, 2)) < 0.01, "8-letter code with a wrong compare value must not apply");
        host.cheatReset();
        host.cheatSet(0, true, "C0F7:16");
        CHECK(redFraction(*runFrames(host, 2)) > 0.04, "raw ROM code had no effect");
        host.cheatReset();
        host.cheatSet(0, true, gg6 + "+0012:00");   // two codes in one entry
        runFrames(host, 2);
        CHECK(redFraction(*runFrames(host, 1)) > 0.04 && twoFramesSame(), "combined codes");
        host.cheatReset();
        CHECK(redFraction(*runFrames(host, 2)) < 0.01 && !twoFramesSame(), "reset undid everything");
    });

    runTest("FDS / messages: cartridges report no disk drive; core messages reach the app", [&] {
        CHECK(host.fdsStatus() == -1, "cartridge game reports a disk drive (%d)", host.fdsStatus());
        host.requestFds(LibretroHost::FdsAction::Flip);   // harmless for a cartridge
        runFrames(host, 2);
        CHECK(host.fdsStatus() == -1, "still no drive");
        std::string msg, all;
        while (host.pollMessage(msg)) all += msg + " | ";
        host.setOption("fceumm_region", "PAL");
        runFrames(host, 2);
        bool sawRegion = false;
        while (host.pollMessage(msg)) { all += msg + " | "; if (msg.find("PAL") != std::string::npos) sawRegion = true; }
        std::fprintf(stderr, "       messages: %s\n", all.c_str());
        CHECK(sawRegion, "region change message not delivered");
        host.setOption("fceumm_region", "Auto");
        runFrames(host, 2);
        while (host.pollMessage(msg)) {}
    });

    runTest("FDS: a two-sided disk reports its drive; Flip ejects, then inserts side B", [&] {
        // Test-only stand-ins, made here and never shipped: an 8 KB "BIOS" that just loops
        // (our own code, not the real disksys.rom) and a blank two-sided disk image.
        {
            std::vector<uint8_t> bios(8192, 0xEA);
            bios[0] = 0x4C; bios[1] = 0x00; bios[2] = 0xE0;                  // $E000: JMP $E000
            for (int v = 0; v < 3; ++v) { bios[8186 + v * 2] = 0x00; bios[8187 + v * 2] = 0xE0; }
            FILE* f = std::fopen((scratch + "/disksys.rom").c_str(), "wb");
            std::fwrite(bios.data(), 1, bios.size(), f);
            std::fclose(f);
            std::vector<uint8_t> disk(16 + 2 * 65500, 0);
            std::memcpy(disk.data(), "FDS\x1a", 4);
            disk[4] = 2;
            for (int side = 0; side < 2; ++side) {
                uint8_t* d = &disk[16 + side * 65500];
                d[0] = 0x01;
                std::memcpy(d + 1, "*NINTENDO-HVC*", 14);
            }
            f = std::fopen((scratch + "/blank_disk.fds").c_str(), "wb");
            std::fwrite(disk.data(), 1, disk.size(), f);
            std::fclose(f);
        }
        host.unloadGame();
        std::string err, msg;
        const bool ok = host.loadGame(scratch + "/blank_disk.fds", err);
        CHECK(ok, "disk image didn't load: %s", err.c_str());
        if (ok) {
            runFrames(host, 5);
            int st = host.fdsStatus();
            std::fprintf(stderr, "       status after boot 0x%x\n", st);
            CHECK(st >= 0 && (st & 0x0F) == 2, "expected 2 sides, status %d", st);
            CHECK(st >= 0 && ((st >> 4) & 0x0F) == 0 && !(st & 0x100), "side A should be in the drive (0x%x)", st);
            host.requestFds(LibretroHost::FdsAction::Flip);
            runFrames(host, 2);
            st = host.fdsStatus();
            CHECK(st & 0x100, "Flip should eject first (0x%x)", st);
            runFrames(host, LibretroHost::kFdsSwapFrames + 2);
            st = host.fdsStatus();
            CHECK(((st >> 4) & 0x0F) == 1 && !(st & 0x100), "side B should be in the drive (0x%x)", st);
            host.requestFds(LibretroHost::FdsAction::Eject);
            runFrames(host, 1);
            CHECK(host.fdsStatus() & 0x100, "eject");
            host.requestFds(LibretroHost::FdsAction::Insert);
            runFrames(host, 1);
            CHECK(!(host.fdsStatus() & 0x100), "insert");
            bool sawInserted = false;
            while (host.pollMessage(msg)) if (msg.find("Inserted") != std::string::npos) sawInserted = true;
            CHECK(sawInserted, "no 'Inserted' message for the app");
            std::vector<uint8_t> state;
            CHECK(host.serialize(state), "disk game state");
        }
        host.unloadGame();
        // Without the BIOS file the core refuses the disk and says why.
        std::remove((scratch + "/disksys.rom").c_str());
        CHECK(!host.loadGame(scratch + "/blank_disk.fds", err), "disk loaded without a BIOS");
        bool sawMissing = false;
        while (host.pollMessage(msg)) if (msg.find("disksys.rom") != std::string::npos) sawMissing = true;
        CHECK(sawMissing, "no 'BIOS missing' message");
        CHECK(host.loadGame(romPath, err), "back to the test ROM: %s", err.c_str());
    });

    host.unloadGame();
    host.closeCore();
    std::fprintf(stderr, "\n%d checks, %d failures\n", g_checks, g_failures);
    return g_failures == 0 ? 0 : 1;
}
