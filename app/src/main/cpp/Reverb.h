#pragma once
// Reverb simples (estilo Schroeder/Moorer, 8 filtros pente + 4 passa-tudo por canal).
// Etapa 1: serve só para confirmar o caminho do som; o Hall de verdade vem na etapa 2.
#include <array>
#include <cmath>
#include <vector>

namespace bojo {

class Comb {
public:
    void init(int size) { buf_.assign(size, 0.f); idx_ = 0; store_ = 0.f; }
    float process(float in, float feedback, float damp) {
        float out = buf_[idx_];
        store_ = out * (1.f - damp) + store_ * damp;
        buf_[idx_] = in + store_ * feedback;
        if (++idx_ >= static_cast<int>(buf_.size())) idx_ = 0;
        return out;
    }
    void clear() { std::fill(buf_.begin(), buf_.end(), 0.f); store_ = 0.f; }
private:
    std::vector<float> buf_;
    int idx_ = 0;
    float store_ = 0.f;
};

class Allpass {
public:
    void init(int size) { buf_.assign(size, 0.f); idx_ = 0; }
    float process(float in) {
        float b = buf_[idx_];
        float out = b - in;
        buf_[idx_] = in + b * 0.5f;
        if (++idx_ >= static_cast<int>(buf_.size())) idx_ = 0;
        return out;
    }
    void clear() { std::fill(buf_.begin(), buf_.end(), 0.f); }
private:
    std::vector<float> buf_;
    int idx_ = 0;
};

class SimpleReverb {
public:
    void init(int sampleRate) {
        // Tamanhos clássicos (em amostras a 44,1 kHz), escalados para a taxa real.
        static const int kComb[8] = {1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617};
        static const int kAll[4] = {556, 441, 341, 225};
        const float s = sampleRate / 44100.f;
        const int spread = static_cast<int>(23 * s);
        for (int i = 0; i < 8; ++i) {
            combL_[i].init(static_cast<int>(kComb[i] * s));
            combR_[i].init(static_cast<int>(kComb[i] * s) + spread);
        }
        for (int i = 0; i < 4; ++i) {
            allL_[i].init(static_cast<int>(kAll[i] * s));
            allR_[i].init(static_cast<int>(kAll[i] * s) + spread);
        }
    }
    void clear() {
        for (auto &c : combL_) c.clear();
        for (auto &c : combR_) c.clear();
        for (auto &a : allL_) a.clear();
        for (auto &a : allR_) a.clear();
    }
    // Entrada mono, saída estéreo só com o efeito (100% wet).
    void process(float in, float &outL, float &outR) {
        const float x = in * 0.015f;  // ganho fixo de entrada do Freeverb
        float l = 0.f, r = 0.f;
        for (int i = 0; i < 8; ++i) {
            l += combL_[i].process(x, feedback_, damp_);
            r += combR_[i].process(x, feedback_, damp_);
        }
        for (int i = 0; i < 4; ++i) {
            l = allL_[i].process(l);
            r = allR_[i].process(r);
        }
        outL = l;
        outR = r;
    }
private:
    std::array<Comb, 8> combL_, combR_;
    std::array<Allpass, 4> allL_, allR_;
    float feedback_ = 0.86f;  // cauda longa (~4 s)
    float damp_ = 0.35f;      // agudos suaves, bom para violão
};

}  // namespace bojo
