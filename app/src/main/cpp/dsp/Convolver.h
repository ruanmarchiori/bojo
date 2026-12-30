#pragma once
// Convolução particionada uniforme (overlap-save), para o IR Reverb.
//
// O IR é cortado em pedaços de P amostras. A cada P amostras de entrada, a saída é a soma de
// "entrada recente × pedaço 0" com "entradas antigas × pedaços 1, 2, ...". A parte das entradas
// antigas não depende da entrada nova, então é calculada aos poucos ao longo do bloco seguinte:
// cada chamada faz só a sua fração. Assim o processador trabalha por igual, sem picos que
// causariam estalos. Atraso próprio: P amostras (descontado do pre-delay pelo pedal).
#include <algorithm>
#include <cmath>
#include <vector>

#include "dsp/Fft.h"

namespace bojo {

class Convolver {
public:
    static constexpr int P = 512;      // tamanho do pedaço (10,7 ms a 48 kHz)
    static constexpr int N = 2 * P;    // tamanho da FFT
    static constexpr int B = P + 1;    // faixas úteis de uma FFT de sinal real

    /** Fora da thread de áudio. `right` vazio = IR mono. */
    void setIr(const std::vector<float> &left, const std::vector<float> &right) {
        fft_.init(N);
        stereo_ = !right.empty();
        const size_t len = std::max(left.size(), right.size());
        K_ = int((len + P - 1) / P);
        for (int c = 0; c < 2; ++c) {
            hRe_[c].assign(size_t(K_) * B, 0.f);
            hIm_[c].assign(size_t(K_) * B, 0.f);
            accRe_[c].assign(B, 0.f);
            accIm_[c].assign(B, 0.f);
            outBuf_[c].assign(P, 0.f);
        }
        re_.assign(N, 0.f);
        im_.assign(N, 0.f);
        for (int c = 0; c < (stereo_ ? 2 : 1); ++c) {
            const std::vector<float> &h = c == 0 ? left : right;
            for (int j = 0; j < K_; ++j) {
                std::fill(re_.begin(), re_.end(), 0.f);
                std::fill(im_.begin(), im_.end(), 0.f);
                for (int k = 0; k < P; ++k) {
                    const size_t idx = size_t(j) * P + size_t(k);
                    re_[size_t(k)] = idx < h.size() ? h[idx] : 0.f;
                }
                fft_.forward(re_.data(), im_.data());
                std::copy(re_.begin(), re_.begin() + B, hRe_[c].begin() + long(j) * B);
                std::copy(im_.begin(), im_.begin() + B, hIm_[c].begin() + long(j) * B);
            }
        }
        xRe_.assign(size_t(std::max(K_, 1)) * B, 0.f);
        xIm_.assign(size_t(std::max(K_, 1)) * B, 0.f);
        inBuf_.assign(N, 0.f);
        active_ = K_;
        clear();
    }

    void clear() {
        std::fill(xRe_.begin(), xRe_.end(), 0.f);
        std::fill(xIm_.begin(), xIm_.end(), 0.f);
        std::fill(inBuf_.begin(), inBuf_.end(), 0.f);
        for (int c = 0; c < 2; ++c) {
            std::fill(accRe_[c].begin(), accRe_[c].end(), 0.f);
            std::fill(accIm_[c].begin(), accIm_[c].end(), 0.f);
            std::fill(outBuf_[c].begin(), outBuf_[c].end(), 0.f);
        }
        head_ = 0;
        done_ = 0;
        pos_ = 0;
    }

    int partitions() const { return K_; }
    bool stereo() const { return stereo_; }

    /** Quantas amostras do IR usar (Length). O fim é suavizado ao longo do último quarto. */
    void setLength(int samples) { active_ = std::clamp((samples + P - 1) / P, 1, std::max(K_, 1)); }

    void process(const float *in, float *outL, float *outR, int n) {
        if (K_ == 0) {
            std::fill(outL, outL + n, 0.f);
            std::fill(outR, outR + n, 0.f);
            return;
        }
        int i = 0;
        while (i < n) {
            const int seg = std::min(n - i, P - pos_);
            for (int k = 0; k < seg; ++k) {
                inBuf_[size_t(P + pos_ + k)] = in[i + k];
                outL[i + k] = outBuf_[0][size_t(pos_ + k)];
                outR[i + k] = outBuf_[stereo_ ? 1 : 0][size_t(pos_ + k)];
            }
            pos_ += seg;
            i += seg;
            // A fração das entradas antigas que cabe até aqui no bloco.
            const int target = int((long(active_ - 1) * pos_) / P);
            while (done_ < target) mac(++done_);
            if (pos_ == P) block();
        }
    }

private:
    float gain(int j) const {
        if (active_ >= K_) return 1.f;  // IR inteiro: sem suavizar o fim (o arquivo já termina)
        const float fade = std::max(1.f, float(active_) * 0.25f);
        return std::clamp(float(active_ - j) / fade, 0.f, 1.f);
    }

    /** Soma "entrada de j blocos atrás × pedaço j" no acumulador do próximo bloco. */
    void mac(int j) {
        if (j >= active_) return;
        const int slot = ((head_ - (j - 1)) % K_ + K_) % K_;
        const float g = gain(j);
        const float *xr = &xRe_[size_t(slot) * B], *xi = &xIm_[size_t(slot) * B];
        for (int c = 0; c < (stereo_ ? 2 : 1); ++c) {
            const float *hr = &hRe_[c][size_t(j) * B], *hi = &hIm_[c][size_t(j) * B];
            float *ar = accRe_[c].data(), *ai = accIm_[c].data();
            for (int b = 0; b < B; ++b) {
                ar[b] += g * (xr[b] * hr[b] - xi[b] * hi[b]);
                ai[b] += g * (xr[b] * hi[b] + xi[b] * hr[b]);
            }
        }
    }

    void block() {
        while (done_ < active_ - 1) mac(++done_);  // o que faltou (chamadas muito curtas)
        // Espectro da entrada nova: [bloco anterior, bloco atual].
        std::copy(inBuf_.begin(), inBuf_.end(), re_.begin());
        std::fill(im_.begin(), im_.end(), 0.f);
        fft_.forward(re_.data(), im_.data());
        head_ = (head_ + 1) % K_;
        std::copy(re_.begin(), re_.begin() + B, xRe_.begin() + long(head_) * B);
        std::copy(im_.begin(), im_.begin() + B, xIm_.begin() + long(head_) * B);
        const float *xr = &xRe_[size_t(head_) * B], *xi = &xIm_[size_t(head_) * B];
        const float g0 = gain(0);
        for (int c = 0; c < (stereo_ ? 2 : 1); ++c) {
            const float *hr = hRe_[c].data(), *hi = hIm_[c].data();
            float *ar = accRe_[c].data(), *ai = accIm_[c].data();
            for (int b = 0; b < B; ++b) {
                re_[size_t(b)] = ar[b] + g0 * (xr[b] * hr[b] - xi[b] * hi[b]);
                im_[size_t(b)] = ai[b] + g0 * (xr[b] * hi[b] + xi[b] * hr[b]);
            }
            for (int b = 1; b < P; ++b) {  // sinal real: a outra metade é o conjugado
                re_[size_t(N - b)] = re_[size_t(b)];
                im_[size_t(N - b)] = -im_[size_t(b)];
            }
            fft_.inverse(re_.data(), im_.data());
            std::copy(re_.begin() + P, re_.end(), outBuf_[c].begin());  // overlap-save: a 2ª metade vale
            std::fill(accRe_[c].begin(), accRe_[c].end(), 0.f);
            std::fill(accIm_[c].begin(), accIm_[c].end(), 0.f);
        }
        std::copy(inBuf_.begin() + P, inBuf_.end(), inBuf_.begin());
        done_ = 0;
        pos_ = 0;
    }

    Fft fft_;
    int K_ = 0, active_ = 0, head_ = 0, done_ = 0, pos_ = 0;
    bool stereo_ = false;
    std::vector<float> hRe_[2], hIm_[2], accRe_[2], accIm_[2], outBuf_[2];
    std::vector<float> xRe_, xIm_, inBuf_, re_, im_;
};

}  // namespace bojo
