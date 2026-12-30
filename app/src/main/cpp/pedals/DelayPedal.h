#pragma once
// Delay digital: repetições limpas no tempo da música. Os 7 controles na face (Time, Repeats,
// Mix, Filter, Grit, Mod Speed, Mod Depth), Subdivisão e Modo (simples, duplo, ping-pong).
//
// Time é a semínima (o tap da GP-180 ou o knob); a repetição sai em Time × Subdivisão.
// Compensação de latência: a 1ª repetição sai (tempo − 50 ms) depois da entrada, porque o
// violão chega ao app ~50 ms atrasado; somado ao caminho, ela cai na mesa no tempo certo.
// As seguintes vêm a cada tempo inteiro.
#include <algorithm>
#include <cmath>
#include <iterator>

#include "core/Pedal.h"
#include "dsp/Blocks.h"

namespace bojo {

class DelayPedal : public Pedal {
public:
    enum { Time, Repeats, Mix, Filter, Grit, ModSpeed, ModDepth, Subdiv, Mode, Sync, Count };
    static constexpr ParamInfo kParams[Count] = {
        {"time", 60.f, 2000.f, 500.f},  // ms da semínima (500 ms = 120 bpm)
        {"repeats", 0.f, 1.f, 0.35f},
        {"mix", 0.f, 1.f, 0.4f},
        {"filter", 0.f, 1.f, 0.5f},     // 0 escuro, 0,5 neutro, 1 fino (corta graves)
        {"grit", 0.f, 1.f, 0.f},        // saturação nas repetições
        {"modspeed", 0.1f, 8.f, 0.8f},  // Hz
        {"moddepth", 0.f, 1.f, 0.1f},
        {"subdiv", 0.f, 6.f, 0.f},      // 1/4, 1/8 pontuada, 1/8, 1/4 tercina, 1/8 tercina, 1/16, 1/2
        {"mode", 0.f, 2.f, 0.f},        // simples, duplo, ping-pong
        {"sync", 0.f, 1.f, 1.f},        // 0 = knob, 1 = segue o clock da GP-180 (quem aplica é a tela)
    };
    static constexpr float kSubdiv[] = {1.f, 0.75f, 0.5f, 2.f / 3.f, 1.f / 3.f, 0.25f, 2.f};
    static constexpr float kMaxDelaySec = 4.2f;  // 2000 ms × 1/2 (duas semínimas), com folga
    static constexpr float kDualRatio = 0.75f;   // modo duplo: 2ª cabeça em 3/4 do tempo
    static constexpr float kModMs = 4.f;         // Mod Depth máximo, em ms

    DelayPedal() {
        for (int i = 0; i < Count; ++i) values_[i] = kParams[i].def;
    }

    const char *type() const override { return "delay"; }
    int paramCount() const override { return Count; }
    const ParamInfo &param(int i) const override { return kParams[i]; }

    void init(float fs, float latencyMs) override {
        fs_ = fs;
        latency_ = latencyMs * 0.001f * fs;
        const int cap = int(kMaxDelaySec * fs) + 16;
        in_.init(cap);
        a_.init(cap);
        b_.init(cap);
        for (int i = 0; i < Count; ++i) apply(i);
        delay_ = target_;
        mixSmooth_ = mix_;
        clear();
    }

    void clear() override {
        in_.clear();
        a_.clear();
        b_.clear();
        for (auto &f : lp_) f.clear();
        for (auto &f : hp_) f.clear();
        for (auto &f : gritLp_) f.clear();
        delay_ = target_;
        phase_ = 0.f;
    }

    void setParam(int i, float v) override {
        if (i < 0 || i >= Count) return;
        values_[i] = clampParam(kParams[i], v);
        apply(i);
    }
    float getParam(int i) const override { return (i >= 0 && i < Count) ? values_[i] : 0.f; }

    /** Freeze: as repetições que estão soando giram para sempre, sem perder volume; som novo não entra. */
    bool hasFreeze() const override { return true; }
    void setFreeze(bool on) override { freeze_ = on; }

    /** Tempo da repetição em amostras (o alvo; o atual desliza até ele). */
    float delaySamples() const { return target_; }

    void process(const float *inL, const float *inR, float *wetL, float *wetR, int n) override {
        const float twoPi = 2.f * kPi;
        for (int i = 0; i < n; ++i) {
            // Mudança de tempo desliza (~80 ms): sem estalo, com um leve "puxão" de afinação, como numa fita.
            delay_ += (target_ - delay_) * glide_;
            phase_ += (freeze_ ? 0.f : modHz_) / fs_;  // congelado: sem modulação (ela desgastaria o som)
            if (phase_ >= 1.f) phase_ -= 1.f;
            const float m1 = modAmp_ * std::sin(twoPi * phase_);
            const float m2 = modAmp_ * std::sin(twoPi * phase_ + 1.7f);

            const float x = 0.5f * (inL[i] + inR[i]);
            const float d = delay_;
            const float pre = std::max(1.f, d - latency_);  // 1ª repetição já descontando a latência
            const float xin = freeze_ ? 0.f : in_.read(pre);
            const float xin2 = freeze_ ? 0.f : in_.read(std::max(1.f, d * kDualRatio - latency_));
            const float g = freeze_ ? 1.f : g_;
            in_.write(x);

            float l, r;
            if (mode_ == 2) {  // ping-pong: esquerda, direita, esquerda...
                const float fa = loop(0, a_.read(std::max(2.f, d + m1)));  // volta da esquerda
                const float fb = loop(1, b_.read(std::max(2.f, d + m2)));  // volta da direita
                const float wa = xin + g * fb;
                const float wb = g * fa;
                a_.write(wa);
                b_.write(wb);
                l = wa;
                r = wb;
            } else if (mode_ == 1) {  // duplo: duas cabeças (tempo e 3/4 do tempo), uma de cada lado
                const float d2 = d * kDualRatio;
                const float wa = xin + g * loop(0, a_.read(std::max(2.f, d + m1)));
                const float wb = xin2 + g * loop(1, b_.read(std::max(2.f, d2 + m2)));
                a_.write(wa);
                b_.write(wb);
                l = 0.75f * wa + 0.3f * wb;
                r = 0.3f * wa + 0.75f * wb;
            } else {  // simples: as repetições no centro
                const float wa = xin + g * loop(0, a_.read(std::max(2.f, d + m1)));
                a_.write(wa);
                b_.write(0.f);
                l = r = wa;
            }
            mixSmooth_ += (mix_ - mixSmooth_) * 0.002f;
            wetL[i] = l * mixSmooth_;
            wetR[i] = r * mixSmooth_;
        }
    }

private:
    /** O que a repetição sofre a cada volta: filtro, grit e um limite suave (nunca dispara). */
    float loop(int c, float v) {
        if (freeze_) return v;  // congelado: a volta não muda nada
        v = hp_[c].process(lp_[c].process(v));
        if (grit_ > 0.f) {
            const float k = 1.f + 6.f * grit_;
            v = gritLp_[c].process(std::tanh(k * v) / std::sqrt(k));
        }
        return std::tanh(v);
    }

    void apply(int i) {
        switch (i) {
            case Time:
            case Subdiv: {
                const int s = std::clamp(int(std::lround(values_[Subdiv])), 0, 6);
                const float ms = values_[Time] * kSubdiv[s];
                // Nunca antes da latência (não dá para a repetição chegar antes do próprio som).
                target_ = std::clamp(ms * 0.001f * fs_, latency_ + 0.001f * fs_, kMaxDelaySec * fs_);
                break;
            }
            case Repeats: g_ = 0.98f * values_[Repeats]; break;
            case Mix: mix_ = values_[Mix]; break;
            case Filter: {
                const float f = values_[Filter];
                // Abaixo do meio escurece (passa-baixa de 20 kHz até 800 Hz); acima, afina (passa-alta até 1,2 kHz).
                const float lpHz = f < 0.5f ? 800.f * std::pow(25.f, f / 0.5f) : 20000.f;
                const float hpHz = f > 0.5f ? 20.f * std::pow(60.f, (f - 0.5f) / 0.5f) : 20.f;
                for (auto &b : lp_) b.lowpass(lpHz, fs_);
                for (auto &b : hp_) b.highpass(hpHz, fs_);
                break;
            }
            case Grit:
                grit_ = values_[Grit];
                for (auto &b : gritLp_) b.lowpass(9000.f - 5000.f * grit_, fs_);
                break;
            case ModSpeed: modHz_ = values_[ModSpeed]; break;
            case ModDepth: modAmp_ = values_[ModDepth] * kModMs * 0.001f * fs_; break;
            case Mode: mode_ = std::clamp(int(std::lround(values_[Mode])), 0, 2); break;
            default: break;
        }
        glide_ = 1.f - std::exp(-1.f / (0.08f * fs_));
    }

    float values_[Count]{};
    float fs_ = 48000.f, latency_ = 2400.f;
    float target_ = 24000.f, delay_ = 24000.f, glide_ = 0.0003f;
    float g_ = 0.35f, mix_ = 0.4f, mixSmooth_ = 0.4f, grit_ = 0.f;
    float modHz_ = 0.8f, modAmp_ = 0.f, phase_ = 0.f;
    int mode_ = 0;
    bool freeze_ = false;
    DelayLine in_, a_, b_;
    Biquad lp_[2], hp_[2], gritLp_[2];
};

}  // namespace bojo
