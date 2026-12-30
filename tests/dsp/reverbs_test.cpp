// Testes dos reverbs da etapa 3 (Plate, Room, Cloud, Shimmer, Swell). Rodam no GitHub Actions.
//   g++ -std=c++17 -O2 -I app/src/main/cpp tests/dsp/reverbs_test.cpp -o reverbs_test && ./reverbs_test
#include <cmath>
#include <cstdio>
#include <functional>
#include <memory>
#include <vector>

#include "core/Registry.h"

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

static std::unique_ptr<Pedal> make(const char *type) {
    auto p = createPedal(type);
    p->init(FS, 50.f);
    p->setParam(p->paramIndex("mix"), 1.f);
    if (p->paramIndex("mod") >= 0) p->setParam(p->paramIndex("mod"), 0.f);
    return p;
}

static void set(Pedal &p, const char *key, float v) { p.setParam(p.paramIndex(key), v); }

static Out render(Pedal &p, int n, const std::function<float(int)> &input,
                  const std::function<void(int)> &each = nullptr) {
    Out o; o.l.resize(size_t(n)); o.r.resize(size_t(n));
    for (int i = 0; i < n; ++i) {
        if (each) each(i);
        float x = input(i);
        p.process(&x, &x, &o.l[size_t(i)], &o.r[size_t(i)], 1);
    }
    return o;
}

static double energyDb(const Out &o, double a, double b) {
    size_t i0 = size_t(a * FS), i1 = std::min(o.l.size(), size_t(b * FS));
    double e = 0;
    for (size_t i = i0; i < i1; ++i) e += double(o.l[i]) * o.l[i] + double(o.r[i]) * o.r[i];
    return 10.0 * std::log10(e / double(i1 - i0) + 1e-30);
}

/** Instante (s) em que a energia em janelas de 20 ms é máxima. */
static double peakTime(const Out &o) {
    const size_t w = size_t(0.02 * FS);
    double best = -1, at = 0;
    for (size_t i = 0; i + w <= o.l.size(); i += w) {
        double e = 0;
        for (size_t k = i; k < i + w; ++k) e += double(o.l[k]) * o.l[k];
        if (e > best) { best = e; at = double(i) / FS; }
    }
    return at;
}

/** Tempo (s) até a cauda cair 40 dB abaixo do pico (janelas de 20 ms). */
static double tail40(const Out &o) {
    const size_t w = size_t(0.02 * FS);
    std::vector<double> e;
    for (size_t i = 0; i + w <= o.l.size(); i += w) {
        double s = 0;
        for (size_t k = i; k < i + w; ++k) s += double(o.l[k]) * o.l[k];
        e.push_back(s);
    }
    double peak = 0;
    size_t pk = 0;
    for (size_t i = 0; i < e.size(); ++i) if (e[i] > peak) { peak = e[i]; pk = i; }
    for (size_t i = e.size(); i-- > pk;)
        if (e[i] > peak * 1e-4) return double(i + 1) * 0.02;
    return 0;
}

/** Magnitude da componente de frequência f entre os instantes a e b (Goertzel). */
static double tone(const Out &o, double f, double a, double b) {
    size_t i0 = size_t(a * FS), i1 = size_t(b * FS);
    double w = 2 * 3.14159265358979 * f / FS, c = 2 * std::cos(w), s1 = 0, s2 = 0;
    for (size_t i = i0; i < i1; ++i) {
        double s = o.l[i] + c * s1 - s2;
        s2 = s1;
        s1 = s;
    }
    return std::sqrt(s1 * s1 + s2 * s2 - c * s1 * s2) / double(i1 - i0);
}

/** Energia na faixa f ± 6% entre a e b (soma de Goertzel; o afinador espalha a nota em bandas laterais). */
static double band(const Out &o, double f, double a, double b) {
    const double step = 1.0 / (b - a);
    double e = 0;
    for (double x = f * 0.94; x <= f * 1.06; x += step) { double m = tone(o, x, a, b); e += m * m; }
    return e;
}

static float impulse(int i) { return i == 0 ? 1.f : 0.f; }

int main() {
    const char *fdn[] = {"plate", "room", "cloud", "shimmer", "swell"};
    for (const char *t : fdn) {
        char name[96];
        std::snprintf(name, sizeof name, "%s: Freeze segura a cauda e não deixa som novo entrar", t);
        run(name, [t] {
            auto p = make(t);
            CHECK(p->hasFreeze(), "%s sem Freeze", t);
            set(*p, "decay", p->param(p->paramIndex("decay")).min);
            const int at = int(0.3 * FS);
            Out o = render(*p, int(4 * FS), [](int i) { return i < int(0.2 * FS) ? 0.3f * std::sin(i * 0.05f) : 0.f; },
                           [&](int i) { if (i == at) p->setFreeze(true); });
            double drop = energyDb(o, 0.4, 0.8) - energyDb(o, 3.5, 4.0);
            CHECK(drop < 8, "congelado perdeu %.1f dB", drop);
            auto q = make(t);
            q->setFreeze(true);
            Out silent = render(*q, int(FS), [](int i) { return 0.3f * std::sin(i * 0.05f); });
            CHECK(energyDb(silent, 0, 1) < -100, "entrou som com Freeze (%.1f dB)", energyDb(silent, 0, 1));
        });
    }

    run("Room é bem mais curto que o Hall no padrão", [] {
        auto room = createPedal("room"), hall = createPedal("hall");
        room->init(FS, 50); hall->init(FS, 50);
        Out r = render(*room, int(8 * FS), impulse), h = render(*hall, int(8 * FS), impulse);
        double tr = tail40(r), th = tail40(h);
        CHECK(tr < 0.6 * th, "room %.2f s x hall %.2f s", tr, th);
    });

    run("Room tem reflexões iniciais (som chega cedo)", [] {
        auto p = make("room");
        set(*p, "predelay", 50);  // 0 ms efetivos
        Out o = render(*p, int(0.2 * FS), impulse);
        CHECK(energyDb(o, 0.0, 0.012) > -70, "nada nos primeiros 12 ms (%.1f dB)", energyDb(o, 0.0, 0.012));
    });

    run("Plate é mais denso logo no início que o Hall", [] {
        auto plate = make("plate"), hall = make("hall");
        set(*plate, "decay", 2.5f); set(*hall, "decay", 2.5f);
        Out a = render(*plate, int(0.15 * FS), impulse), b = render(*hall, int(0.15 * FS), impulse);
        auto zeros = [](const Out &o) {  // amostras quase nulas entre 20 e 120 ms: menos = mais denso
            int z = 0;
            for (size_t i = size_t(0.02 * FS); i < size_t(0.12 * FS); ++i) if (std::fabs(o.l[i]) < 1e-4f) ++z;
            return z;
        };
        CHECK(zeros(a) <= zeros(b), "plate %d buracos x hall %d", zeros(a), zeros(b));
    });

    run("Cloud: Bloom alto faz a cauda crescer e chegar ao pico mais tarde", [] {
        auto lo = make("cloud"), hi = make("cloud");
        set(*lo, "bloom", 0.f); set(*hi, "bloom", 1.f);
        Out a = render(*lo, int(3 * FS), impulse), b = render(*hi, int(3 * FS), impulse);
        CHECK(peakTime(b) > peakTime(a) + 0.05, "pico bloom 0 em %.2f s, bloom 1 em %.2f s", peakTime(a), peakTime(b));
    });

    run("Cloud dura mais que o Hall no padrão", [] {
        auto c = createPedal("cloud"), h = createPedal("hall");
        c->init(FS, 50); h->init(FS, 50);
        Out a = render(*c, int(20 * FS), impulse), b = render(*h, int(20 * FS), impulse);
        CHECK(tail40(a) > 1.5 * tail40(b), "cloud %.1f s x hall %.1f s", tail40(a), tail40(b));
    });

    run("Shimmer: nota de 440 Hz ganha uma oitava acima (880 Hz) na cauda", [] {
        auto on = make("shimmer"), off = make("shimmer");
        set(*on, "amount", 1.f); set(*off, "amount", 0.f);
        set(*on, "tone", 1.f); set(*off, "tone", 1.f);
        auto in = [](int i) { return i < int(0.5 * FS) ? 0.3f * std::sin(2 * 3.14159265f * 440.f * i / FS) : 0.f; };
        Out a = render(*on, int(3 * FS), in), b = render(*off, int(3 * FS), in);
        double ra = band(a, 880, 1.0, 2.0) / (band(a, 440, 1.0, 2.0) + 1e-20);
        double rb = band(b, 880, 1.0, 2.0) / (band(b, 440, 1.0, 2.0) + 1e-20);
        CHECK(ra > 20 * rb && ra > 0.3, "energia 880/440 com shimmer %.3f, sem %.4f", ra, rb);
    });

    run("Shimmer: quinta (+7) gera ~659 Hz", [] {
        auto p = make("shimmer");
        set(*p, "amount", 1.f); set(*p, "tone", 1.f); set(*p, "shift1", 1.f); set(*p, "mode", 1.f);
        auto in = [](int i) { return i < int(0.5 * FS) ? 0.3f * std::sin(2 * 3.14159265f * 440.f * i / FS) : 0.f; };
        Out o = render(*p, int(2 * FS), in);
        double fifth = band(o, 659.26, 0.6, 1.6), off = band(o, 560, 0.6, 1.6);
        CHECK(fifth > 3 * off, "659 Hz %.2e x 560 Hz %.2e", fifth, off);
    });

    run("Shimmer no máximo ainda deixa uma cauda longa (Decay 20 s: > 6 s até -60 dB)", [] {
        auto p = make("shimmer");
        set(*p, "amount", 1.f); set(*p, "decay", 20.f);
        Out o = render(*p, int(8 * FS), [](int i) { return i < int(0.3 * FS) ? 0.3f * std::sin(i * 0.0576f) : 0.f; });
        double drop = energyDb(o, 0.3, 0.6) - energyDb(o, 6.0, 6.5);
        CHECK(drop < 60, "caiu %.1f dB até 6 s", drop);
    });

    run("Swell: logo depois do ataque o reverb está baixo e depois cresce", [] {
        auto p = make("swell");
        set(*p, "rise", 1.f);
        set(*p, "decay", 4.f);
        auto in = [](int i) {
            if (i < int(0.5 * FS)) return 0.f;
            double t = double(i) / FS - 0.5;
            return float(0.5 * std::exp(-t * 2) * std::sin(2 * 3.14159265 * 220 * t));
        };
        Out o = render(*p, int(3 * FS), in);
        double early = energyDb(o, 0.52, 0.62), later = energyDb(o, 1.3, 1.6);
        CHECK(later > early + 6, "logo após o ataque %.1f dB, depois %.1f dB", early, later);
    });

    run("Swell: Rise curto cresce mais rápido que Rise longo", [] {
        auto fast = make("swell"), slow = make("swell");
        set(*fast, "rise", 0.2f); set(*slow, "rise", 3.f);
        auto in = [](int i) {
            if (i < int(0.5 * FS)) return 0.f;
            return float(0.3 * std::sin(2 * 3.14159265 * 220 * (double(i) / FS)));
        };
        Out a = render(*fast, int(1.2 * FS), in), b = render(*slow, int(1.2 * FS), in);
        CHECK(energyDb(a, 0.8, 1.0) > energyDb(b, 0.8, 1.0) + 6, "rise curto %.1f dB, longo %.1f dB",
              energyDb(a, 0.8, 1.0), energyDb(b, 0.8, 1.0));
    });

    if (failures) {
        std::printf("\n%d verificação(ões) falharam.\n", failures);
        return 1;
    }
    std::printf("\nTodos os testes dos reverbs passaram.\n");
    return 0;
}
