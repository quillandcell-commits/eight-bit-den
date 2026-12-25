// 8-Bit Den - libretro frontend (shared with the other Den apps)
// Copyright (C) 2026 Quill and Cell LLC. Licensed under the GNU GPL v3 or later (see LICENSE).
#include "libretro_host.h"

#include <algorithm>
#include <cstdarg>
#include <cstdio>
#include <cstring>

#include "den_log.h"
#include "state_file.h"

namespace den {

namespace {
// Values the app prefers over the core's own defaults.
// (The app sets region, palette, overscan, sprite limit and overclock per game before each load.)
const std::map<std::string, std::string> kDefaultOverrides = {
    {"fceumm_sndrate_hint", "48KHz"},        // the phone's native rate: no resampling at all
    {"fceumm_sndquality", "High"},
    {"fceumm_zapper_mode", "touchscreen"},   // the Zapper aims where the screen is touched
    {"fceumm_show_crosshair", "disabled"},   // your finger is the crosshair
    {"fceumm_zapper_trigger", "enabled"},
    {"fceumm_turbo_enable", "None"},         // turbo is done by the frontend (adjustable rate)
    {"fceumm_overscan_h_left", "0"},
    {"fceumm_overscan_h_right", "0"},
    {"fceumm_overscan_v_top", "8"},
    {"fceumm_overscan_v_bottom", "8"},
    {"fceumm_aspect", "8:7 PAR"},            // the app's renderer does the aspect ratio
    {"fceumm_game_genie", "disabled"},       // cheats go through the cheat manager instead
};

inline uint16_t rgb1555To565(uint16_t p) {
    const uint16_t r = (p >> 10) & 0x1F;
    const uint16_t g = (p >> 5) & 0x1F;
    const uint16_t b = p & 0x1F;
    return static_cast<uint16_t>((r << 11) | (g << 6) | ((g >> 4) << 5) | b);
}

inline uint16_t xrgb8888To565(uint32_t p) {
    return static_cast<uint16_t>(((p >> 8) & 0xF800) | ((p >> 5) & 0x07E0) | ((p >> 3) & 0x001F));
}
}  // namespace

LibretroHost& LibretroHost::get() {
    static LibretroHost instance;
    return instance;
}

void LibretroHost::setDirectories(const std::string& systemDir, const std::string& saveDir) {
    systemDir_ = systemDir;
    saveDir_ = saveDir;
}

bool LibretroHost::openCore(const std::string& libraryPath, std::string& error) {
    if (api_.isOpen()) return true;
    if (!api_.open(libraryPath, error)) return false;
    {
        std::lock_guard<std::mutex> lock(overridesMutex_);
        for (const auto& kv : kDefaultOverrides) overrides_.emplace(kv.first, kv.second);
    }
    api_.set_environment(&LibretroHost::onEnvironment);
    api_.set_video_refresh(&LibretroHost::onVideo);
    api_.set_audio_sample(&LibretroHost::onAudioSample);
    api_.set_audio_sample_batch(&LibretroHost::onAudioBatch);
    api_.set_input_poll(&LibretroHost::onInputPoll);
    api_.set_input_state(&LibretroHost::onInputState);
    api_.init();
    DEN_LOGI("libretro core opened: %s", libraryPath.c_str());
    return true;
}

void LibretroHost::closeCore() {
    if (!api_.isOpen()) return;
    unloadGame();
    api_.deinit();
    api_.close();
    variables_.clear();
}

void LibretroHost::setOption(const std::string& key, const std::string& value) {
    std::lock_guard<std::mutex> lock(overridesMutex_);
    overrides_[key] = value;
    overridesPending_.store(true);
}

void LibretroHost::applyOverrides() {
    std::lock_guard<std::mutex> lock(overridesMutex_);
    for (auto& kv : variables_) {
        auto it = overrides_.find(kv.first);
        if (it == overrides_.end()) continue;
        const auto& allowed = kv.second.values;
        if (std::find(allowed.begin(), allowed.end(), it->second) != allowed.end() &&
            kv.second.current != it->second) {
            kv.second.current = it->second;
            variablesUpdated_ = true;
        }
    }
    if (!undeclared_.empty()) {
        for (auto& kv : undeclared_) {
            auto o = overrides_.find(kv.first);
            if (o != overrides_.end() && o->second != kv.second) variablesUpdated_ = true;
        }
    }
    overridesPending_.store(false);
}

bool LibretroHost::loadGame(const std::string& romPath, std::string& error) {
    if (!api_.isOpen()) {
        error = "core not loaded";
        return false;
    }
    unloadGame();
    retro_game_info info{};
    info.path = romPath.c_str();  // bsnes needs a real path (need_fullpath = true)
    if (!api_.load_game(&info)) {
        error = "the core could not load this ROM";
        return false;
    }
    api_.get_system_av_info(&avInfo_);
    configureAudio();
    applyPortDevices();
    audio_.clear();
    framesRun_.store(0);
    fdsStep_ = 0;
    fdsTarget_ = -1;
    fdsRequest_.store(0);
    fdsAutoDirty_.store(true);
    fdsBusy_.store(false);
    fdsStatus_.store(api_.den_fds_status ? api_.den_fds_status() : -1);
    romPath_ = romPath;
    guardActive_ = false;
    rewindActive_ = false;
    gameLoaded_ = true;
    framesSinceAutoFlush_ = 0;
    srmOnDisk_ = false;
    if (!coreWritesSrm()) srmOnDisk_ = readSrmIntoCore();
    lastFlushedSram_ = sramSnapshot();  // what's on disk (or blank RAM for a new game)
    sramAtLoad_ = lastFlushedSram_;
    DEN_LOGI("game loaded: %.3f fps, %.0f Hz audio", avInfo_.timing.fps, avInfo_.timing.sample_rate);
    return true;
}

void LibretroHost::unloadGame() {
    if (!gameLoaded_) return;
    if (!coreWritesSrm()) {
        // We write the .srm ourselves; flushSram() already respects the rewind save guard.
        flushSram();
        api_.unload_game();
        gameLoaded_ = false;
        guardActive_ = false;
        fdsStatus_.store(-1);
        return;
    }
    // bsnes always writes the .srm while unloading. If a rewind reverted battery RAM and the
    // game hasn't saved since, put the newer .srm back afterwards.
    std::vector<uint8_t> keep;
    std::string srmPath;
    bool restore = false;
    if (guardActive_ && sramUnchangedSinceRewind()) {
        std::string base = romPath_.substr(romPath_.find_last_of('/') + 1);
        base = base.substr(0, base.find_last_of('.'));
        srmPath = saveDir_ + "/" + base + ".srm";
        if (FILE* f = std::fopen(srmPath.c_str(), "rb")) {
            uint8_t buf[4096];
            size_t n;
            while ((n = std::fread(buf, 1, sizeof(buf), f)) > 0) keep.insert(keep.end(), buf, buf + n);
            std::fclose(f);
            restore = true;
        }
    }
    api_.unload_game();
    if (restore) {
        // Atomic: write a temporary file, then rename it over the .srm. A crash or power cut
        // mid-write leaves the newer save intact instead of a truncated file.
        const std::string tmp = srmPath + ".tmp";
        bool written = false;
        if (FILE* f = std::fopen(tmp.c_str(), "wb")) {
            written = std::fwrite(keep.data(), 1, keep.size(), f) == keep.size();
            written = (std::fflush(f) == 0) && written;
            written = (std::fclose(f) == 0) && written;
        }
        if (written && std::rename(tmp.c_str(), srmPath.c_str()) == 0) {
            DEN_LOGI("save guard: kept the newer battery save on unload");
        } else {
            std::remove(tmp.c_str());
            DEN_LOGW("save guard: couldn't restore the newer battery save");
        }
    }
    gameLoaded_ = false;
    guardActive_ = false;
}

void LibretroHost::setPortDevice(int port, unsigned device) {
    if (port < 0 || port >= kMaxPorts) return;
    portDevice_[port].store(device);
    portDevicesPending_.store(true);
}

void LibretroHost::applyPortDevices() {
    portDevicesPending_.store(false);
    for (int p = 0; p < kMaxPorts; ++p) api_.set_controller_port_device(p, portDevice_[p].load());
}

void LibretroHost::runFdsRequests() {
    if (!api_.den_fds_status || !api_.den_fds_command) return;
    const int status = api_.den_fds_status();
    if (status >= 0 && api_.den_fds_set_auto && fdsAutoDirty_.exchange(false)) {
        api_.den_fds_set_auto(fdsAutoSwitch_.load() ? 1 : 0);
    }
    const int packed = fdsRequest_.exchange(0);
    const int request = packed & 0xFF;
    const int arg = (packed >> 8) & 0xFF;
    if (request != 0 && status >= 0) {
        const int sides = status & 0x0F;
        const int selected = (status >> 4) & 0x0F;
        switch (static_cast<FdsAction>(request - 1)) {
            case FdsAction::Eject: api_.den_fds_command(0, 0); fdsStep_ = 0; break;
            case FdsAction::Insert: api_.den_fds_command(1, 0); fdsStep_ = 0; break;
            case FdsAction::NextSide: api_.den_fds_command(2, 0); fdsStep_ = 0; break;
            case FdsAction::Flip:
                // The other side of this disk (A <-> B); one-sided disks: the next one.
                fdsTarget_ = ((selected ^ 1) < sides) ? (selected ^ 1) : (selected + 1) % (sides > 0 ? sides : 1);
                api_.den_fds_command(0, 0);   // eject now ...
                fdsStep_ = kFdsSwapFrames;    // ... the side goes in after the game saw it empty
                break;
            case FdsAction::InsertSide:
                if (arg < sides) {
                    fdsTarget_ = arg;
                    api_.den_fds_command(0, 0);
                    fdsStep_ = kFdsSwapFrames;
                }
                break;
        }
    } else if (fdsStep_ > 0 && --fdsStep_ == 0) {
        if (fdsTarget_ >= 0) {
            api_.den_fds_command(3, fdsTarget_);  // select the side (drive is empty)
        } else {
            api_.den_fds_command(2, 0);
        }
        api_.den_fds_command(1, 0);
        fdsTarget_ = -1;
    }
    fdsStatus_.store(api_.den_fds_status(), std::memory_order_relaxed);
}

void LibretroHost::pushMessage(const char* text) {
    if (!text || !*text) return;
    std::lock_guard<std::mutex> lock(messagesMutex_);
    if (messages_.size() >= 8) messages_.erase(messages_.begin());
    messages_.emplace_back(text);
}

bool LibretroHost::pollMessage(std::string& out) {
    std::lock_guard<std::mutex> lock(messagesMutex_);
    if (messages_.empty()) return false;
    out = messages_.front();
    messages_.erase(messages_.begin());
    return true;
}

void LibretroHost::setPointer(int x, int y, bool down, uint32_t scopeButtons) {
    pointerX_.store(x);
    pointerY_.store(y);
    scopeButtons_.store(scopeButtons);
    pointerDown_.store(down);
}

void LibretroHost::runFrame() {
    if (!gameLoaded_) return;
    if (overridesPending_.load()) applyOverrides();
    if (portDevicesPending_.load()) applyPortDevices();
    if (api_.den_fds_status) runFdsRequests();
    if (coinFrames_.load(std::memory_order_relaxed) > 0) coinFrames_.fetch_sub(1);
    if (runAhead_.load(std::memory_order_relaxed) && !rewindActive_) {
        hideVideo_ = true;                  // 1) the real frame: its sound plays, picture hidden
        api_.run();
        hideVideo_ = false;
        if (serialize(runAheadState_)) {
            hideAudio_ = true;              // 2) one frame ahead: picture shown, sound dropped
            api_.run();
            hideAudio_ = false;
            unserialize(runAheadState_.data(), runAheadState_.size());  // 3) back on the timeline
        }
    } else {
        api_.run();
    }
    // Fast disk loading: while the drive moves data (and nobody is rewinding or flipping),
    // run extra frames whose picture and sound are dropped.
    if (api_.den_fds_busy && fdsStatus_.load(std::memory_order_relaxed) >= 0) {
        bool busy = api_.den_fds_busy() != 0;
        fdsBusy_.store(busy, std::memory_order_relaxed);
        if (busy && fdsFastLoad_.load(std::memory_order_relaxed) && !rewindActive_ && fdsStep_ == 0) {
            hideVideo_ = true;
            hideAudio_ = true;
            for (int i = 0; i < kFdsFastFrames && api_.den_fds_busy(); ++i) api_.run();
            hideVideo_ = false;
            hideAudio_ = false;
        }
    }
    framesRun_.fetch_add(1);
    if (++framesSinceAutoFlush_ >= kAutoFlushFrames) {
        framesSinceAutoFlush_ = 0;
        autoFlushSram();
    }
}

void LibretroHost::reset() {
    if (gameLoaded_) api_.reset();
}

bool LibretroHost::flushSram() {
    if (!gameLoaded_) return false;
    if (!coreWritesSrm() && !api_.get_memory_data) return false;
    if (guardActive_) {
        if (sramUnchangedSinceRewind()) return true;  // disk already holds the newer save
        guardActive_ = false;  // the game saved again after the rewind: that save wins
    }
    if (coreWritesSrm()) {
        api_.bsnes_flush_sram();
        return true;
    }
    return writeSrmFromCore();
}

std::string LibretroHost::srmPath() const {
    std::string base = romPath_.substr(romPath_.find_last_of('/') + 1);
    base = base.substr(0, base.find_last_of('.'));
    return saveDir_ + "/" + base + ".srm";
}

bool LibretroHost::readSrmIntoCore() {
    if (!api_.get_memory_data || !api_.get_memory_size) return false;
    auto* ram = static_cast<uint8_t*>(api_.get_memory_data(RETRO_MEMORY_SAVE_RAM));
    const size_t size = api_.get_memory_size(RETRO_MEMORY_SAVE_RAM);
    if (!ram || size == 0) return false;
    FILE* f = std::fopen(srmPath().c_str(), "rb");
    if (!f) return false;
    // Disk games: the save is the whole disk image, so it must be exactly that size. Older
    // builds could write a stale cartridge save (8 KB) for a disk game (FCEUmm patch 0003
    // fixes the cause); loading it would overwrite the start of side A. Ignore it instead:
    // the next disk write replaces it with the real image.
    if (api_.den_fds_status && api_.den_fds_status() >= 0) {
        std::fseek(f, 0, SEEK_END);
        const long fileSize = std::ftell(f);
        std::fseek(f, 0, SEEK_SET);
        if (fileSize != static_cast<long>(size)) {
            std::fclose(f);
            DEN_LOGW("disk save is %ld bytes, the disk is %zu: ignored", fileSize, size);
            return false;
        }
    }
    const size_t n = std::fread(ram, 1, size, f);  // shorter files (other emulators) load what they hold
    std::fclose(f);
    DEN_LOGI("battery save loaded (%zu bytes)", n);
    return true;
}

bool LibretroHost::writeSrmFromCore() {
    const std::vector<uint8_t> now = sramSnapshot();
    if (now.empty()) return false;
    // A game that never touched battery RAM gets no .srm file (no clutter for every game).
    if (!srmOnDisk_ && now == sramAtLoad_) return true;
    const std::string path = srmPath();
    const std::string tmp = path + ".tmp";
    bool written = false;
    if (FILE* f = std::fopen(tmp.c_str(), "wb")) {
        written = std::fwrite(now.data(), 1, now.size(), f) == now.size();
        written = (std::fflush(f) == 0) && written;
        written = (std::fclose(f) == 0) && written;
    }
    // Atomic: a crash or power cut mid-write never leaves a truncated save behind.
    if (written && std::rename(tmp.c_str(), path.c_str()) == 0) {
        srmOnDisk_ = true;
        return true;
    }
    std::remove(tmp.c_str());
    DEN_LOGW("couldn't write the battery save");
    return false;
}

void LibretroHost::autoFlushSram() {
    if (!gameLoaded_ || rewindActive_) return;
    std::vector<uint8_t> now = sramSnapshot();
    if (now.empty() || now == lastFlushedSram_) return;
    if (flushSram()) lastFlushedSram_ = std::move(now);
}

std::vector<uint8_t> LibretroHost::sramSnapshot() {
    std::vector<uint8_t> out;
    if (!gameLoaded_) return out;
    if (!api_.bsnes_sram_regions) {
        // Standard libretro: one battery-RAM block.
        if (!api_.get_memory_data || !api_.get_memory_size) return out;
        const auto* p = static_cast<const uint8_t*>(api_.get_memory_data(RETRO_MEMORY_SAVE_RAM));
        const size_t n = api_.get_memory_size(RETRO_MEMORY_SAVE_RAM);
        if (p && n) out.assign(p, p + n);
        return out;
    }
    void* data[16];
    size_t sizes[16];
    const unsigned n = api_.bsnes_sram_regions(data, sizes, 16);
    for (unsigned i = 0; i < n; ++i) {
        const auto* p = static_cast<const uint8_t*>(data[i]);
        if (p) out.insert(out.end(), p, p + sizes[i]);
    }
    return out;
}

bool LibretroHost::sramUnchangedSinceRewind() {
    return sramSnapshot() == sramAfterRewind_;
}

void LibretroHost::beginRewind() {
    if (!gameLoaded_) return;
    flushSram();  // newest progress goes to disk first (respects an earlier guard)
    sramBeforeRewind_ = sramSnapshot();
    lastFlushedSram_ = sramBeforeRewind_;
    rewindActive_ = true;
}

void LibretroHost::endRewind() {
    if (!gameLoaded_) return;
    sramAfterRewind_ = sramSnapshot();
    rewindActive_ = false;
    // Only guard if this rewind actually changed battery RAM (keeps an earlier guard if so).
    if (sramAfterRewind_ != sramBeforeRewind_) guardActive_ = true;
}

size_t LibretroHost::serializeSize() {
    return gameLoaded_ ? api_.serialize_size() : 0;
}

bool LibretroHost::serialize(std::vector<uint8_t>& out) {
    const size_t size = serializeSize();
    if (size == 0) return false;
    out.resize(size);
    return api_.serialize(out.data(), size);
}

bool LibretroHost::unserialize(const uint8_t* data, size_t size) {
    return gameLoaded_ && api_.unserialize(data, size);
}

bool LibretroHost::saveStateFile(const std::string& path, std::string& error) {
    std::vector<uint8_t> state;
    if (!serialize(state)) {
        error = "the core couldn't save its state";
        return false;
    }
    return writeStateFile(path, state, error);
}

bool LibretroHost::loadStateFile(const std::string& path, std::string& error) {
    if (!gameLoaded_) {
        error = "no game running";
        return false;
    }
    std::vector<uint8_t> state;
    if (!readStateFile(path, state, error)) return false;
    if (state.size() != serializeSize()) {
        error = "this save state was made with a different version of the emulator";
        return false;
    }
    beginRewind();  // same protection as rewinding: the newer .srm on disk survives
    const bool ok = unserialize(state.data(), state.size());
    endRewind();
    if (!ok) error = "the core couldn't load this save state";
    return ok;
}

// Emulation thread only. Copies on demand (screenshots, thumbnails) instead of every frame.
bool LibretroHost::copyLastFrame(std::vector<uint16_t>& pixels, int& width, int& height) const {
    const Frame* f = frames_.newestPublished();
    if (!f || f->width <= 0 || f->height <= 0) return false;
    pixels.assign(f->pixels.begin(), f->pixels.begin() + static_cast<long>(f->width) * f->height);
    width = f->width;
    height = f->height;
    return true;
}

void LibretroHost::cheatReset() {
    if (gameLoaded_) api_.cheat_reset();
}

void LibretroHost::cheatSet(unsigned index, bool enabled, const std::string& code) {
    if (gameLoaded_) api_.cheat_set(index, enabled, code.c_str());
}

void LibretroHost::setButtons(int port, uint32_t mask) {
    if (port >= 0 && port < kMaxPorts) buttons_[port].store(mask, std::memory_order_relaxed);
}

// ------------------------------------------------------------------------------------------
// Core options
// ------------------------------------------------------------------------------------------
void LibretroHost::registerVariables(const retro_variable* vars) {
    variables_.clear();
    for (; vars && vars->key; ++vars) {
        // Format: "Description; first|second|third" - the first value is the default.
        Variable v;
        const char* semi = std::strchr(vars->value, ';');
        std::string list = semi ? std::string(semi + 1) : std::string(vars->value);
        size_t start = list.find_first_not_of(' ');
        list = start == std::string::npos ? std::string() : list.substr(start);
        size_t pos = 0;
        while (pos <= list.size()) {
            size_t bar = list.find('|', pos);
            if (bar == std::string::npos) bar = list.size();
            if (bar > pos) v.values.push_back(list.substr(pos, bar - pos));
            pos = bar + 1;
        }
        if (!v.values.empty()) v.current = v.values.front();
        variables_[vars->key] = std::move(v);
    }
    applyOverrides();
}

const char* LibretroHost::variableValue(const char* key) {
    auto it = variables_.find(key);
    if (it != variables_.end()) return it->second.current.c_str();
    // Options our own core patches read but don't declare (none for FCEUmm today).
    std::lock_guard<std::mutex> lock(overridesMutex_);
    auto o = overrides_.find(key);
    if (o == overrides_.end()) return nullptr;
    undeclared_[key] = o->second;  // stable storage for the returned pointer
    return undeclared_[key].c_str();
}

// ------------------------------------------------------------------------------------------
// libretro callbacks (static; libretro has exactly one core per process)
// ------------------------------------------------------------------------------------------
bool LibretroHost::onEnvironment(unsigned cmd, void* data) {
    LibretroHost& h = get();
    switch (cmd) {
        case RETRO_ENVIRONMENT_GET_LOG_INTERFACE:
            static_cast<retro_log_callback*>(data)->log = &LibretroHost::onLog;
            return true;
        case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT: {
            auto fmt = *static_cast<const retro_pixel_format*>(data);
            if (fmt > RETRO_PIXEL_FORMAT_RGB565) return false;
            h.pixelFormat_ = fmt;
            return true;
        }
        case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY:
            *static_cast<const char**>(data) = h.systemDir_.c_str();
            return true;
        case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY:
            *static_cast<const char**>(data) = h.saveDir_.c_str();
            return true;
        case RETRO_ENVIRONMENT_GET_CAN_DUPE:
            *static_cast<bool*>(data) = true;
            return true;
        case RETRO_ENVIRONMENT_GET_INPUT_BITMASKS:
            return true;
        case RETRO_ENVIRONMENT_SET_VARIABLES:
            h.registerVariables(static_cast<const retro_variable*>(data));
            return true;
        case RETRO_ENVIRONMENT_GET_VARIABLE: {
            auto* var = static_cast<retro_variable*>(data);
            var->value = h.variableValue(var->key);
            return var->value != nullptr;
        }
        case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE:
            *static_cast<bool*>(data) = h.variablesUpdated_;
            h.variablesUpdated_ = false;
            return true;
        case RETRO_ENVIRONMENT_GET_CORE_OPTIONS_VERSION:
            *static_cast<unsigned*>(data) = 0;  // classic SET_VARIABLES is all we need
            return true;
        case RETRO_ENVIRONMENT_SET_GEOMETRY:
            h.avInfo_.geometry = *static_cast<const retro_game_geometry*>(data);
            return true;
        case RETRO_ENVIRONMENT_SET_SYSTEM_AV_INFO:
            h.avInfo_ = *static_cast<const retro_system_av_info*>(data);
            h.configureAudio();  // e.g. NTSC <-> PAL changes the core's audio rate
            return true;
        case RETRO_ENVIRONMENT_GET_MESSAGE_INTERFACE_VERSION:
            *static_cast<unsigned*>(data) = 1;
            return true;
        case RETRO_ENVIRONMENT_SET_MESSAGE:
            h.pushMessage(static_cast<const retro_message*>(data)->msg);
            return true;
        case RETRO_ENVIRONMENT_SET_MESSAGE_EXT: {
            const auto* m = static_cast<const retro_message_ext*>(data);
            if (m->level >= RETRO_LOG_INFO && m->type != RETRO_MESSAGE_TYPE_STATUS) h.pushMessage(m->msg);
            return true;
        }
        case RETRO_ENVIRONMENT_GET_LANGUAGE:
            *static_cast<unsigned*>(data) = RETRO_LANGUAGE_ENGLISH;
            return true;
        case RETRO_ENVIRONMENT_SET_PERFORMANCE_LEVEL:
        case RETRO_ENVIRONMENT_SET_INPUT_DESCRIPTORS:
        case RETRO_ENVIRONMENT_SET_CONTROLLER_INFO:
        case RETRO_ENVIRONMENT_SET_MEMORY_MAPS:
        case RETRO_ENVIRONMENT_SET_SUBSYSTEM_INFO:
        case RETRO_ENVIRONMENT_SET_SUPPORT_ACHIEVEMENTS:
        case RETRO_ENVIRONMENT_SET_SERIALIZATION_QUIRKS:
            return true;  // acknowledged; nothing to do
        default:
            return false;
    }
}

void LibretroHost::onVideo(const void* data, unsigned width, unsigned height, size_t pitch) {
    if (!data) return;  // duplicate frame: keep showing the previous one
    LibretroHost& h = get();
    if (h.hideVideo_) return;
    Frame& f = h.frames_.backFrame();
    const unsigned w = width > Frame::kMaxWidth ? Frame::kMaxWidth : width;
    const unsigned hgt = height > Frame::kMaxHeight ? Frame::kMaxHeight : height;
    f.width = static_cast<int>(w);
    f.height = static_cast<int>(hgt);
    const auto* src = static_cast<const uint8_t*>(data);
    uint16_t* dst = f.pixels.data();
    for (unsigned y = 0; y < hgt; ++y) {
        const uint8_t* row = src + y * pitch;
        uint16_t* out = dst + y * w;
        switch (h.pixelFormat_) {
            case RETRO_PIXEL_FORMAT_RGB565:
                std::memcpy(out, row, w * 2);
                break;
            case RETRO_PIXEL_FORMAT_XRGB8888: {
                const auto* in = reinterpret_cast<const uint32_t*>(row);
                for (unsigned x = 0; x < w; ++x) out[x] = xrgb8888To565(in[x]);
                break;
            }
            default: {  // 0RGB1555 (bsnes default)
                const auto* in = reinterpret_cast<const uint16_t*>(row);
                for (unsigned x = 0; x < w; ++x) out[x] = rgb1555To565(in[x]);
                break;
            }
        }
    }
    h.frames_.publish();
}

void LibretroHost::onAudioSample(int16_t left, int16_t right) {
    const int16_t frame[2] = {left, right};
    onAudioBatch(frame, 1);
}

size_t LibretroHost::onAudioBatch(const int16_t* data, size_t frames) {
    LibretroHost& h = get();
    if (h.hideAudio_) return frames;  // run-ahead's look-ahead frame (keeps the resampler continuous)
    if (h.resampler_.active()) {
        // Always resample (keeps the filter's history continuous), even while muted.
        h.resampler_.process(data, frames, h.resampled_);
        if (!h.audioMuted_.load(std::memory_order_relaxed))
            h.audio_.write(h.resampled_.data(), h.resampled_.size() / 2);
    } else if (!h.audioMuted_.load(std::memory_order_relaxed)) {
        h.audio_.write(data, frames);
    }
    return frames;
}

void LibretroHost::configureAudio() {
    const double rate = avInfo_.timing.sample_rate;
    // Rates above 96 kHz (no phone plays those natively) are converted here, so the ring and
    // the audio device run at a normal rate and the pacing maths stays the same.
    resampler_.configure(rate, rate > 96000.0 ? kOutputRate : rate);
}

void LibretroHost::onInputPoll() {}

int16_t LibretroHost::onInputState(unsigned port, unsigned device, unsigned /*index*/, unsigned id) {
    LibretroHost& h = get();
    switch (device & RETRO_DEVICE_MASK) {
        case RETRO_DEVICE_POINTER: {  // the core's touchscreen Zapper
            const uint32_t extra = h.scopeButtons_.load();
            const bool down = h.pointerDown_.load();
            switch (id) {
                case RETRO_DEVICE_ID_POINTER_X: return static_cast<int16_t>(h.pointerX_.load());
                case RETRO_DEVICE_ID_POINTER_Y: return static_cast<int16_t>(h.pointerY_.load());
                case RETRO_DEVICE_ID_POINTER_PRESSED: return (down || extra) ? 1 : 0;
                case RETRO_DEVICE_ID_POINTER_COUNT: return down ? 1 : 0;
                default: return 0;
            }
        }
        case RETRO_DEVICE_MOUSE: {
            auto clamp16 = [](int v) { return static_cast<int16_t>(v < -32767 ? -32767 : v > 32767 ? 32767 : v); };
            switch (id) {
                case RETRO_DEVICE_ID_MOUSE_X: return clamp16(h.mouseDx_.exchange(0));
                case RETRO_DEVICE_ID_MOUSE_Y: return clamp16(h.mouseDy_.exchange(0));
                case RETRO_DEVICE_ID_MOUSE_LEFT: return (h.mouseButtons_.load() & 1u) ? 1 : 0;
                case RETRO_DEVICE_ID_MOUSE_RIGHT: return (h.mouseButtons_.load() & 2u) ? 1 : 0;
                default: return 0;
            }
        }
        case RETRO_DEVICE_JOYPAD: break;
        default: return 0;
    }
    if (port >= kMaxPorts) return 0;
    uint32_t mask = applyTurbo(h.buttons_[port].load(std::memory_order_relaxed),
                               h.turboMask_.load(std::memory_order_relaxed),
                               h.framesRun_.load(std::memory_order_relaxed),
                               h.turboPeriod_.load(std::memory_order_relaxed));
    if (port == 0 && h.coinFrames_.load(std::memory_order_relaxed) > 0) mask |= 1u << RETRO_DEVICE_ID_JOYPAD_R2;
    if (id == RETRO_DEVICE_ID_JOYPAD_MASK) return static_cast<int16_t>(mask & 0xFFFF);
    return (mask >> id) & 1u ? 1 : 0;
}

void LibretroHost::onLog(enum retro_log_level level, const char* fmt, ...) {
#if defined(NDEBUG) && defined(__ANDROID__)
    // Release: the core's chatter (which can include file names) stays out of logcat.
    if (level < RETRO_LOG_ERROR) return;
#endif
    char buf[1024];
    va_list args;
    va_start(args, fmt);
    std::vsnprintf(buf, sizeof(buf), fmt, args);
    va_end(args);
    if (level >= RETRO_LOG_WARN) {
        DEN_LOGW("core: %s", buf);
    } else {
        DEN_LOGD("core: %s", buf);
    }
}

}  // namespace den
