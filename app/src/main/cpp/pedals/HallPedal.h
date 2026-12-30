#pragma once
// Pedal Hall: salão grande e natural. 5 knobs fixos + Size e Low End + Mid no avançado.
#include "core/Pedal.h"
#include "dsp/Hall.h"

namespace bojo {

class HallPedal : public Pedal {
public:
    enum { Decay, PreDelay, Mix, Tone, Mod, Size, LowEnd, Mid, Count };

    HallPedal() {
        for (int i = 0; i < Count; ++i) values_[i] = kParams[i].def;
        apply();
    }

    const char *type() const override { return "hall"; }
    int paramCount() const override { return Count; }
    const ParamInfo &param(int i) const override { return kParams[i]; }

    void init(float fs, float latencyMs) override {
        latencyMs_ = latencyMs;
        hall_.init(fs);
        apply();
    }
    void clear() override { hall_.clear(); }

    void setParam(int i, float v) override {
        if (i < 0 || i >= Count) return;
        values_[i] = clampParam(kParams[i], v);
        apply();
    }
    float getParam(int i) const override { return (i >= 0 && i < Count) ? values_[i] : 0.f; }

    bool hasFreeze() const override { return true; }
    void setFreeze(bool on) override { hall_.setFreeze(on); }

    void process(const float *inL, const float *inR, float *wetL, float *wetR, int n) override {
        for (int i = 0; i < n; ++i) hall_.process(0.5f * (inL[i] + inR[i]), 1.f, wetL[i], wetR[i]);
    }

    static constexpr ParamInfo kParams[Count] = {
        {"decay", 0.5f, 20.f, 4.f},       // s
        {"predelay", 50.f, 500.f, 60.f},  // ms, o que se ouve (os 50 ms do USB já contam)
        {"mix", 0.f, 1.f, 0.5f},
        {"tone", 0.f, 1.f, 0.5f},
        {"mod", 0.f, 1.f, 0.3f},
        {"size", 0.f, 1.f, 0.6f},
        {"lowend", 0.f, 1.f, 0.5f},
        {"mid", 0.f, 1.f, 0.5f},
    };

private:
    void apply() {
        HallParams p;
        p.decaySec = values_[Decay];
        p.preDelayMs = values_[PreDelay];
        p.mix = values_[Mix];
        p.tone = values_[Tone];
        p.mod = values_[Mod];
        p.size = values_[Size];
        p.lowEnd = values_[LowEnd];
        p.mid = values_[Mid];
        p.latencyMs = latencyMs_;
        hall_.setParams(p);
    }

    Hall hall_;
    float values_[Count];
    float latencyMs_ = 50.f;
};

}  // namespace bojo
