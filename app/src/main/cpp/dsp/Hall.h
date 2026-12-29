#pragma once
// Hall: reverb de salão grande e natural, por rede de atraso com realimentação (FDN 8 linhas,
// matriz de Householder), difusão de entrada, modulação lenta e decaimento em 3 faixas.
// C++ puro, sem Android: é testado no GitHub Actions antes de gerar o APK.
#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <vector>

namespace bojo {

constexpr float kPi = 3.14159265358979f;

/** Valores dos knobs, já nas unidades do usuário. */
struct HallParams {
    float decaySec = 4.0f;     // Decay: 0,5 a 20 s (tempo para a cauda cair 60 dB)
    float preDelayMs = 60.0f;  // Pre-delay: 0 a 500 ms (o que você ouve, já com a latência descontada)
    float mix = 0.5f;          // Mix: 0 a 1 (volume do efeito; o seco fica na GP-180)
    float tone = 0.5f;         // Tone: 0 (escuro) a 1 (brilhante)
    float mod = 0.3f;          // Mod: 0 a 1 (profundidade da modulação da cauda)
    float size = 0.6f;         // Size: 0 a 1 (tamanho do salão)
    float lowEnd = 0.5f;       // Low End: 0 a 1 (graves decaem mais rápido ou mais devagar)
    float mid = 0.5f;          // Mid (avançado): 0 a 1 (médios decaem mais rápido ou mais devagar)
    float latencyMs = 50.0f;   // Atraso do caminho USB, descontado do pre-delay
};

/** Filtro passa-baixa de 1 polo. */
struct OnePole {
    float z = 0.f;
    float a = 0.f;  // coeficiente: y += a * (x - y)
    void setCutoff(float hz, float fs) { a = 1.f - std::exp(-2.f * kPi * hz / fs); }
    float process(float x) { z += a * (x - z); return z; }
    void clear() { z = 0.f; }
};

/** Linha de atraso circular com leitura fracionária (interpolação linear). */
class DelayLine {
public:
    void init(int maxSamples) { buf_.assign(size_t(maxSamples) + 4, 0.f); w_ = 0; }
    void clear() { std::fill(buf_.begin(), buf_.end(), 0.f); }
    void write(float x) { buf_[w_] = x; if (++w_ >= int(buf_.size())) w_ = 0; }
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

class Hall {
public:
    static constexpr int N = 8;

    void init(float sampleRate) {
        fs_ = sampleRate;
        const float maxScale = 1.25f;
        for (int i = 0; i < N; ++i) {
            lines_[i].init(int(kLenMs[i] * 0.001f * fs_ * maxScale) + kModMax + 8);
            phase_[i] = float(i) / float(N);
        }
        for (int i = 0; i < 4; ++i) diff_[i].init(int(kDiffMs[i] * 0.001f * fs_), 0.65f);
        pre_.init(int(0.5f * fs_) + 8);
        scale_ = targetScale(params_.size);
        clear();
        updateCoefficients();
    }

    void clear() {
        for (auto &l : lines_) l.clear();
        for (auto &d : diff_) d.clear();
        pre_.clear();
        for (auto &f : lowF_) f.clear();
        for (auto &f : highF_) f.clear();
        outL_.clear();
        outR_.clear();
        mixSmooth_ = mixGain_;
        fresh_ = true;
    }

    void setParams(const HallParams &p) {
        params_ = p;
        updateCoefficients();
        if (fresh_) { mixSmooth_ = mixGain_; scale_ = targetScale(p.size); }  // antes do 1º som: valores já no lugar
    }

    /** Congela a cauda: nada entra, nada se perde. */
    void setFreeze(bool on) { freeze_ = on; }
    bool frozen() const { return freeze_; }

    /** Uma amostra mono de entrada (multiplicada por `inGain`) → estéreo só com o efeito. */
    void process(float in, float inGain, float &outL, float &outR) {
        fresh_ = false;
        // Pre-delay com a latência do USB descontada.
        pre_.write(in);
        float x = preSamples_ >= 1.f ? pre_.read(preSamples_) : in;
        for (auto &d : diff_) x = d.process(x);
        x *= freeze_ ? 0.f : inGain;

        // Tamanho muda devagar (sem estalos ao girar o Size).
        scale_ += (targetScale(params_.size) - scale_) * 0.0002f;

        std::array<float, N> y{};
        for (int i = 0; i < N; ++i) {
            phase_[i] += kModHz[i] / fs_;
            if (phase_[i] >= 1.f) phase_[i] -= 1.f;
            float m = modDepth_ * std::sin(2.f * kPi * phase_[i]);
            float len = kLenMs[i] * 0.001f * fs_ * scale_ + m;
            y[i] = lines_[i].read(std::max(2.f, len));
        }

        // Decaimento em 3 faixas: graves, médios e agudos perdem energia em ritmos diferentes.
        std::array<float, N> f{};
        float sum = 0.f;
        for (int i = 0; i < N; ++i) {
            float low = lowF_[i].process(y[i]);
            float belowHigh = highF_[i].process(y[i]);
            float high = y[i] - belowHigh;
            float mid = belowHigh - low;
            f[i] = freeze_ ? y[i] : gLow_[i] * low + gMid_[i] * mid + gHigh_[i] * high;
            sum += f[i];
        }
        // Householder: espalha a energia entre as linhas sem perder nada.
        const float s = sum * (2.f / float(N));
        for (int i = 0; i < N; ++i) {
            float sign = (i & 1) ? -1.f : 1.f;
            lines_[i].write(f[i] - s + x * sign * 0.5f);
        }

        float l = (y[0] - y[2] + y[4] - y[6]) * 0.5f;
        float r = (y[1] - y[3] + y[5] - y[7]) * 0.5f;
        // Tone também na saída: mais escuro ou mais brilhante.
        l = outL_.process(l);
        r = outR_.process(r);
        mixSmooth_ += (mixGain_ - mixSmooth_) * 0.002f;  // Mix sem estalo ao girar
        outL = l * mixSmooth_;
        outR = r * mixSmooth_;
    }

private:
    static float targetScale(float size) { return 0.5f + 0.75f * std::clamp(size, 0.f, 1.f); }

    void updateCoefficients() {
        const HallParams &p = params_;
        const float decay = std::clamp(p.decaySec, 0.3f, 30.f);
        const float lowMult = 0.5f + std::clamp(p.lowEnd, 0.f, 1.f);         // 0,5x a 1,5x
        const float midMult = 0.6f + 0.8f * std::clamp(p.mid, 0.f, 1.f);      // 0,6x a 1,4x
        const float highMult = 0.25f + 0.6f * std::clamp(p.tone, 0.f, 1.f);   // agudos sempre mais curtos
        const float highHz = 2500.f + 9500.f * std::clamp(p.tone, 0.f, 1.f);
        for (int i = 0; i < N; ++i) {
            const float lenSec = kLenMs[i] * 0.001f * targetScale(p.size);
            auto g = [&](float rt) { return std::pow(10.f, -3.f * lenSec / rt); };
            gLow_[i] = g(decay * lowMult);
            gMid_[i] = g(decay * midMult);
            gHigh_[i] = g(decay * highMult);
            lowF_[i].setCutoff(250.f, fs_);
            highF_[i].setCutoff(highHz, fs_);
        }
        outL_.setCutoff(highHz * 1.3f, fs_);
        outR_.setCutoff(highHz * 1.3f, fs_);
        modDepth_ = float(kModMax) * std::clamp(p.mod, 0.f, 1.f);
        const float ms = std::clamp(p.preDelayMs - p.latencyMs, 0.f, 500.f);
        preSamples_ = ms * 0.001f * fs_;
        const float mix = std::clamp(p.mix, 0.f, 1.f);
        mixGain_ = mix * mix * 0.9f;  // curva quadrática: o knob soa linear ao ouvido
    }

    static constexpr float kLenMs[N] = {43.1f, 52.7f, 61.3f, 69.9f, 77.3f, 83.9f, 91.7f, 101.3f};
    static constexpr float kModHz[N] = {0.11f, 0.17f, 0.23f, 0.29f, 0.37f, 0.43f, 0.53f, 0.61f};
    static constexpr float kDiffMs[4] = {4.7f, 3.6f, 12.7f, 9.3f};
    static constexpr int kModMax = 16;  // amostras de excursão no Mod máximo

    float fs_ = 48000.f;
    HallParams params_;
    std::array<DelayLine, N> lines_;
    std::array<Diffuser, 4> diff_;
    DelayLine pre_;
    std::array<OnePole, N> lowF_, highF_;
    OnePole outL_, outR_;
    std::array<float, N> gLow_{}, gMid_{}, gHigh_{}, phase_{};
    float scale_ = 1.f;
    float modDepth_ = 0.f;
    float preSamples_ = 0.f;
    float mixGain_ = 0.f;
    float mixSmooth_ = 0.f;
    bool fresh_ = true;
    bool freeze_ = false;
};

/**
 * O pedal Hall com liga/desliga, Persist e Freeze.
 * Persist ligado: ao desligar, a cauda termina sozinha. Desligado: a cauda some em ~30 ms.
 */
class HallPedal {
public:
    void init(float fs) { fs_ = fs; hall_.init(fs); }
    void setParams(const HallParams &p) { hall_.setParams(p); }
    void setOn(bool on) { on_ = on; }
    void setPersist(bool p) { persist_ = p; }
    void setFreeze(bool f) { hall_.setFreeze(f); }
    bool on() const { return on_; }

    void process(float in, float &outL, float &outR) {
        // Rampas curtas evitam estalos ao pisar.
        const float step = 1.f / (0.03f * fs_);
        const float inTarget = on_ ? 1.f : 0.f;
        const float outTarget = (on_ || persist_) ? 1.f : 0.f;
        inGain_ += std::clamp(inTarget - inGain_, -step, step);
        outGain_ += std::clamp(outTarget - outGain_, -step, step);
        if (outGain_ <= 0.f && !on_) {
            if (!cleared_) { hall_.clear(); cleared_ = true; }
            outL = outR = 0.f;
            return;
        }
        cleared_ = false;
        hall_.process(in, inGain_, outL, outR);
        outL *= outGain_;
        outR *= outGain_;
    }

private:
    Hall hall_;
    float fs_ = 48000.f;
    bool on_ = true;
    bool persist_ = true;
    bool cleared_ = false;
    float inGain_ = 1.f;
    float outGain_ = 1.f;
};

}  // namespace bojo
