#pragma once
// IR Reverb: o som de um espaço real gravado (resposta ao impulso, arquivo WAV), por convolução.
// Sem arquivo, usa um IR embutido gerado aqui (uma sala média, escurecendo no fim).
// Sem Freeze: congelar uma convolução não tem sentido (ela não tem realimentação).
#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <iterator>
#include <cstring>
#include <string>

#include "core/Pedal.h"
#include "dsp/Blocks.h"
#include "dsp/Convolver.h"
#include "dsp/Wav.h"

namespace bojo {

class IrPedal : public Pedal {
public:
    enum { Length, PreDelay, Mix, HighCut, LowCut, Width, Count };
    static constexpr ParamInfo kParams[] = {
        {"length", 0.2f, 6.f, 6.f},      // s do IR usados (corta o fim, com o final suavizado)
        {"predelay", 50.f, 500.f, 50.f}, // ms, já descontada a latência
        {"mix", 0.f, 1.f, 0.5f},
        {"highcut", 1000.f, 20000.f, 12000.f},  // Hz
        {"lowcut", 20.f, 1000.f, 100.f},        // Hz
        {"width", 0.f, 1.5f, 1.f},              // 0 = mono, 1 = como gravado, 1,5 = mais aberto
    };
    static constexpr float kMaxSeconds = 6.f;

    IrPedal() {
        for (int i = 0; i < Count; ++i) values_[i] = kParams[i].def;
    }

    const char *type() const override { return "ir"; }
    int paramCount() const override { return Count; }
    const ParamInfo &param(int i) const override { return kParams[i]; }

    bool setFile(const char *key, const char *path) override {
        if (std::strcmp(key, "ir") != 0) return false;
        file_ = AudioData{};
        if (!path || !*path) return true;  // o embutido
        std::string err;
        if (!loadWav(path, file_, err) || file_.left.empty()) {
            file_ = AudioData{};
            return false;
        }
        return true;
    }
    /** Verdadeiro se está usando um arquivo (falso = IR embutido). */
    bool usingFile() const { return !file_.left.empty(); }

    void init(float fs, float latencyMs) override {
        fs_ = fs;
        latencyMs_ = latencyMs;
        std::vector<float> l, r;
        if (usingFile()) {
            l = resample(file_.left, file_.sampleRate, fs);
            r = resample(file_.right, file_.sampleRate, fs);
        } else {
            builtIn(fs, l, r);
        }
        const size_t maxLen = size_t(kMaxSeconds * fs);
        if (l.size() > maxLen) l.resize(maxLen);
        if (r.size() > maxLen) r.resize(maxLen);
        normalize(l, r);
        conv_.setIr(l, r);
        pre_.init(int(0.5f * fs) + 8);
        mixSmooth_ = mixGain();
        for (int i = 0; i < Count; ++i) apply(i);
        clear();
    }

    void clear() override {
        conv_.clear();
        pre_.clear();
        for (auto &b : hp_) b.clear();
        for (auto &b : lp_) b.clear();
    }

    void setParam(int i, float v) override {
        if (i < 0 || i >= Count) return;
        values_[i] = clampParam(kParams[i], v);
        apply(i);
    }
    float getParam(int i) const override { return (i >= 0 && i < Count) ? values_[i] : 0.f; }

    void process(const float *inL, const float *inR, float *wetL, float *wetR, int n) override {
        for (int off = 0; off < n; off += int(mono_.size())) {
            const int m = std::min(int(mono_.size()), n - off);
            block(inL + off, inR + off, wetL + off, wetR + off, m);
        }
    }

private:
    void block(const float *inL, const float *inR, float *wetL, float *wetR, int n) {
        for (int i = 0; i < n; ++i) {
            const float x = 0.5f * (inL[i] + inR[i]);
            pre_.write(x);
            mono_[size_t(i)] = preSamples_ >= 1.f ? pre_.read(preSamples_) : x;
        }
        conv_.process(mono_.data(), wetL, wetR, n);
        const float w = values_[Width];
        const float target = mixGain();
        for (int i = 0; i < n; ++i) {
            const float m = 0.5f * (wetL[i] + wetR[i]), s = 0.5f * (wetL[i] - wetR[i]) * w;
            float l = lp_[0].process(hp_[0].process(m + s));
            float r = lp_[1].process(hp_[1].process(m - s));
            mixSmooth_ += (target - mixSmooth_) * 0.002f;
            wetL[i] = l * mixSmooth_;
            wetR[i] = r * mixSmooth_;
        }
    }

    float mixGain() const { return values_[Mix] * values_[Mix] * 0.9f; }

    void apply(int i) {
        switch (i) {
            case Length: conv_.setLength(int(values_[Length] * fs_)); break;
            case PreDelay: {
                // Desconta a latência do USB e a do próprio convolver (um pedaço de 512 amostras).
                const float ms = values_[PreDelay] - latencyMs_;
                preSamples_ = std::clamp(ms * 0.001f * fs_ - float(Convolver::P), 0.f, 0.5f * fs_);
                break;
            }
            case HighCut: for (auto &b : lp_) b.lowpass(values_[HighCut], fs_); break;
            case LowCut: for (auto &b : hp_) b.highpass(values_[LowCut], fs_); break;
            default: break;
        }
    }

    /** Volume igual entre IRs diferentes: energia total fixa. */
    static void normalize(std::vector<float> &l, std::vector<float> &r) {
        double e = 0;
        for (float v : l) e += double(v) * v;
        for (float v : r) e += double(v) * v;
        e /= r.empty() ? 1.0 : 2.0;
        if (e < 1e-12) return;
        const float g = float(std::sqrt(0.5 / e));
        for (float &v : l) v *= g;
        for (float &v : r) v *= g;
    }

    /** IR embutido: ruído estéreo com queda exponencial (2,4 s) que escurece com o tempo. */
    static void builtIn(float fs, std::vector<float> &l, std::vector<float> &r) {
        const size_t n = size_t(2.4f * fs);
        l.assign(n, 0.f);
        r.assign(n, 0.f);
        uint32_t seed = 0x1234567u;
        auto rnd = [&] { seed = seed * 1664525u + 1013904223u; return float(int32_t(seed)) / 2147483648.f; };
        float zl = 0.f, zr = 0.f;
        const float k = std::log(1000.f) / (2.4f * fs);  // -60 dB no fim
        for (size_t i = 0; i < n; ++i) {
            const float t = float(i) / fs;
            const float env = std::exp(-k * float(i)) * std::min(1.f, t / 0.004f);  // ataque de 4 ms
            const float hz = 9000.f * std::exp(-t * 1.2f) + 1200.f;
            const float a = 1.f - std::exp(-2.f * kPi * hz / fs);
            zl += a * (rnd() - zl);
            zr += a * (rnd() - zr);
            l[i] = zl * env;
            r[i] = zr * env;
        }
    }

    float values_[Count]{};
    float fs_ = 48000.f, latencyMs_ = 50.f, preSamples_ = 0.f, mixSmooth_ = 0.f;
    AudioData file_;
    Convolver conv_;
    DelayLine pre_;
    Biquad hp_[2], lp_[2];
    std::array<float, 4096> mono_{};
};

}  // namespace bojo
