#pragma once
// Base dos reverbs feitos com a rede FDN: liga as chaves dos knobs aos campos do ReverbParams.
// Chaves conhecidas: decay, predelay, mix, tone, mod, size, lowend, mid, diffusion, bloom.
// Knobs próprios de um pedal (amount, rise...) ficam com a subclasse, em onParams().
#include <cstring>
#include <vector>

#include "core/Pedal.h"
#include "dsp/Fdn.h"

namespace bojo {

class FdnPedal : public Pedal {
public:
    FdnPedal(const char *type, const ParamInfo *params, int count, FdnConfig cfg, ReverbParams base = {})
        : fdn_(std::move(cfg)), type_(type), params_(params), count_(count), base_(base) {
        values_.resize(size_t(count));
        for (int i = 0; i < count; ++i) values_[size_t(i)] = params[i].def;
        apply();
    }

    const char *type() const override { return type_; }
    int paramCount() const override { return count_; }
    const ParamInfo &param(int i) const override { return params_[i]; }

    void init(float fs, float latencyMs) override {
        fs_ = fs;
        latencyMs_ = latencyMs;
        fdn_.init(fs);
        onInit(fs);
        apply();
    }
    void clear() override { fdn_.clear(); onClear(); }

    void setParam(int i, float v) override {
        if (i < 0 || i >= count_) return;
        values_[size_t(i)] = clampParam(params_[i], v);
        apply();
    }
    float getParam(int i) const override { return (i >= 0 && i < count_) ? values_[size_t(i)] : 0.f; }

    bool hasFreeze() const override { return true; }
    void setFreeze(bool on) override { fdn_.setFreeze(on); }

    void process(const float *inL, const float *inR, float *wetL, float *wetR, int n) override {
        for (int i = 0; i < n; ++i) fdn_.process(0.5f * (inL[i] + inR[i]), 1.f, wetL[i], wetR[i]);
    }

protected:
    /** Valor atual de um knob pela chave (o padrão se o pedal não tem esse knob). */
    float value(const char *key, float fallback = 0.f) const {
        for (int i = 0; i < count_; ++i)
            if (std::strcmp(params_[i].key, key) == 0) return values_[size_t(i)];
        return fallback;
    }

    virtual void onInit(float) {}
    virtual void onClear() {}
    virtual void onParams() {}

    float fs_ = 48000.f;
    float latencyMs_ = 50.f;
    FdnReverb fdn_;

private:
    void apply() {
        ReverbParams p = base_;
        p.decaySec = value("decay", p.decaySec);
        p.preDelayMs = value("predelay", p.preDelayMs);
        p.mix = value("mix", p.mix);
        p.tone = value("tone", p.tone);
        p.mod = value("mod", p.mod);
        p.size = value("size", p.size);
        p.lowEnd = value("lowend", p.lowEnd);
        p.mid = value("mid", p.mid);
        p.diffusion = value("diffusion", p.diffusion);
        p.bloom = value("bloom", p.bloom);
        p.latencyMs = latencyMs_;
        fdn_.setParams(p);
        onParams();
    }

    const char *type_;
    const ParamInfo *params_;
    int count_;
    ReverbParams base_;
    std::vector<float> values_;
};

}  // namespace bojo
