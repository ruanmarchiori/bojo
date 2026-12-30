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
#include <memory>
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

/** Uma cadeia montada: pedais na ordem do preset. */
class Chain {
public:
    /** Devolve o índice do pedal na cadeia. */
    int add(std::unique_ptr<Pedal> p) {
        slots_.push_back(std::make_unique<PedalSlot>(std::move(p)));
        return int(slots_.size()) - 1;
    }
    int size() const { return int(slots_.size()); }
    PedalSlot *slot(int i) { return (i >= 0 && i < size()) ? slots_[size_t(i)].get() : nullptr; }

    void init(float fs, float latencyMs) {
        for (auto &s : slots_) s->init(fs, latencyMs);
    }

    /** Entrada mono (o violão) → saída estéreo só com os efeitos. n <= kMaxBlock. */
    void process(const float *in, float *outL, float *outR, int n) {
        std::fill(outL, outL + n, 0.f);
        std::fill(outR, outR + n, 0.f);
        for (auto &s : slots_) {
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
    std::vector<std::unique_ptr<PedalSlot>> slots_;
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
        head_.store(tail_.load());
        fs_.store(fs);
    }

    // ---- thread da tela ----

    /** Prepara e publica uma cadeia; a troca acontece no próximo bloco de áudio. */
    bool commit(std::unique_ptr<Chain> chain) {
        const float fs = fs_.load();
        if (fs <= 0.f || !chain) return false;
        collect();
        chain->generation = ++generation_;
        chain->init(fs, kLatencyMs);
        delete pending_.exchange(chain.release());  // a anterior nunca chegou ao áudio
        return true;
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
        if (!retired_.load(std::memory_order_acquire)) {
            if (Chain *p = pending_.exchange(nullptr)) {
                retired_.store(current_.release(), std::memory_order_release);
                current_.reset(p);
            }
        }
        drain();
        if (!current_) {
            std::fill(outL, outL + n, 0.f);
            std::fill(outR, outR + n, 0.f);
            return;
        }
        for (int off = 0; off < n; off += kMaxBlock) {
            const int m = std::min(kMaxBlock, n - off);
            current_->process(in + off, outL + off, outR + off, m);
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
    std::atomic<Chain *> pending_{nullptr};
    std::atomic<Chain *> retired_{nullptr};
    std::atomic<float> fs_{0.f};
    uint32_t generation_ = 0;
};

}  // namespace bojo
