#pragma once
// Plate, Room, Cloud/Bloom, Shimmer e Swell: a mesma rede FDN com configurações próprias.
// As chaves e faixas de cada knob têm de ser iguais às do PedalCatalog (Kotlin); um teste confere.
#include <cmath>
#include <iterator>

#include "dsp/PitchShifter.h"
#include "pedals/FdnPedal.h"

namespace bojo {

// ---------------------------------------------------------------- Plate
// Denso e brilhante, bom para dedilhado: linhas curtas, muita difusão, agudos que duram mais.
class PlatePedal : public FdnPedal {
public:
    static constexpr ParamInfo kParams[] = {
        {"decay", 0.5f, 10.f, 2.5f},
        {"predelay", 50.f, 500.f, 50.f},
        {"mix", 0.f, 1.f, 0.5f},
        {"tone", 0.f, 1.f, 0.65f},
        {"mod", 0.f, 1.f, 0.2f},
        {"size", 0.f, 1.f, 0.5f},
        {"lowend", 0.f, 1.f, 0.4f},
        {"diffusion", 0.f, 1.f, 0.7f},
    };
    static FdnConfig config() {
        FdnConfig c;
        c.lenMs = {17.3f, 21.1f, 25.7f, 29.3f, 33.9f, 37.1f, 41.9f, 46.3f};
        c.diffMs = {1.9f, 2.9f, 4.3f, 6.1f, 8.9f, 11.3f};
        c.diffGainMin = 0.5f;
        c.diffGainMax = 0.8f;
        c.sizeMin = 0.6f;
        c.sizeRange = 0.8f;
        c.highMultBase = 0.5f;
        c.highMultRange = 0.5f;
        c.highHzBase = 4000.f;
        c.highHzRange = 10000.f;
        c.modMax = 8;
        return c;
    }
    PlatePedal() : FdnPedal("plate", kParams, int(std::size(kParams)), config()) {}
};

// ---------------------------------------------------------------- Room
// Ambiência curta que dá corpo sem embolar: linhas curtas e reflexões iniciais nas paredes.
class RoomPedal : public FdnPedal {
public:
    static constexpr ParamInfo kParams[] = {
        {"decay", 0.2f, 4.f, 0.9f},
        {"predelay", 50.f, 300.f, 50.f},
        {"mix", 0.f, 1.f, 0.45f},
        {"tone", 0.f, 1.f, 0.5f},
        {"mod", 0.f, 1.f, 0.15f},
        {"size", 0.f, 1.f, 0.5f},
        {"diffusion", 0.f, 1.f, 0.5f},
        {"lowend", 0.f, 1.f, 0.5f},
    };
    static FdnConfig config() {
        FdnConfig c;
        c.lenMs = {7.1f, 8.9f, 10.7f, 12.3f, 14.1f, 15.7f, 17.9f, 19.7f};
        c.diffMs = {1.3f, 2.3f, 3.7f, 5.3f};
        c.diffGainMin = 0.4f;
        c.diffGainMax = 0.75f;
        c.sizeMin = 0.6f;
        c.sizeRange = 1.0f;
        c.highHzBase = 2000.f;
        c.highHzRange = 8000.f;
        c.modMax = 6;
        c.outGain = 0.9f;
        c.early = {{5.3f, 0.55f}, {7.9f, 0.5f}, {11.2f, 0.45f}, {14.6f, 0.4f},
                   {19.1f, 0.33f}, {23.7f, 0.28f}, {29.3f, 0.22f}, {34.9f, 0.18f}};
        return c;
    }
    RoomPedal() : FdnPedal("room", kParams, int(std::size(kParams)), config()) {}
};

// ---------------------------------------------------------------- Cloud/Bloom
// Reverb gigante que vira um tapete: linhas longas, difusão pesada e o Bloom fazendo a cauda crescer.
class CloudPedal : public FdnPedal {
public:
    static constexpr ParamInfo kParams[] = {
        {"decay", 1.f, 40.f, 12.f},
        {"predelay", 50.f, 500.f, 50.f},
        {"mix", 0.f, 1.f, 0.5f},
        {"tone", 0.f, 1.f, 0.4f},
        {"mod", 0.f, 1.f, 0.5f},
        {"diffusion", 0.f, 1.f, 0.7f},
        {"bloom", 0.f, 1.f, 0.6f},
        {"lowend", 0.f, 1.f, 0.5f},
    };
    static FdnConfig config() {
        FdnConfig c;
        c.lenMs = {89.3f, 103.9f, 117.1f, 131.7f, 149.3f, 163.1f, 181.9f, 199.7f};
        c.diffMs = {5.1f, 7.3f, 11.9f, 17.3f, 23.1f, 31.7f};
        c.diffGainMin = 0.5f;
        c.diffGainMax = 0.8f;
        c.bloomMs = {61.3f, 89.7f, 127.1f, 173.9f};
        c.sizeMin = 1.f;
        c.sizeRange = 0.f;
        c.highHzBase = 2000.f;
        c.highHzRange = 7000.f;
        c.modMax = 24;
        c.outGain = 0.85f;
        return c;
    }
    CloudPedal() : FdnPedal("cloud", kParams, int(std::size(kParams)), config()) {}
};

// ---------------------------------------------------------------- Shimmer
// Cauda com oitavas acima. Simples: só a entrada é afinada, uma vez, e entra no reverb.
// Cascata: além disso, a afinação muda dentro da realimentação, então a cauda sobe (+12, +24...).
// A realimentação é leve de propósito: a energia afinada sobe até sumir nos agudos, e mais
// realimentação só encurtaria a cauda.
class ShimmerPedal : public FdnPedal {
public:
    static constexpr ParamInfo kParams[] = {
        {"decay", 1.f, 30.f, 8.f},
        {"predelay", 50.f, 500.f, 60.f},
        {"mix", 0.f, 1.f, 0.5f},
        {"tone", 0.f, 1.f, 0.5f},
        {"mod", 0.f, 1.f, 0.4f},
        {"amount", 0.f, 1.f, 0.5f},
        {"shift1", 0.f, 2.f, 0.f},  // 0: +12, 1: +7, 2: -12
        {"shift2", 0.f, 5.f, 0.f},  // 0: desligado, 1: +12, 2: +7, 3: +5, 4: -12, 5: +24
        {"mode", 0.f, 1.f, 0.f},    // 0: Cascata, 1: Simples
        {"lowend", 0.f, 1.f, 0.5f},
    };
    static FdnConfig config() {
        FdnConfig c;
        c.sizeMin = 1.f;
        c.sizeRange = 0.f;
        c.modMax = 20;
        return c;
    }
    ShimmerPedal() : FdnPedal("shimmer", kParams, int(std::size(kParams)), config()) { onParams(); }

protected:
    void onInit(float fs) override { shift_.init(fs); }
    void onClear() override { shift_.clear(); }
    void onParams() override {
        static const float k1[] = {12.f, 7.f, -12.f};
        static const float k2[] = {0.f, 12.f, 7.f, 5.f, -12.f, 24.f};
        const int s2 = int(std::lround(value("shift2")));
        shift_.set(k1[int(std::lround(value("shift1")))], s2 > 0 ? k2[s2] : 0.f, s2 > 0);
        amount_ = value("amount");
        cascade_ = std::lround(value("mode")) == 0;
        fdn_.setFeedbackTap(cascade_ ? &shift_ : nullptr, 0.15f * amount_);
    }

public:
    void process(const float *inL, const float *inR, float *wetL, float *wetR, int n) override {
        for (int i = 0; i < n; ++i) {
            const float x = 0.5f * (inL[i] + inR[i]);
            // A entrada afinada soma à original (sem laço: sempre estável). Na Cascata, a
            // realimentação afinada (setFeedbackTap) ainda faz a cauda subir de oitava em oitava.
            fdn_.process(x, 1.f, wetL[i], wetR[i], shift_.processMono(x) * amount_ * (cascade_ ? 1.f : 1.5f));
        }
    }

private:
    /** Um ou dois afinadores, com o grave e o agudo extremos cortados (evita embolar e chiar). */
    struct Shift : FeedbackTap {
        static constexpr int N = FdnReverb::N;
        void init(float fs) {
            a.init(fs);
            b.init(fs);
            mono.init(fs);
            monoB.init(fs);
            for (int i = 0; i < N; ++i) { hp[i].setCutoff(180.f, fs); lp[i].setCutoff(7000.f, fs); }
            monoHp.setCutoff(180.f, fs);
            monoLp.setCutoff(7000.f, fs);
        }
        void clear() {
            a.clear(); b.clear(); mono.clear(); monoB.clear(); monoHp.clear(); monoLp.clear();
            for (int i = 0; i < N; ++i) { hp[i].clear(); lp[i].clear(); }
        }
        void set(float st1, float st2, bool two) {
            a.setSemitones(st1);
            b.setSemitones(st2);
            mono.setSemitones(st1);
            monoB.setSemitones(st2);
            useB = two;
        }
        void process(float *x) override {
            float y[N];
            for (int i = 0; i < N; ++i) y[i] = x[i];
            a.process(x);
            if (useB) {
                b.process(y);
                for (int i = 0; i < N; ++i) x[i] = 0.5f * (x[i] + y[i]);
            }
            for (int i = 0; i < N; ++i) {
                // A janela cruzada perde ~1,2 dB em sinal sem correlação: 1,15 devolve o volume.
                const float v = lp[i].process(x[i] * 1.15f);
                const float y = v - hp[i].process(v);  // passa-alta = sinal menos o grave
                x[i] = y / (1.f + 0.25f * std::fabs(y));  // limite suave, só por segurança
            }
        }
        /** A entrada afinada (um canal). */
        float processMono(float x) {
            float v = mono.process(x);
            if (useB) v = 0.5f * (v + monoB.process(x));
            v = monoLp.process(v);
            return v - monoHp.process(v);
        }
        MultiPitchShifter<N> a, b;
        PitchShifter mono, monoB;
        OnePole hp[N], lp[N], monoHp, monoLp;
        bool useB = false;
    };

    Shift shift_;
    float amount_ = 0.5f;
    bool cascade_ = true;
};

// ---------------------------------------------------------------- Swell
// Pad que cresce atrás do violão: a cada nota nova, a entrada do reverb volta a zero e sobe
// devagar (Rise). O ataque continua no som seco da GP-180.
class SwellPedal : public FdnPedal {
public:
    static constexpr ParamInfo kParams[] = {
        {"decay", 0.5f, 20.f, 4.f},
        {"predelay", 50.f, 500.f, 50.f},
        {"mix", 0.f, 1.f, 0.55f},
        {"tone", 0.f, 1.f, 0.5f},
        {"mod", 0.f, 1.f, 0.3f},
        {"rise", 0.1f, 4.f, 1.f},  // s até chegar perto do volume cheio
        {"sensitivity", 0.f, 1.f, 0.5f},
        {"lowend", 0.f, 1.f, 0.5f},
    };
    static FdnConfig config() {
        FdnConfig c;
        c.sizeMin = 0.9f;
        c.sizeRange = 0.f;
        return c;
    }
    SwellPedal() : FdnPedal("swell", kParams, int(std::size(kParams)), config()) { onParams(); }

protected:
    void onInit(float fs) override {
        fastA_ = 1.f - std::exp(-1.f / (0.0005f * fs));
        fastR_ = 1.f - std::exp(-1.f / (0.03f * fs));
        slowA_ = 1.f - std::exp(-1.f / (0.03f * fs));
        slowR_ = 1.f - std::exp(-1.f / (0.3f * fs));
        hold_ = int(0.08f * fs);
        duckK_ = std::exp(std::log(0.01f) / (0.01f * fs));
        onParams();
    }
    void onClear() override { fast_ = slow_ = 0.f; gain_ = 1.f; wait_ = 0; ducking_ = false; }
    void onParams() override {
        // Rise = tempo até ~95% (3 constantes de tempo).
        riseK_ = 1.f - std::exp(-3.f / (value("rise", 1.f) * fs_));
        // Sensibilidade 1 = pega notas fracas (-60 dB); 0 = só notas fortes (-20 dB).
        threshold_ = std::pow(10.f, (-60.f + 40.f * (1.f - value("sensitivity", 0.5f))) / 20.f);
    }

public:
    void process(const float *inL, const float *inR, float *wetL, float *wetR, int n) override {
        for (int i = 0; i < n; ++i) {
            const float x = 0.5f * (inL[i] + inR[i]);
            const float a = std::fabs(x);
            fast_ += (a > fast_ ? fastA_ : fastR_) * (a - fast_);
            slow_ += (a > slow_ ? slowA_ : slowR_) * (a - slow_);
            if (wait_ > 0) --wait_;
            // Nota nova: o envelope rápido salta bem acima do lento.
            if (wait_ == 0 && fast_ > threshold_ && fast_ > 2.f * slow_ + 1e-6f) {
                ducking_ = true;
                wait_ = hold_;
            }
            if (ducking_) {  // desce em ~10 ms (zerar de uma vez estalaria) e depois sobe no Rise
                gain_ *= duckK_;
                if (gain_ < 0.01f) ducking_ = false;
            } else {
                gain_ += riseK_ * (1.f - gain_);
            }
            fdn_.process(x * gain_, 1.f, wetL[i], wetR[i]);
        }
    }

    float swellGain() const { return gain_; }

private:
    float fast_ = 0.f, slow_ = 0.f, gain_ = 1.f;
    float fastA_ = 0.f, fastR_ = 0.f, slowA_ = 0.f, slowR_ = 0.f;
    float riseK_ = 0.f, threshold_ = 0.001f;
    float duckK_ = 0.99f;
    int hold_ = 3840, wait_ = 0;
    bool ducking_ = false;
};

}  // namespace bojo
