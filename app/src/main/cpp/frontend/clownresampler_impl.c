/* clownresampler (0BSD, https://github.com/Clownacy/clownresampler), compiled once for the
   frontend's AudioResampler. ClownMDEmu outputs audio at the PSG rate (~223.7 kHz); this
   windowed-sinc (Lanczos) resampler brings it down to the 48 kHz the audio device plays. */
#define CLOWNRESAMPLER_IMPLEMENTATION
#include "clownresampler.h"
