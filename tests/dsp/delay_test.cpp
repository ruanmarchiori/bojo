// Testes do Delay. Rodam no GitHub Actions antes de gerar o APK.
//   g++ -std=c++17 -O2 -I app/src/main/cpp tests/dsp/delay_test.cpp -o delay_test && ./delay_test
#include <cmath>
#include <cstdio>
#include <functional>
#include <vector>

#include "pedals/DelayPedal.h"

using namespace bojo;

static const float FS = 48000.f;
static int failures = 0;

#define CHECK(cond, ...)                              \
    do {                                              \
        if (!(cond)) {                                \
            std::printf("  FALHOU: %s\n    ", #cond); \
            std::printf(__VA_ARGS__);                 \
            std::printf("\n");                        \
            ++failures;                               \
        }                                             \
    } while (0)

static void run(const char *name, const std::function<void()> &fn) {
    int before = failures;
    fn();
    std::printf("%s %s\n", failures == before ? "ok  " : "ERRO", name);
}

struct Out { std::vector<float> l, r; };

static DelayPedal make(float timeMs, float repeats = 0.5f) {
    DelayPedal d;
    d.setParam(DelayPedal::Time, timeMs);
    d.setParam(DelayPedal::Repeats, repeats);
    d.setParam(DelayPedal::Mix, 1.f);
    d.setParam(DelayPedal::ModDepth, 0.f);
    d.init(FS, 50.f);
    return d;
}

static Out render(DelayPedal &d, int n, const std::function<float(int)> &in,
                  const std::function<void(int)> &each = nullptr) {
    Out o; o.l.assign(size_t(n), 0.f); o.r.assign(size_t(n), 0.f);
    for (int i = 0; i < n; i += 64) {
        if (each) each(i);
        const int m = std::min(64, n - i);
        float buf[64];
        for (int k = 0; k < m; ++k) buf[k] = in(i + k);
        d.process(buf, buf, &o.l[size_t(i)], &o.r[size_t(i)], m);
    }
    return o;
}

static float impulse(int i) { return i == 0 ? 1.f : 0.f; }

/** Picos (posição, valor) acima de `thr`, separados por pelo menos 10 ms. */
static std::vector<std::pair<int, float>> peaks(const std::vector<float> &v, float thr) {
    std::vector<std::pair<int, float>> out;
    for (size_t i = 1; i + 1 < v.size(); ++i) {
        const float a = std::fabs(v[i]);
        if (a > thr && a >= std::fabs(v[i - 1]) && a >= std::fabs(v[i + 1])) {
            if (!out.empty() && int(i) - out.back().first < int(0.01f * FS)) {
                if (a > std::fabs(out.back().second)) out.back() = {int(i), v[i]};
            } else {
                out.push_back({int(i), v[i]});
            }
        }
    }
    return out;
}

int main() {
    run("1ª repetição sai 50 ms antes (latência do USB) e as outras a cada tempo inteiro", [] {
        DelayPedal d = make(500.f);
        Out o = render(d, int(2.2 * FS), impulse);
        auto p = peaks(o.l, 0.02f);
        CHECK(p.size() >= 4, "só %zu repetições", p.size());
        if (p.size() >= 4) {
            CHECK(std::abs(p[0].first - int(0.45f * FS)) <= 2, "1ª em %d, esperado %d", p[0].first, int(0.45f * FS));
            for (size_t k = 1; k < 4; ++k) {
                const int gap = p[k].first - p[k - 1].first;
                CHECK(std::abs(gap - int(0.5f * FS)) <= 2, "intervalo %zu = %d amostras", k, gap);
            }
        }
    });

    run("Repeats: cada repetição mais fraca; em 0 só uma repetição", [] {
        DelayPedal d = make(300.f, 0.5f);
        auto p = peaks(render(d, int(1.5 * FS), impulse).l, 0.01f);
        CHECK(p.size() >= 3 && std::fabs(p[1].second) < std::fabs(p[0].second) &&
                  std::fabs(p[2].second) < std::fabs(p[1].second),
              "repetições não diminuem");
        DelayPedal z = make(300.f, 0.f);
        auto q = peaks(render(z, int(1.5 * FS), impulse).l, 0.01f);
        CHECK(q.size() == 1, "%zu repetições com Repeats 0", q.size());
    });

    run("Subdivisão: 1/8 pontuada = 3/4 do tempo; 1/2 = o dobro", [] {
        DelayPedal d = make(500.f);
        d.setParam(DelayPedal::Subdiv, 1.f);
        CHECK(std::fabs(d.delaySamples() - 0.375f * FS) < 1, "1/8 pontuada: %.0f", d.delaySamples());
        d.setParam(DelayPedal::Subdiv, 6.f);
        CHECK(std::fabs(d.delaySamples() - 1.0f * FS) < 1, "1/2: %.0f", d.delaySamples());
        d.setParam(DelayPedal::Subdiv, 5.f);
        d.setParam(DelayPedal::Time, 100.f);  // 1/16 de 100 ms = 25 ms: menos que a latência
        CHECK(d.delaySamples() > 0.05f * FS, "tempo abaixo da latência: %.0f", d.delaySamples());
    });

    run("Ping-pong: repetições alternam esquerda e direita", [] {
        DelayPedal d = make(250.f, 0.6f);
        d.setParam(DelayPedal::Mode, 2.f);
        Out o = render(d, int(1.3 * FS), impulse);
        auto at = [&](int k) { return size_t(int(0.2f * FS) + k * int(0.25f * FS)); };
        for (int k = 0; k < 4; ++k) {
            const float l = std::fabs(o.l[at(k)]), r = std::fabs(o.r[at(k)]);
            const bool left = (k % 2) == 0;
            CHECK(left ? (l > 0.05f && r < 1e-4f) : (r > 0.05f && l < 1e-4f), "repetição %d: L %.3f R %.3f", k, l, r);
        }
    });

    run("Duplo: duas cabeças, no tempo e em 3/4 dele", [] {
        DelayPedal d = make(400.f, 0.f);
        d.setParam(DelayPedal::Mode, 1.f);
        Out o = render(d, int(0.6 * FS), impulse);
        auto p = peaks(o.l, 0.05f);
        CHECK(p.size() == 2, "%zu picos", p.size());
        if (p.size() == 2) {
            CHECK(std::abs(p[0].first - int(0.25f * FS)) <= 2, "cabeça 3/4 em %d", p[0].first);
            CHECK(std::abs(p[1].first - int(0.35f * FS)) <= 2, "cabeça inteira em %d", p[1].first);
        }
    });

    run("trocar o tempo tocando não estala (desliza)", [] {
        DelayPedal d = make(500.f, 0.6f);
        float worst = 0.f, prev = 0.f;
        Out o = render(d, int(3 * FS), [](int i) { return 0.4f * std::sin(2 * 3.14159265f * 220.f * float(i) / FS); },
                       [&](int i) { if (i == int(1.5 * FS)) d.setParam(DelayPedal::Time, 350.f); });
        for (size_t i = size_t(1.4 * FS); i < o.l.size(); ++i) {
            worst = std::max(worst, std::fabs(o.l[i] - prev));
            prev = o.l[i];
        }
        CHECK(worst < 0.15f, "salto de %.3f entre amostras", worst);
    });

    run("Filter escuro tira agudos das repetições", [] {
        auto hiEnergy = [](float filter) {
            DelayPedal d = make(200.f, 0.7f);
            d.setParam(DelayPedal::Filter, filter);
            Out o = render(d, int(2 * FS), impulse);
            double e = 0;  // energia da diferença entre amostras vizinhas ≈ agudos
            for (size_t i = size_t(0.5 * FS); i < o.l.size(); ++i) e += std::pow(o.l[i] - o.l[i - 1], 2.0);
            return e;
        };
        CHECK(hiEnergy(0.1f) < 0.2 * hiEnergy(0.5f), "escuro %.2e x neutro %.2e", hiEnergy(0.1f), hiEnergy(0.5f));
    });

    run("Freeze: as repetições giram sem perder volume e som novo não entra", [] {
        DelayPedal d = make(300.f, 0.5f);
        d.setParam(DelayPedal::ModDepth, 0.5f);
        Out o = render(d, int(8 * FS), [](int i) {
            if (i < int(0.2 * FS)) return 0.3f * std::sin(2 * 3.14159265f * 330.f * float(i) / FS);
            if (i > int(3 * FS)) return 0.5f * std::sin(2 * 3.14159265f * 1000.f * float(i) / FS);  // som novo, congelado
            return 0.f;
        }, [&](int i) { if (i == int(0.6 * FS)) d.setFreeze(true); });
        auto rms = [&](double a, double b) {
            double e = 0;
            for (size_t i = size_t(a * FS); i < size_t(b * FS); ++i) e += double(o.l[i]) * o.l[i];
            return 10 * std::log10(e / ((b - a) * FS) + 1e-30);
        };
        const double early = rms(0.7, 1.9), late = rms(6.5, 7.7);
        CHECK(std::fabs(early - late) < 1.0, "volume mudou de %.1f para %.1f dB", early, late);
        double e1k = 0, c = 2 * std::cos(2 * 3.14159265 * 1000.0 / FS), s1 = 0, s2 = 0;
        for (size_t i = size_t(6 * FS); i < size_t(8 * FS); ++i) { double v = o.l[i] + c * s1 - s2; s2 = s1; s1 = v; }
        e1k = std::sqrt(s1 * s1 + s2 * s2 - c * s1 * s2) / (2 * FS);
        CHECK(e1k < 1e-3, "som novo entrou (%.2e)", e1k);
    });

    run("estável no extremo: Repeats e Grit no máximo, 20 s de ruído", [] {
        DelayPedal d = make(60.f, 1.f);
        d.setParam(DelayPedal::Grit, 1.f);
        d.setParam(DelayPedal::ModDepth, 1.f);
        d.setParam(DelayPedal::Mode, 2.f);
        uint32_t s = 1;
        Out o = render(d, int(20 * FS), [&](int) { s = s * 1664525u + 1013904223u; return float(int32_t(s)) / 2147483648.f; });
        float peak = 0.f;
        bool finite = true;
        for (float v : o.l) { peak = std::max(peak, std::fabs(v)); finite = finite && std::isfinite(v); }
        CHECK(finite && peak < 4.f, "pico %.2f", peak);
    });

    if (failures) {
        std::printf("\n%d verificação(ões) falharam.\n", failures);
        return 1;
    }
    std::printf("\nTodos os testes do Delay passaram.\n");
    return 0;
}
