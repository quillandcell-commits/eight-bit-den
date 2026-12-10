// 8-Bit Den - streaming audio resampler (see audio_resampler.h).
// Copyright (C) 2026 Quill and Cell LLC. Licensed under the GNU GPL v3 or later (see LICENSE).
#include "audio_resampler.h"

#include <algorithm>
#include <cmath>

#include "clownresampler.h"

namespace den {

namespace {
const ClownResampler_Precomputed& precomputed() {
    static const ClownResampler_Precomputed table = [] {
        ClownResampler_Precomputed t;
        ClownResampler_Precompute(&t);
        return t;
    }();
    return table;
}

struct Feed {
    const int16_t* in;
    size_t remaining;
    std::vector<int16_t>* out;
};

size_t inputCallback(void* user, cc_s16l* buffer, size_t totalFrames) {
    auto* f = static_cast<Feed*>(user);
    const size_t n = std::min(totalFrames, f->remaining);
    for (size_t i = 0; i < n * 2; ++i) buffer[i] = f->in[i];
    f->in += n * 2;
    f->remaining -= n;
    return n;
}

cc_bool outputCallback(void* user, const cc_s32f* frame, cc_u8f totalSamples) {
    auto* f = static_cast<Feed*>(user);
    for (cc_u8f i = 0; i < totalSamples; ++i) {
        const long v = static_cast<long>(frame[i]);
        f->out->push_back(static_cast<int16_t>(std::clamp<long>(v, -32768, 32767)));
    }
    return cc_true;
}
}  // namespace

struct AudioResampler::Impl {
    ClownResampler_HighLevel_State state;
};

AudioResampler::AudioResampler() : impl_(new Impl()) {}
AudioResampler::~AudioResampler() = default;

void AudioResampler::configure(double inRate, double outRate) {
    inRate_ = inRate;
    outRate_ = outRate;
    active_ = inRate > 0 && outRate > 0 && std::fabs(inRate - outRate) > outRate * 0.005;
    reset();
}

void AudioResampler::reset() {
    if (!active_) return;
    const auto in = static_cast<cc_u32f>(std::lround(inRate_));
    const auto out = static_cast<cc_u32f>(std::lround(outRate_));
    // Low-pass at the output rate: removes everything the output can't represent (no aliasing).
    if (!ClownResampler_HighLevel_Init(&impl_->state, 2, in, out, out)) active_ = false;
}

void AudioResampler::process(const int16_t* in, size_t frames, std::vector<int16_t>& out) {
    out.clear();
    if (!active_) {
        out.assign(in, in + frames * 2);
        return;
    }
    out.reserve(static_cast<size_t>(double(frames) * outRate_ / inRate_) * 2 + 16);
    Feed feed{in, frames, &out};
    ClownResampler_HighLevel_Resample(&impl_->state, &precomputed(), inputCallback, outputCallback, &feed);
}

}  // namespace den
