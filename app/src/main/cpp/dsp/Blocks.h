#pragma once
// Blocos básicos de DSP usados por todos os pedais. C++ puro.
#include <algorithm>
#include <cmath>
#include <vector>

namespace bojo {

constexpr float kPi = 3.14159265358979f;

/** Filtro passa-baixa de 1 polo. */
struct OnePole {
    float z = 0.f;
    float a = 0.f;  // coeficiente: y += a * (x - y)
    void setCutoff(float hz, float fs) { a = 1.f - std::exp(-2.f * kPi * hz / fs); }
    float process(float x) { z += a * (x - z); return z; }
    void clear() { z = 0.f; }
};

/** Biquad (RBJ): passa-baixa e passa-alta de 2ª ordem. */
struct Biquad {
    float b0 = 1, b1 = 0, b2 = 0, a1 = 0, a2 = 0, z1 = 0, z2 = 0;
    void lowpass(float hz, float fs, float q = 0.7071f) { set(hz, fs, q, false); }
    void highpass(float hz, float fs, float q = 0.7071f) { set(hz, fs, q, true); }
    float process(float x) {
        float y = b0 * x + z1;
        z1 = b1 * x - a1 * y + z2;
        z2 = b2 * x - a2 * y;
        return y;
    }
    void clear() { z1 = z2 = 0.f; }

private:
    void set(float hz, float fs, float q, bool high) {
        hz = std::clamp(hz, 10.f, fs * 0.45f);
        const float w = 2.f * kPi * hz / fs, c = std::cos(w), s = std::sin(w), al = s / (2.f * q);
        const float a0 = 1.f + al;
        if (high) { b0 = (1.f + c) / 2.f; b1 = -(1.f + c); b2 = b0; }
        else { b0 = (1.f - c) / 2.f; b1 = 1.f - c; b2 = b0; }
        b0 /= a0; b1 /= a0; b2 /= a0;
        a1 = -2.f * c / a0;
        a2 = (1.f - al) / a0;
    }
};

/** Linha de atraso circular com leitura fracionária (interpolação linear). */
class DelayLine {
public:
    void init(int maxSamples) { buf_.assign(size_t(maxSamples) + 4, 0.f); w_ = 0; }
    void clear() { std::fill(buf_.begin(), buf_.end(), 0.f); }
    void write(float x) { buf_[size_t(w_)] = x; if (++w_ >= int(buf_.size())) w_ = 0; }
    /** Valor de `delay` amostras atrás (>= 1). */
    float read(float delay) const {
        // Índices em inteiros: em float, posições perto do fim do buffer arredondam para fora dele.
        const int n = int(buf_.size());
        const int d = int(delay);
        const float frac = delay - float(d);
        int a = w_ - d;      // `d` amostras atrás
        if (a < 0) a += n;
        int b = a - 1;       // uma amostra mais antiga
        if (b < 0) b += n;
        return buf_[size_t(a)] + frac * (buf_[size_t(b)] - buf_[size_t(a)]);
    }
    int capacity() const { return int(buf_.size()) - 4; }
private:
    std::vector<float> buf_;
    int w_ = 0;
};

/** Passa-tudo de Schroeder (difusão). */
class Diffuser {
public:
    void init(int samples, float g) { line_.init(samples + 2); len_ = float(samples); g_ = g; }
    void setGain(float g) { g_ = g; }
    void clear() { line_.clear(); }
    float process(float x) {
        float d = line_.read(len_);
        float v = x + g_ * d;
        line_.write(v);
        return d - g_ * v;
    }
private:
    DelayLine line_;
    float len_ = 1.f;
    float g_ = 0.6f;
};

}  // namespace bojo
