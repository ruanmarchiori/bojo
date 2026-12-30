#pragma once
// Muda a afinação por linha de atraso com duas cabeças de leitura e janela cruzada (sin²).
// Usado dentro da cauda do Shimmer, onde o "chiado" típico desse método some no reverb.
#include <cmath>

#include "dsp/Blocks.h"

namespace bojo {

class PitchShifter {
public:
    void init(float fs) {
        win_ = 0.06f * fs;  // janela de 60 ms
        line_.init(int(win_) + 8);
        clear();
    }
    void clear() { line_.clear(); phase_ = 0.f; }

    /** +12 = uma oitava acima, -12 = uma abaixo. */
    void setSemitones(float st) { ratio_ = std::pow(2.f, st / 12.f); }

    float process(float x) {
        line_.write(x);
        // O atraso muda (1 - razão) amostras por amostra: encurtar sobe a afinação.
        phase_ += (1.f - ratio_) / win_;
        phase_ -= std::floor(phase_);
        float out = 0.f;
        for (int k = 0; k < 2; ++k) {
            float p = phase_ + 0.5f * float(k);
            if (p >= 1.f) p -= 1.f;
            const float w = std::sin(kPi * p);
            out += line_.read(2.f + p * win_) * w * w;  // as duas janelas somam 1
        }
        return out;
    }

private:
    DelayLine line_;
    float win_ = 2880.f;
    float ratio_ = 2.f;
    float phase_ = 0.f;
};

/**
 * O mesmo afinador para vários canais de uma vez (as 8 linhas do reverb). A janela é igual
 * para todos, então os pesos são calculados uma vez por amostra: cada canal custa só 2 leituras.
 */
template <int C>
class MultiPitchShifter {
public:
    void init(float fs) {
        win_ = 0.06f * fs;
        for (auto &l : lines_) l.init(int(win_) + 8);
        clear();
    }
    void clear() { for (auto &l : lines_) l.clear(); phase_ = 0.f; }
    void setSemitones(float st) { ratio_ = std::pow(2.f, st / 12.f); }

    /** Troca cada x[c] pela versão afinada. */
    void process(float *x) {
        phase_ += (1.f - ratio_) / win_;
        phase_ -= std::floor(phase_);
        float p0 = phase_, p1 = phase_ + 0.5f;
        if (p1 >= 1.f) p1 -= 1.f;
        const float s0 = std::sin(kPi * p0), s1 = std::sin(kPi * p1);
        const float w0 = s0 * s0, w1 = s1 * s1, d0 = 2.f + p0 * win_, d1 = 2.f + p1 * win_;
        for (int c = 0; c < C; ++c) {
            lines_[c].write(x[c]);
            x[c] = lines_[c].read(d0) * w0 + lines_[c].read(d1) * w1;
        }
    }

private:
    DelayLine lines_[C];
    float win_ = 2880.f;
    float ratio_ = 2.f;
    float phase_ = 0.f;
};

}  // namespace bojo
