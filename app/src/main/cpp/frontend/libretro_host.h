// 8-Bit Den - libretro frontend (shared with 8-Bit Den)
// Copyright (C) 2026 Quill and Cell LLC. Licensed under the GNU GPL v3 or later (see LICENSE).
//
// LibretroHost: the frontend side of the libretro API. It owns the loaded core, answers the
// core's environment queries, converts video to RGB565 into a FrameBuffer, pushes audio into
// an AudioRing, and feeds input from an atomic button mask.
//
// Threading rule: every call that reaches into the core (loadGame, runFrame, reset, serialize,
// flushSram, cheats) must happen on ONE thread at a time. In the app that is the EmuLoop
// thread; tests simply call these directly from the test thread.
#pragma once

#include <atomic>
#include <cstdint>
#include <map>
#include <mutex>
#include <string>
#include <vector>

#include "audio_resampler.h"
#include "audio_ring.h"
#include "core_api.h"
#include "frame_buffer.h"

namespace den {

// Pad bits, identical to libretro's RETRO_DEVICE_ID_JOYPAD_* numbering. FCEUmm reads A, B,
// Select, Start and the d-pad as the NES pad's own buttons. X and Y never reach the core: the
// host turns them into Turbo A / Turbo B (A / B pressed and released at the turbo rate).
// R2 on port 0 is the VS System coin slot (pulsed by insertCoin()).
enum PadBit : uint32_t {
    kPadB = 1u << 0, kPadY = 1u << 1, kPadSelect = 1u << 2, kPadStart = 1u << 3,
    kPadUp = 1u << 4, kPadDown = 1u << 5, kPadLeft = 1u << 6, kPadRight = 1u << 7,
    kPadA = 1u << 8, kPadX = 1u << 9, kPadL = 1u << 10, kPadR = 1u << 11,
};

class LibretroHost {
public:
    // Input ports as FCEUmm asks for them: 0-3 = players 1-4 (3 and 4 through the NES Four
    // Score / Famicom 4-player adapter), 4 = the Famicom expansion port device.
    static constexpr int kMaxPorts = 5;

    static LibretroHost& get();

    // Loads the core library and calls retro_init(). Directories must be set first.
    bool openCore(const std::string& libraryPath, std::string& error);
    void closeCore();
    bool coreOpen() const { return api_.isOpen(); }

    // systemDir: optional coprocessor firmware the user supplies themselves (never bundled).
    // saveDir:   where the core reads/writes <game>.srm battery saves.
    void setDirectories(const std::string& systemDir, const std::string& saveDir);

    // Core option override, e.g. ("bsnes_ppu_fast", "ON"). Applied on the next frame.
    void setOption(const std::string& key, const std::string& value);

    // romPath must be a real file path (.sfc/.smc). The Kotlin side copies SAF documents and
    // extracts .zip archives into the app's cache first.
    bool loadGame(const std::string& romPath, std::string& error);
    void unloadGame();  // also writes the .srm
    bool gameLoaded() const { return gameLoaded_; }

    void runFrame();
    void reset();

    // Writes the battery save (.srm) now. Returns false if the core can't.
    // Save guard: if the last rewind reverted battery RAM and the game hasn't written to it
    // since, the write is skipped so the newer save on disk survives (see beginRewind()).
    bool flushSram();

    // Called by runFrame() every few seconds: writes the .srm only if battery RAM changed since
    // the last write, so an in-game save reaches the disk within seconds, not only on pause.
    // (Competitor reviews: "my phone died and I lost hours of saves".) Skipped mid-rewind.
    static constexpr uint64_t kAutoFlushFrames = 300;  // ~5 s at 60 fps
    void autoFlushSram();

    // ---- Rewind save guard ("rewind never eats your save") ----
    // Rewinding restores the whole console, battery RAM included. These two calls bracket a
    // rewind so that the in-game save on disk is never overwritten with an older one.
    void beginRewind();
    void endRewind();
    bool saveGuardActive() const { return guardActive_; }

    // Concatenated contents of every battery-backed memory block (empty if unsupported).
    std::vector<uint8_t> sramSnapshot();

    size_t serializeSize();
    bool serialize(std::vector<uint8_t>& out);
    bool unserialize(const uint8_t* data, size_t size);

    // Save-state files (state_file.h format). Loading a state is guarded like a rewind:
    // it never overwrites a newer in-game battery save on disk.
    bool saveStateFile(const std::string& path, std::string& error);
    bool loadStateFile(const std::string& path, std::string& error);

    // Copy of the last picture the core produced (RGB565), for save-state thumbnails and
    // covers. Emulation thread only.
    bool copyLastFrame(std::vector<uint16_t>& pixels, int& width, int& height) const;

    void cheatReset();
    void cheatSet(unsigned index, bool enabled, const std::string& code);

    void setButtons(int port, uint32_t mask);
    // Buttons in [mask] auto-fire while held (pressed 2 frames, released 2 frames: 15 Hz).
    void setTurbo(uint32_t mask) { turboMask_.store(mask, std::memory_order_relaxed); }
    // Turbo rate: buttons are pressed for [frames] frames, then released for [frames] frames
    // (1 = 30 presses a second at 60 Hz, 2 = 15, 3 = 10, 4 = 7.5). Clamped to 1..8.
    void setTurboPeriod(int frames) { turboPeriod_.store(frames < 1 ? 1 : frames > 8 ? 8 : frames, std::memory_order_relaxed); }
    // What the core sees for [held] buttons on frame [frame] (pure; unit-tested): X / Y become
    // Turbo A / Turbo B, and the [turbo] buttons auto-fire.
    static uint32_t applyTurbo(uint32_t held, uint32_t turbo, uint64_t frame, int period = 2) {
        const bool on = ((frame / static_cast<uint64_t>(period < 1 ? 1 : period)) & 1u) == 0;
        uint32_t out = held & ~(kPadX | kPadY);
        if (!on) out &= ~turbo;
        if (on && (held & kPadX)) out |= kPadA;
        if (on && (held & kPadY)) out |= kPadB;
        return out;
    }
    // VS System arcade games: drop a coin (R2 on port 0 for a few frames).
    void insertCoin() { coinFrames_.store(6); }
    // What's plugged into port 0-4 (libretro device ids from FCEUmm: auto, gamepad, Zapper,
    // 4-player adapter ...). Applied when a game loads and at the start of the next frame.
    void setPortDevice(int port, unsigned device);
    // Zapper (FCEUmm "touchscreen" mode): aim point in libretro pointer units (-0x7FFF..0x7FFF
    // across the picture) and whether the screen is touched (= trigger).
    void setPointer(int x, int y, bool down, uint32_t scopeButtons);
    // Mouse: movement since the last frame is added up here; buttons 1 left, 2 right.
    void addMouseMotion(int dx, int dy) { mouseDx_.fetch_add(dx); mouseDy_.fetch_add(dy); }
    void setMouseButtons(uint32_t buttons) { mouseButtons_.store(buttons); }
    // The core's input callback, exposed for host tests.
    static int16_t inputStateForTest(unsigned port, unsigned device, unsigned index, unsigned id) {
        return onInputState(port, device, index, id);
    }
    void setAudioMuted(bool muted) { audioMuted_.store(muted); }

    // ---- Famicom Disk System (FCEUmm patch 0001) ----
    // Drive state, refreshed every frame: -1 = not a disk game; else bits 0-3 sides, 4-7 the
    // selected side (0 = disk 1 side A), bit 8 drive empty. Any thread.
    int fdsStatus() const { return fdsStatus_.load(std::memory_order_relaxed); }
    enum class FdsAction : int { Eject = 0, Insert = 1, Flip = 2, NextSide = 3, InsertSide = 4 };
    // Queued, then done on the emulation thread between frames. Flip = eject, wait ~0.5 s so
    // the game notices the empty drive, then insert the other side of the same disk (or the
    // next side for one-sided disks). InsertSide = eject, wait, insert side [arg].
    void requestFds(FdsAction action, int arg = 0) {
        fdsRequest_.store((static_cast<int>(action) + 1) | ((arg & 0xFF) << 8));
    }
    // Patch 0002 options (any thread; applied on the emulation thread).
    // Fast loading: while the drive is moving data, run up to kFdsFastFrames extra frames per
    // frame (picture and sound of the extra frames dropped), so loading takes a fraction of
    // the time. Automatic side switching: the right side goes in when the game asks for it.
    void setFdsFastLoad(bool on) { fdsFastLoad_.store(on); }
    void setFdsAutoSwitch(bool on) { fdsAutoSwitch_.store(on); fdsAutoDirty_.store(true); }
    bool fdsLoading() const { return fdsBusy_.load(std::memory_order_relaxed); }
    static constexpr int kFdsFastFrames = 7;
    static constexpr int kFdsSwapFrames = 30;

    // On-screen messages from the core ("Disk 1 Side B Inserted", "FDS BIOS missing" ...).
    // Returns false when there are none. Any thread.
    bool pollMessage(std::string& out);

    // Run-ahead (1 frame, done by the frontend since FCEUmm has no such option): each
    // runFrame() runs the real frame with video hidden, saves the state, runs one frame
    // further with sound hidden (that picture is shown), then restores the state. Input shows up
    // one frame sooner; costs ~2x CPU plus a state save/load (~0.4 ms on a desktop).
    void setRunAhead(bool on) { runAhead_.store(on, std::memory_order_relaxed); }
    bool runAhead() const { return runAhead_.load(std::memory_order_relaxed); }

    double fps() const { return avInfo_.timing.fps; }
    // The rate audio arrives in audio() at: the core's own rate, or kOutputRate when the core's
    // rate is unusual and the host resamples (ClownMDEmu: ~223.7 kHz -> 48 kHz).
    double sampleRate() const { return resampler_.active() ? resampler_.outputRate() : avInfo_.timing.sample_rate; }
    double coreSampleRate() const { return avInfo_.timing.sample_rate; }
    static constexpr double kOutputRate = 48000.0;
    uint64_t framesRun() const { return framesRun_.load(); }

    FrameBuffer& frames() { return frames_; }
    AudioRing& audio() { return audio_; }

private:
    LibretroHost() = default;

    static bool onEnvironment(unsigned cmd, void* data);
    static void onVideo(const void* data, unsigned width, unsigned height, size_t pitch);
    static void onAudioSample(int16_t left, int16_t right);
    static size_t onAudioBatch(const int16_t* data, size_t frames);
    static void onInputPoll();
    static int16_t onInputState(unsigned port, unsigned device, unsigned index, unsigned id);
    static void onLog(enum retro_log_level level, const char* fmt, ...);

    void registerVariables(const retro_variable* vars);
    void applyOverrides();
    const char* variableValue(const char* key);

    CoreApi api_;
    std::string systemDir_ = ".";
    std::string saveDir_ = ".";
    retro_pixel_format pixelFormat_ = RETRO_PIXEL_FORMAT_0RGB1555;
    retro_system_av_info avInfo_{};
    bool gameLoaded_ = false;
    std::string romPath_;

    // Save guard state (emulation thread only).
    bool guardActive_ = false;
    bool rewindActive_ = false;
    uint64_t framesSinceAutoFlush_ = 0;
    std::vector<uint8_t> lastFlushedSram_;
    std::vector<uint8_t> sramBeforeRewind_;
    std::vector<uint8_t> sramAfterRewind_;
    bool sramUnchangedSinceRewind();

    // Battery saves. bsnes (patched) writes its own .srm; other cores expose battery RAM as
    // RETRO_MEMORY_SAVE_RAM and the host reads/writes <saveDir>/<rom name>.srm itself.
    bool coreWritesSrm() const { return api_.bsnes_flush_sram != nullptr; }
    std::string srmPath() const;
    bool readSrmIntoCore();
    bool writeSrmFromCore();
    bool srmOnDisk_ = false;               // a .srm exists (loaded, or written this session)
    std::vector<uint8_t> sramAtLoad_;      // battery RAM right after loading

    // Core options: definitions come from the core, overrides from the app.
    struct Variable {
        std::vector<std::string> values;
        std::string current;
    };
    std::map<std::string, Variable> variables_;
    std::mutex overridesMutex_;                      // setOption() may come from any thread
    std::map<std::string, std::string> overrides_;   // guarded by overridesMutex_
    std::atomic<bool> overridesPending_{false};       // new overrides not yet applied
    bool variablesUpdated_ = false;                   // reported via GET_VARIABLE_UPDATE
    std::map<std::string, std::string> undeclared_;   // values handed out for undeclared keys

    std::atomic<uint32_t> buttons_[kMaxPorts]{};
    std::atomic<uint32_t> turboMask_{0};
    std::atomic<int> turboPeriod_{2};
    std::atomic<int> coinFrames_{0};
    std::atomic<unsigned> portDevice_[kMaxPorts]{{1u}, {1u}, {1u}, {1u}, {1u}};  // RETRO_DEVICE_JOYPAD = Auto
    std::atomic<int> fdsStatus_{-1};
    std::atomic<int> fdsRequest_{0};   // FdsAction + 1, 0 = none
    int fdsStep_ = 0;                  // emulation thread: frames left in a Flip
    int fdsTarget_ = -1;               // emulation thread: side to insert when fdsStep_ ends
    std::atomic<bool> fdsFastLoad_{true};
    std::atomic<bool> fdsAutoSwitch_{true};
    std::atomic<bool> fdsAutoDirty_{true};
    std::atomic<bool> fdsBusy_{false};
    void runFdsRequests();
    std::mutex messagesMutex_;
    std::vector<std::string> messages_;  // guarded by messagesMutex_
    void pushMessage(const char* text);
    std::atomic<bool> portDevicesPending_{false};
    std::atomic<int> pointerX_{0}, pointerY_{0};
    std::atomic<bool> pointerDown_{false};
    std::atomic<uint32_t> scopeButtons_{0};
    std::atomic<int> mouseDx_{0}, mouseDy_{0};
    std::atomic<uint32_t> mouseButtons_{0};
    void applyPortDevices();
    std::atomic<bool> audioMuted_{false};
    std::atomic<bool> runAhead_{false};
    bool hideVideo_ = false;   // emulation thread only (run-ahead's hidden passes)
    bool hideAudio_ = false;
    std::vector<uint8_t> runAheadState_;
    std::atomic<uint64_t> framesRun_{0};

    void configureAudio();
    AudioResampler resampler_;
    std::vector<int16_t> resampled_;  // emulation thread only

    FrameBuffer frames_;
    AudioRing audio_{16384};
};

}  // namespace den
