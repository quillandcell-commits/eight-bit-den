// 8-Bit Den - streaming audio resampler (stereo int16), host-tested.
// Copyright (C) 2026 Quill and Cell LLC. Licensed under the GNU GPL v3 or later (see LICENSE).
//
// Cores that produce audio at an unusual rate (ClownMDEmu: the PSG clock, ~223.7 kHz NTSC /
// ~221.7 kHz PAL) are converted to the device rate here, on the emulation thread, with a
// band-limited windowed-sinc filter. The audio ring and the pacing logic then only ever see
// the output rate, and the real-time audio callback stays cheap.
#pragma once

#include <cstddef>
#include <cstdint>
#include <memory>
#include <vector>

namespace den {

class AudioResampler {
public:
    AudioResampler();
    ~AudioResampler();
    AudioResampler(const AudioResampler&) = delete;
    AudioResampler& operator=(const AudioResampler&) = delete;

    // Sets up inRate -> outRate. Rates within 0.5 % of each other need no conversion:
    // active() is then false and process() copies the input.
    void configure(double inRate, double outRate);
    bool active() const { return active_; }
    double outputRate() const { return outRate_; }

    // Converts [frames] interleaved stereo frames, appending to [out] (cleared first).
    void process(const int16_t* in, size_t frames, std::vector<int16_t>& out);

    // Forgets buffered input (after loading a state or a game).
    void reset();

private:
    struct Impl;
    std::unique_ptr<Impl> impl_;
    bool active_ = false;
    double inRate_ = 0, outRate_ = 0;
};

}  // namespace den
