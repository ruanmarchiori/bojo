#pragma once
// Detecção da nota para o afinador (método YIN). C++ puro, sem Android.
// Roda na thread da tela, nunca na de áudio: aloca memória.
#include <cmath>
#include <vector>

namespace bojo {

namespace pitch_detail {

/** Diferença ao quadrado entre o sinal e ele mesmo atrasado `tau` amostras, numa janela de `w`. */
inline double diff(const float *x, int w, int tau) {
    double d = 0;
    for (int j = 0; j < w; ++j) {
        const double e = double(x[j]) - double(x[j + tau]);
        d += e * e;
    }
    return d;
}

/** Mínimo da parábola por três pontos (a, b, c) em torno do ponto do meio. */
inline double vertex(double a, double b, double c) {
    const double den = a - 2 * b + c;
    return den > 0 ? 0.5 * (a - c) / den : 0.0;
}

}  // namespace pitch_detail

/**
 * Frequência fundamental (Hz) de 60 a 1000 Hz, ou 0 se não há nota clara (silêncio, ruído,
 * acorde). Pede pelo menos ~85 ms de sinal (4096 amostras a 48 kHz).
 */
inline float detectPitch(const float *x, int n, float fs) {
    using namespace pitch_detail;
    if (n < 64 || fs <= 0) return 0.f;
    double e = 0;
    for (int i = 0; i < n; ++i) e += double(x[i]) * x[i];
    if (std::sqrt(e / n) < 0.002) return 0.f;  // fraco demais

    // 1) Estimativa rápida com metade das amostras.
    const int m = n / 2;
    const float fs2 = fs / 2;
    std::vector<float> y(static_cast<size_t>(m));
    for (int i = 0; i < m; ++i) y[size_t(i)] = 0.5f * (x[2 * i] + x[2 * i + 1]);
    const int tauMin = int(fs2 / 1000.f);
    const int tauMax = int(fs2 / 60.f);
    const int w = m - tauMax - 1;
    if (w < tauMax / 2) return 0.f;
    std::vector<double> d(static_cast<size_t>(tauMax + 2), 0.0);
    std::vector<double> cm(d.size(), 1.0);
    double run = 0;
    for (int tau = 1; tau <= tauMax + 1; ++tau) {
        d[size_t(tau)] = diff(y.data(), w, tau);
        run += d[size_t(tau)];
        cm[size_t(tau)] = run > 0 ? d[size_t(tau)] * tau / run : 1.0;
    }
    int best = -1;
    for (int tau = tauMin; tau <= tauMax; ++tau) {
        if (cm[size_t(tau)] < 0.15) {
            while (tau + 1 <= tauMax && cm[size_t(tau + 1)] < cm[size_t(tau)]) ++tau;
            best = tau;
            break;
        }
    }
    if (best < 0) {  // sem queda clara: aceita o menor valor se ainda for bom
        double low = 1.0;
        for (int tau = tauMin; tau <= tauMax; ++tau)
            if (cm[size_t(tau)] < low) { low = cm[size_t(tau)]; best = tau; }
        if (low > 0.35) return 0.f;
    }

    // 2) Refina com todas as amostras perto do período achado.
    const int center = 2 * best;
    const int wf = n - center - 4;
    if (wf < center / 2) return float(fs2 / best);
    int t = center;
    double dm = diff(x, wf, t);
    for (int k = center - 3; k <= center + 3; ++k) {
        const double v = diff(x, wf, k);
        if (v < dm) { dm = v; t = k; }
    }
    const double period = t + vertex(diff(x, wf, t - 1), dm, diff(x, wf, t + 1));
    return period > 0 ? float(fs / period) : 0.f;
}

}  // namespace bojo
