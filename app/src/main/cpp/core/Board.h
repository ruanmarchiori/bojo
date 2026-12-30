#pragma once
// A cadeia de pedais. C++ puro, sem Android.
//
// Som: cada pedal recebe o seco mais os efeitos dos pedais anteriores (o reverb ouve as
// repetições do delay), e a saída é só a soma dos efeitos. O seco nunca sai daqui.
//
// Threads: a tela monta uma cadeia nova e publica (commit); a thread de áudio troca no
// começo de um bloco. Mudanças de knob vão por uma fila sem travas. A thread de áudio
// nunca aloca nem libera memória.
#include <algorithm>
#include <array>
#include <atomic>
#include <cstdint>
#include <cstring>
#include <memory>
#include <string>
#include <vector>

#include "core/Pedal.h"

namespace bojo {

constexpr int kMaxBlock = 256;
constexpr float kLatencyMs = 50.f;  // caminho tablet + GP-180, descontado do pre-delay e do tempo do delay

/** Um pedal na cadeia, com liga/desliga e Persist (iguais para todos os pedais). */
class PedalSlot {
public:
    explicit PedalSlot(std::unique_ptr<Pedal> p) : pedal_(std::move(p)) {}

    Pedal &pedal() { return *pedal_; }
    const Pedal &pedal() const { return *pedal_; }

    /** Fora da thread de áudio. As rampas começam já no estado de liga/desliga atual. */
    void init(float fs, float latencyMs) {
        fs_ = fs;
        pedal_->init(fs, latencyMs);
        inGain_ = on_ ? 1.f : 0.f;
        outGain_ = (on_ || persist_) ? 1.f : 0.f;
        if (!on_) { pedal_->clear(); cleared_ = true; }
    }

    void setOn(bool on) { on_ = on; }
    void setPersist(bool p) { persist_ = p; }
    void setFreeze(bool f) { freeze_ = f; pedal_->setFreeze(f); }
    bool on() const { return on_; }
    bool persist() const { return persist_; }
    bool freeze() const { return freeze_; }

    /**
     * Persist ligado: ao desligar, para de entrar som e a cauda termina sozinha.
     * Desligado: a cauda some em ~30 ms. Rampas curtas evitam estalos. n <= kMaxBlock.
     */
    void process(const float *inL, const float *inR, float *wetL, float *wetR, int n) {
        const float step = 1.f / (0.03f * fs_);
        const float inTarget = on_ ? 1.f : 0.f;
        const float outTarget = (on_ || persist_) ? 1.f : 0.f;
        if (!on_ && outGain_ <= 0.f) {
            if (!cleared_) { pedal_->clear(); cleared_ = true; }
            std::fill(wetL, wetL + n, 0.f);
            std::fill(wetR, wetR + n, 0.f);
            return;
        }
        cleared_ = false;
        for (int i = 0; i < n; ++i) {
            inGain_ += std::clamp(inTarget - inGain_, -step, step);
            outGain_ += std::clamp(outTarget - outGain_, -step, step);
            sL_[size_t(i)] = inL[i] * inGain_;
            sR_[size_t(i)] = inR[i] * inGain_;
            g_[size_t(i)] = outGain_;
        }
        pedal_->process(sL_.data(), sR_.data(), wetL, wetR, n);
        for (int i = 0; i < n; ++i) {
            wetL[i] *= g_[size_t(i)];
            wetR[i] *= g_[size_t(i)];
        }
    }

private:
    std::unique_ptr<Pedal> pedal_;
    std::array<float, kMaxBlock> sL_{}, sR_{}, g_{};
    float fs_ = 48000.f;
    bool on_ = true;
    bool persist_ = true;
    bool freeze_ = false;
    bool cleared_ = false;
    float inGain_ = 1.f;
    float outGain_ = 1.f;
};

/**
 * Uma cadeia montada: pedais na ordem do preset. Cada lugar é um pedal novo (add) ou o mesmo
 * pedal que já está tocando (keep): mudar a ordem, pôr ou tirar pedais não corta a cauda dos
 * que continuam.
 */
class Chain {
public:
    /** Pedal novo. Devolve o índice do pedal na cadeia. */
    int add(std::unique_ptr<Pedal> p) {
        slots_.push_back(std::make_unique<PedalSlot>(std::move(p)));
        take_.push_back(-1);
        type_.emplace_back();
        fresh_.push_back(true);
        return int(slots_.size()) - 1;
    }

    /**
     * O pedal que está no lugar `oldSlot` da última cadeia publicada, do jeito que está (cauda,
     * knobs, liga/desliga). Se lá não houver um pedal desse tipo, o lugar fica mudo.
     */
    int keep(int oldSlot, const char *type) {
        slots_.emplace_back();
        take_.push_back(oldSlot);
        type_.emplace_back(type ? type : "");
        fresh_.push_back(false);
        return int(slots_.size()) - 1;
    }

    int size() const { return int(slots_.size()); }
    /** null num lugar guardado (keep) que ainda não recebeu o pedal. */
    PedalSlot *slot(int i) { return (i >= 0 && i < size()) ? slots_[size_t(i)].get() : nullptr; }

    /** Só os pedais novos: os guardados já estão prontos e tocando. */
    void init(float fs, float latencyMs) {
        for (size_t i = 0; i < slots_.size(); ++i)
            if (slots_[i] && fresh_[i]) s_init(*slots_[i], fs, latencyMs);
    }

    /**
     * Thread de áudio, na troca: pega os pedais guardados da cadeia que estava tocando.
     * Só move ponteiros (nada de memória nova).
     */
    void adoptFrom(Chain &old) {
        for (size_t i = 0; i < slots_.size(); ++i) {
            const int k = take_[i];
            if (k < 0) continue;
            take_[i] = -1;
            if (k < old.size() && old.slots_[size_t(k)] &&
                std::strcmp(old.slots_[size_t(k)]->pedal().type(), type_[i].c_str()) == 0)
                slots_[i] = std::move(old.slots_[size_t(k)]);
        }
    }

    /**
     * Thread da tela: `pend` foi publicada mas nunca tocou. Os lugares guardados apontam para ela;
     * passam a apontar para a cadeia que está tocando (ou pegam o pedal novo que estava nela).
     */
    void resolveThrough(Chain &pend) {
        for (size_t i = 0; i < slots_.size(); ++i) {
            const int k = take_[i];
            if (k < 0) continue;
            if (k >= pend.size()) { take_[i] = -1; continue; }
            if (auto &s = pend.slots_[size_t(k)]) {
                take_[i] = -1;
                if (std::strcmp(s->pedal().type(), type_[i].c_str()) == 0) slots_[i] = std::move(s);
            } else {
                take_[i] = pend.take_[size_t(k)];
            }
        }
    }

    /** Entrada mono (o violão) → saída estéreo só com os efeitos. n <= kMaxBlock. */
    void process(const float *in, float *outL, float *outR, int n) {
        std::fill(outL, outL + n, 0.f);
        std::fill(outR, outR + n, 0.f);
        for (auto &s : slots_) {
            if (!s) continue;
            for (int i = 0; i < n; ++i) {  // seco + efeitos anteriores
                bufL_[size_t(i)] = in[i] + outL[i];
                bufR_[size_t(i)] = in[i] + outR[i];
            }
            s->process(bufL_.data(), bufR_.data(), wetL_.data(), wetR_.data(), n);
            for (int i = 0; i < n; ++i) {
                outL[i] += wetL_[size_t(i)];
                outR[i] += wetR_[size_t(i)];
            }
        }
    }

    uint32_t generation = 0;

private:
    static void s_init(PedalSlot &s, float fs, float latencyMs) { s.init(fs, latencyMs); }

    std::vector<std::unique_ptr<PedalSlot>> slots_;
    std::vector<int> take_;           // lugar na cadeia anterior (-1 = pedal novo ou já resolvido)
    std::vector<std::string> type_;   // tipo esperado no lugar guardado
    std::vector<bool> fresh_;         // pedal novo: precisa de init
    std::array<float, kMaxBlock> bufL_{}, bufR_{}, wetL_{}, wetR_{};
};

/** Comando da tela para a thread de áudio. */
struct Command {
    enum : int { On = -1, Persist = -2, Freeze = -3 };
    uint32_t generation;  // de qual cadeia é o comando
    int slot;
    int param;  // >= 0: knob; negativos: chaves acima
    float value;
};

class Board {
public:
    ~Board() { reset(0.f); }

    float sampleRate() const { return fs_.load(); }

    /**
     * Só com o áudio parado: descarta tudo e passa a usar `fs`. A tela manda a cadeia
     * de novo depois que o áudio abre.
     */
    void reset(float fs) {
        delete pending_.exchange(nullptr);
        delete retired_.exchange(nullptr);
        current_.reset();
        fading_.reset();
        gainsReady_ = false;
        head_.store(tail_.load());
        fs_.store(fs);
    }

    // ---- thread da tela ----

    /** Prepara e publica uma cadeia; a troca acontece no próximo bloco de áudio. */
    bool commit(std::unique_ptr<Chain> chain) {
        const float fs = fs_.load();
        if (fs <= 0.f || !chain) return false;
        collect();
        // A anterior nunca chegou ao áudio: os lugares guardados passam a apontar através dela.
        if (Chain *old = pending_.exchange(nullptr)) {
            chain->resolveThrough(*old);
            delete old;
        }
        chain->generation = ++generation_;
        chain->init(fs, kLatencyMs);
        pending_.store(chain.release());
        return true;
    }

    /** Ganho de entrada (o que os pedais ouvem) e de saída (o efeito). 1 = sem mudança. */
    void setGains(float in, float out) {
        inGainTarget_.store(std::max(0.f, in));
        outGainTarget_.store(std::max(0.f, out));
    }

    /** Copia as últimas `n` amostras da entrada (sem o ganho), para o afinador. n <= kRing/2. */
    void readInput(float *dst, int n) const {
        n = std::min(n, int(kRing / 2));
        const uint32_t end = ringPos_.load(std::memory_order_acquire);
        for (int i = 0; i < n; ++i) dst[i] = ring_[(end - uint32_t(n) + uint32_t(i)) % kRing];
    }

    /** Knob ou chave de um pedal da última cadeia publicada. */
    bool send(int slot, int param, float value) {
        collect();
        const uint32_t t = tail_.load(std::memory_order_relaxed);
        const uint32_t next = (t + 1) % kQueue;
        if (next == head_.load(std::memory_order_acquire)) return false;  // fila cheia
        queue_[t] = Command{generation_, slot, param, value};
        tail_.store(next, std::memory_order_release);
        return true;
    }

    /** Libera a cadeia antiga que a thread de áudio deixou para trás. */
    void collect() { delete retired_.exchange(nullptr); }

    uint32_t generation() const { return generation_; }

    // ---- thread de áudio ----

    void process(const float *in, float *outL, float *outR, int n) {
        // Troca só quando a anterior já saiu de cena (sem cadeia sumindo nem esperando ser liberada).
        if (!retired_.load(std::memory_order_acquire) && !fading_) {
            if (Chain *p = pending_.exchange(nullptr)) {
                if (current_) {
                    p->adoptFrom(*current_);
                    fading_ = std::move(current_);  // o que sobrou (pedais tirados) some em 100 ms
                    fadeGain_ = 1.f;
                }
                current_.reset(p);
            }
        }
        drain();
        const float fs = fs_.load(std::memory_order_relaxed);
        const float gStep = 1.f / (0.02f * std::max(fs, 1000.f));
        const float fadeStep = 1.f / (0.1f * std::max(fs, 1000.f));
        const float inT = inGainTarget_.load(std::memory_order_relaxed);
        const float outT = outGainTarget_.load(std::memory_order_relaxed);
        if (!gainsReady_) { inGain_ = inT; outGain_ = outT; gainsReady_ = true; }

        uint32_t pos = ringPos_.load(std::memory_order_relaxed);
        for (int i = 0; i < n; ++i) ring_[(pos + uint32_t(i)) % kRing] = in[i];
        ringPos_.store(pos + uint32_t(n), std::memory_order_release);

        for (int off = 0; off < n; off += kMaxBlock) {
            const int m = std::min(kMaxBlock, n - off);
            float *l = outL + off, *r = outR + off;
            float og[kMaxBlock];
            for (int i = 0; i < m; ++i) {
                inGain_ += std::clamp(inT - inGain_, -gStep, gStep);
                outGain_ += std::clamp(outT - outGain_, -gStep, gStep);
                gin_[size_t(i)] = in[off + i] * inGain_;
                og[i] = outGain_;
            }
            if (current_) current_->process(gin_.data(), l, r, m);
            else { std::fill(l, l + m, 0.f); std::fill(r, r + m, 0.f); }
            if (fading_) {
                fading_->process(gin_.data(), fadeL_.data(), fadeR_.data(), m);
                for (int i = 0; i < m; ++i) {
                    fadeGain_ = std::max(0.f, fadeGain_ - fadeStep);
                    l[i] += fadeL_[size_t(i)] * fadeGain_;
                    r[i] += fadeR_[size_t(i)] * fadeGain_;
                }
                if (fadeGain_ <= 0.f) retired_.store(fading_.release(), std::memory_order_release);
            }
            for (int i = 0; i < m; ++i) { l[i] *= og[i]; r[i] *= og[i]; }
        }
    }

private:
    void drain() {
        uint32_t h = head_.load(std::memory_order_relaxed);
        const uint32_t t = tail_.load(std::memory_order_acquire);
        while (h != t) {
            const Command &c = queue_[h];
            const uint32_t cur = current_ ? current_->generation : 0;
            if (c.generation > cur) break;  // é de uma cadeia que ainda vai entrar
            if (c.generation == cur) apply(c);
            h = (h + 1) % kQueue;
        }
        head_.store(h, std::memory_order_release);
    }

    void apply(const Command &c) {
        PedalSlot *s = current_->slot(c.slot);
        if (!s) return;
        switch (c.param) {
            case Command::On: s->setOn(c.value > 0.5f); break;
            case Command::Persist: s->setPersist(c.value > 0.5f); break;
            case Command::Freeze: s->setFreeze(c.value > 0.5f); break;
            default: s->pedal().setParam(c.param, c.value);
        }
    }

    static constexpr uint32_t kQueue = 1024;
    std::array<Command, kQueue> queue_{};
    std::atomic<uint32_t> head_{0}, tail_{0};
    std::unique_ptr<Chain> current_;
    std::unique_ptr<Chain> fading_;  // cadeia anterior sumindo (só a thread de áudio mexe)
    float fadeGain_ = 0.f;
    std::array<float, kMaxBlock> gin_{}, fadeL_{}, fadeR_{};
    std::atomic<float> inGainTarget_{1.f}, outGainTarget_{1.f};
    float inGain_ = 1.f, outGain_ = 1.f;
    bool gainsReady_ = false;
    static constexpr uint32_t kRing = 8192;  // potência de 2: o contador pode dar a volta
    std::array<float, kRing> ring_{};
    std::atomic<uint32_t> ringPos_{0};
    std::atomic<Chain *> pending_{nullptr};
    std::atomic<Chain *> retired_{nullptr};
    std::atomic<float> fs_{0.f};
    uint32_t generation_ = 0;
};

}  // namespace bojo
