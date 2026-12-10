// 8-Bit Den - where the game picture goes on the screen (pure math, no GL: host-tested).
// Copyright (C) 2026 Quill and Cell LLC. Licensed under the GNU GPL v3 or later (see LICENSE).
//
//   * aspect: square pixels (8:7 for 256x224), 4:3 TV shape, or Stretch (fill the whole screen in landscape;
//     in portrait, the full width at 4:3 so the touch controls keep their space below)
//   * integer scaling: every console pixel the same size (ignored by Stretch)
//   * size: 50-100 % of the largest picture that fits
//   * position: 0 = against the top, 0.5 = centred, 1 = against the bottom of the free space
//     (clip-on controllers cover part of the screen; foldable users like the top half)
#pragma once

#include <algorithm>
#include <cmath>

namespace den {

// Values match the Kotlin AspectMode enum.
enum class AspectMode : int { PixelPerfect8x7 = 0, Crt4x3 = 1, Stretch = 2 };

struct PictureRect {
    int x = 0;  // from the left
    int top = 0;  // from the top (Android order; GL wants surfaceH - top - h)
    int w = 0;
    int h = 0;
};

inline PictureRect computePictureRect(int surfaceW, int surfaceH, int frameW, int frameH, AspectMode aspect,
                                      bool integerScale, int sizePercent, float position) {
    PictureRect r;
    if (surfaceW <= 0 || surfaceH <= 0 || frameW <= 0 || frameH <= 0) return r;
    const double size = std::clamp(sizePercent, 50, 100) / 100.0;
    const double pos = std::clamp(static_cast<double>(position), 0.0, 1.0);

    double w, h;
    if (aspect == AspectMode::Stretch) {
        if (surfaceW >= surfaceH) {
            w = surfaceW;
            h = surfaceH;
        } else {
            w = surfaceW;
            h = std::min<double>(surfaceH, surfaceW * 3.0 / 4.0);
        }
        w *= size;
        h *= size;
    } else {
        // NES: 256x240, minus whatever overscan the player crops (usually 8 lines top and
        // bottom: 256x224). FCEUmm's NTSC filter widens each line ~2.35x (256 -> 602 columns);
        // those columns are not extra picture, so they're squeezed back into the same shape.
        //  * square pixels ("8:7", raw): every console pixel square, 256x224 -> 8:7
        //  * 4:3 TV: the full-width picture is 4:3, whatever is cropped from top/bottom
        const double logicalW = frameW > 400 ? frameW * 256.0 / 602.0 : frameW;
        const double displayH = frameH;
        const double displayW = aspect == AspectMode::Crt4x3 ? displayH * 4.0 / 3.0 * (logicalW / 256.0) : logicalW;
        double scale = std::min(surfaceW / displayW, surfaceH / displayH) * size;
        if (integerScale && scale >= 1.0) scale = std::floor(scale);
        w = displayW * scale;
        h = displayH * scale;
    }
    r.w = static_cast<int>(std::lround(w));
    r.h = static_cast<int>(std::lround(h));
    r.x = (surfaceW - r.w) / 2;
    r.top = static_cast<int>(std::lround((surfaceH - r.h) * pos));
    return r;
}

}  // namespace den
