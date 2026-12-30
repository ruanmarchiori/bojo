#pragma once
// Rede de atraso com realimentação (FDN) de 8 linhas, configurável: é o coração do Hall, Plate,
// Room, Cloud/Bloom, Shimmer e Swell. Matriz de Householder, difusão de entrada, modulação lenta,
// decaimento em 3 faixas, reflexões iniciais opcionais, estágio de "bloom" opcional e Freeze.
#include <algorithm>
#include <array>
#include <cmath>
#include <utility>
#include <vector>

#include "dsp/Blocks.h"

namespace bojo {

/** Valores dos knobs, nas unidades do usuário. Cada pedal usa os que tem. */
struct ReverbParams {
    float decaySec = 4.0f;     // tempo para a cauda cair 60 dB
    float preDelayMs = 60.0f;  // o que você ouve, já com a latência descontada
    float mix = 0.5f;          // volume do efeito (0 a 1)
    float tone = 0.5f;         // 0 escuro, 1 brilhante
    float mod = 0.3f;          // profundidade da modulação da cauda
    float size = 0.6f;         // tamanho do espaço
    float lowEnd = 0.5f;       // graves decaem mais rápido (0) ou mais devagar (1)
    float mid = 0.5f;          // médios decaem mais rápido (0) ou mais devagar (1)
    float diffusion = 0.5f;    // densidade: 0 ecos mais separados, 1 nuvem lisa
    float bloom = 0.f;         // crescimento da cauda (Cloud/Bloom)
    float latencyMs = 50.0f;   // atraso do caminho USB, descontado do pre-delay
};

/** O que muda de um reverb para outro. */
struct FdnConfig {
    std::array<float, 8> lenMs{43.1f, 52.7f, 61.3f, 69.9f, 77.3f, 83.9f, 91.7f, 101.3f};
    std::array<float, 8> modHz{0.11f, 0.17f, 0.23f, 0.29f, 0.37f, 0.43f, 0.53f, 0.61f};
    std::vector<float> diffMs{4.7f, 3.6f, 12.7f, 9.3f};
    float diffGainMin = 0.65f, diffGainMax = 0.65f;  // o knob Diffusion vai de um ao outro
    std::vector<float> bloomMs;                      // passa-tudos longos do Bloom (vazio = sem Bloom)
    float sizeMin = 0.5f, sizeRange = 0.75f;
    float lowMultBase = 0.5f, lowMultRange = 1.0f;   // decaimento dos graves, em vezes o Decay
    float midMultBase = 0.6f, midMultRange = 0.8f;
    float highMultBase = 0.25f, highMultRange = 0.6f;
    float highHzBase = 2500.f, highHzRange = 9500.f;  // corte dos agudos pelo Tone
    float lowCrossHz = 250.f;
    int modMax = 16;                                 // amostras de excursão no Mod máximo
    float outGain = 1.f;                             // nivela o volume entre os reverbs
    std::vector<std::pair<float, float>> early;      // reflexões iniciais: (ms, ganho), crescem com o Size
};

/** Processo dentro da realimentação (o Shimmer muda a afinação aqui). Ganho nunca acima de 1. */
struct FeedbackTap {
    virtual ~FeedbackTap() = default;
    /** Recebe as 8 linhas (já com o decaimento) e devolve a versão processada no lugar. */
    virtual void process(float *lines) = 0;
};

class FdnReverb {
public:
    /**
     * Liga um processo à realimentação: cada linha vira uma mistura da original com a versão
     * processada (`amount` 0 a 1). A mistura mantém a energia (cos/sen), com uma pequena perda
     * a cada volta como margem: a cauda nunca dispara.
     */
    void setFeedbackTap(FeedbackTap *tap, float amount) {
        tap_ = tap;
        tapAmount_ = std::clamp(amount, 0.f, 1.f);
        const float th = tapAmount_ * 0.5f * kPi;
        tapC_ = 0.995f * std::cos(th);
        tapS_ = 0.995f * std::sin(th);
    }

    static constexpr int N = 8;

    explicit FdnReverb(FdnConfig cfg = FdnConfig()) : cfg_(std::move(cfg)) {}

    void init(float sampleRate) {
        fs_ = sampleRate;
        const float maxScale = cfg_.sizeMin + cfg_.sizeRange;
        for (int i = 0; i < N; ++i) {
            lines_[i].init(int(cfg_.lenMs[i] * 0.001f * fs_ * maxScale) + cfg_.modMax + 8);
            phase_[i] = float(i) / float(N);
        }
        diff_.resize(cfg_.diffMs.size());
        for (size_t i = 0; i < diff_.size(); ++i) diff_[i].init(int(cfg_.diffMs[i] * 0.001f * fs_), diffGain());
        bloom_.resize(cfg_.bloomMs.size());
        for (size_t i = 0; i < bloom_.size(); ++i) bloom_[i].init(int(cfg_.bloomMs[i] * 0.001f * fs_), 0.7f);
        float earlyMax = 0.f;
        for (auto &e : cfg_.early) earlyMax = std::max(earlyMax, e.first);
        pre_.init(int((0.5f + earlyMax * 0.001f * maxScale) * fs_) + 8);
        scale_ = targetScale(params_.size);
        clear();
        updateCoefficients();
    }

    void clear() {
        for (auto &l : lines_) l.clear();
        for (auto &d : diff_) d.clear();
        for (auto &d : bloom_) d.clear();
        pre_.clear();
        for (auto &f : lowF_) f.clear();
        for (auto &f : highF_) f.clear();
        outL_.clear();
        outR_.clear();
        mixSmooth_ = mixGain_;
        lastWet_ = 0.f;
        fresh_ = true;
    }

    void setParams(const ReverbParams &p) {
        params_ = p;
        updateCoefficients();
        if (fresh_) { mixSmooth_ = mixGain_; scale_ = targetScale(p.size); }  // antes do 1º som: valores já no lugar
    }
    const ReverbParams &params() const { return params_; }

    /** Congela a cauda: nada entra, nada se perde. */
    void setFreeze(bool on) { freeze_ = on; }
    bool frozen() const { return freeze_; }

    /** Saída mono da última amostra, antes do Mix (o Shimmer realimenta daqui). */
    float lastWet() const { return lastWet_; }

    /**
     * Uma amostra mono de entrada (vezes `inGain`) → estéreo só com o efeito.
     * `inject` entra direto na rede, depois da difusão (realimentação do Shimmer).
     */
    void process(float in, float inGain, float &outL, float &outR, float inject = 0.f) {
        fresh_ = false;
        // Pre-delay com a latência do USB descontada.
        pre_.write(in);
        const float pd = preSamples_ >= 1.f ? pre_.read(preSamples_) : in;
        float x = pd;
        for (auto &d : diff_) x = d.process(x);
        if (!bloom_.empty()) {  // Bloom: passa-tudos longos espalham o ataque; a cauda cresce
            float b = x;
            for (auto &d : bloom_) b = d.process(b);
            x += bloomMix_ * (b - x);
        }
        x = freeze_ ? 0.f : (x + inject) * inGain;

        // Tamanho muda devagar (sem estalos ao girar o Size).
        scale_ += (targetScale(params_.size) - scale_) * 0.0002f;

        std::array<float, N> y{};
        for (int i = 0; i < N; ++i) {
            phase_[i] += cfg_.modHz[i] / fs_;
            if (phase_[i] >= 1.f) phase_[i] -= 1.f;
            float m = modDepth_ * std::sin(2.f * kPi * phase_[i]);
            float len = cfg_.lenMs[i] * 0.001f * fs_ * scale_ + m;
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
        if (tap_ && tapAmount_ > 0.f && !freeze_) {
            std::array<float, N> t = f;
            tap_->process(t.data());
            sum = 0.f;
            for (int i = 0; i < N; ++i) {
                f[i] = tapC_ * f[i] + tapS_ * t[i];
                sum += f[i];
            }
        }
        // Householder: espalha a energia entre as linhas sem perder nada.
        const float s = sum * (2.f / float(N));
        for (int i = 0; i < N; ++i) {
            float sign = (i & 1) ? -1.f : 1.f;
            lines_[i].write(f[i] - s + x * sign * 0.5f);
        }

        float l = (y[0] - y[2] + y[4] - y[6]) * 0.5f;
        float r = (y[1] - y[3] + y[5] - y[7]) * 0.5f;
        // Reflexões iniciais (Room): batidas curtas nas paredes, alternando os lados.
        if (!freeze_) {
            for (size_t k = 0; k < cfg_.early.size(); ++k) {
                const float d = preSamples_ + cfg_.early[k].first * 0.001f * fs_ * scale_;
                const float v = (d >= 1.f ? pre_.read(d) : pd) * cfg_.early[k].second * inGain;
                if (k & 1) r += v; else l += v;
            }
        }
        // Tone também na saída: mais escuro ou mais brilhante.
        l = outL_.process(l) * cfg_.outGain;
        r = outR_.process(r) * cfg_.outGain;
        lastWet_ = 0.5f * (l + r);
        mixSmooth_ += (mixGain_ - mixSmooth_) * 0.002f;  // Mix sem estalo ao girar
        outL = l * mixSmooth_;
        outR = r * mixSmooth_;
    }

private:
    float targetScale(float size) const { return cfg_.sizeMin + cfg_.sizeRange * std::clamp(size, 0.f, 1.f); }
    float diffGain() const {
        return cfg_.diffGainMin + (cfg_.diffGainMax - cfg_.diffGainMin) * std::clamp(params_.diffusion, 0.f, 1.f);
    }

    void updateCoefficients() {
        const ReverbParams &p = params_;
        const float decay = std::clamp(p.decaySec, 0.1f, 60.f);
        const float lowMult = cfg_.lowMultBase + cfg_.lowMultRange * std::clamp(p.lowEnd, 0.f, 1.f);
        const float midMult = cfg_.midMultBase + cfg_.midMultRange * std::clamp(p.mid, 0.f, 1.f);
        const float highMult = cfg_.highMultBase + cfg_.highMultRange * std::clamp(p.tone, 0.f, 1.f);
        const float highHz = cfg_.highHzBase + cfg_.highHzRange * std::clamp(p.tone, 0.f, 1.f);
        for (int i = 0; i < N; ++i) {
            const float lenSec = cfg_.lenMs[i] * 0.001f * targetScale(p.size);
            auto g = [&](float rt) { return std::pow(10.f, -3.f * lenSec / rt); };
            gLow_[i] = g(decay * lowMult);
            gMid_[i] = g(decay * midMult);
            gHigh_[i] = g(decay * highMult);
            lowF_[i].setCutoff(cfg_.lowCrossHz, fs_);
            highF_[i].setCutoff(highHz, fs_);
        }
        outL_.setCutoff(highHz * 1.3f, fs_);
        outR_.setCutoff(highHz * 1.3f, fs_);
        for (auto &d : diff_) d.setGain(diffGain());
        bloomMix_ = std::clamp(p.bloom, 0.f, 1.f);
        modDepth_ = float(cfg_.modMax) * std::clamp(p.mod, 0.f, 1.f);
        const float ms = std::clamp(p.preDelayMs - p.latencyMs, 0.f, 500.f);
        preSamples_ = ms * 0.001f * fs_;
        const float mix = std::clamp(p.mix, 0.f, 1.f);
        mixGain_ = mix * mix * 0.9f;  // curva quadrática: o knob soa linear ao ouvido
    }

    FdnConfig cfg_;
    float fs_ = 48000.f;
    ReverbParams params_;
    std::array<DelayLine, N> lines_;
    std::vector<Diffuser> diff_, bloom_;
    DelayLine pre_;
    std::array<OnePole, N> lowF_, highF_;
    OnePole outL_, outR_;
    std::array<float, N> gLow_{}, gMid_{}, gHigh_{}, phase_{};
    float scale_ = 1.f;
    float modDepth_ = 0.f;
    float preSamples_ = 0.f;
    float mixGain_ = 0.f;
    float mixSmooth_ = 0.f;
    float bloomMix_ = 0.f;
    float lastWet_ = 0.f;
    FeedbackTap *tap_ = nullptr;
    float tapAmount_ = 0.f, tapC_ = 1.f, tapS_ = 0.f;
    bool fresh_ = true;
    bool freeze_ = false;
};

}  // namespace bojo
