// Testes do algoritmo do Hall. Rodam no GitHub Actions antes de gerar o APK:
// se algum falhar, o APK não sai.
//   g++ -std=c++17 -O2 -I app/src/main/cpp tests/dsp/hall_test.cpp -o hall_test && ./hall_test
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <functional>
#include <vector>

#include "core/Board.h"
#include "dsp/Hall.h"
#include "pedals/HallPedal.h"

using namespace bojo;

static const float FS = 48000.f;
static int failures = 0;

#define CHECK(cond, ...)                                       \
    do {                                                       \
        if (!(cond)) {                                         \
            std::printf("  FALHOU: %s\n    ", #cond);          \
            std::printf(__VA_ARGS__);                          \
            std::printf("\n");                                 \
            ++failures;                                        \
        }                                                      \
    } while (0)

static void run(const char *name, const std::function<void()> &fn) {
    int before = failures;
    fn();
    std::printf("%s %s\n", failures == before ? "ok  " : "ERRO", name);
}

/** Roda o Hall sobre `n` amostras; `input(i)` dá a entrada. Devolve L e R intercalados por canal. */
struct Out { std::vector<float> l, r; };
static Out render(Hall &h, int n, const std::function<float(int)> &input,
                  const std::function<void(int)> &each = nullptr) {
    Out o; o.l.resize(size_t(n)); o.r.resize(size_t(n));
    for (int i = 0; i < n; ++i) {
        if (each) each(i);
        h.process(input(i), 1.f, o.l[size_t(i)], o.r[size_t(i)]);
    }
    return o;
}

/** Energia média (L+R) entre os instantes a e b, em segundos, em dB. */
static double energyDb(const Out &o, double a, double b) {
    size_t i0 = size_t(a * FS), i1 = std::min(o.l.size(), size_t(b * FS));
    double e = 0;
    for (size_t i = i0; i < i1; ++i) e += double(o.l[i]) * o.l[i] + double(o.r[i]) * o.r[i];
    e /= double(i1 - i0);
    return 10.0 * std::log10(e + 1e-30);
}

static int onset(const Out &o) {
    for (size_t i = 0; i < o.l.size(); ++i)
        if (std::fabs(o.l[i]) > 1e-6f || std::fabs(o.r[i]) > 1e-6f) return int(i);
    return -1;
}

static float noise() {
    static uint32_t s = 12345;
    s = s * 1664525u + 1013904223u;
    return float(int32_t(s)) / 2147483648.f;
}

static HallParams base() {
    HallParams p;
    p.mix = 1.f;
    p.mod = 0.f;
    return p;
}

static Hall makeHall(const HallParams &p) {
    Hall h;
    h.init(FS);
    h.setParams(p);
    return h;
}

/** Hall dentro do invólucro comum (liga/desliga e Persist), uma amostra por vez. */
struct Pedalzinho {
    PedalSlot s{std::make_unique<HallPedal>()};
    Pedalzinho() {
        s.pedal().setParam(HallPedal::Mix, 1.f);
        s.pedal().setParam(HallPedal::Mod, 0.f);
        s.init(FS, 50.f);
    }
    void process(float in, float &l, float &r) { s.process(&in, &in, &l, &r, 1); }
};

static auto impulse = [](int i) { return i == 0 ? 1.f : 0.f; };
static auto silence = [](int) { return 0.f; };

int main() {
    run("linha de atraso lê atrasos fracionários em qualquer ponto do buffer", [] {
        DelayLine d;
        d.init(1000);
        const int n = d.capacity() + 4;
        // Passa várias voltas pelo buffer; o impulso tem de sair inteiro, dividido entre 2 amostras.
        for (float delay : {480.00003f, 479.99997f, 1.5f, 999.25f}) {
            d.clear();
            for (int k = 0; k < 3 * n + 7; ++k) d.write(0.f);
            float sum = 0.f, peak = 0.f;
            for (int i = 0; i < 1010; ++i) {
                d.write(i == 0 ? 1.f : 0.f);
                float v = d.read(delay);
                sum += v;
                peak = std::max(peak, v);
            }
            CHECK(std::fabs(sum - 1.f) < 1e-4f && peak >= 0.5f, "atraso %g: soma %g, pico %g", delay, sum, peak);
        }
    });

    run("silêncio entra, silêncio sai", [] {
        Hall h = makeHall(base());
        Out o = render(h, int(FS), silence);
        CHECK(onset(o) == -1, "saiu som sem entrada (amostra %d)", onset(o));
    });

    run("impulso gera cauda finita, sem NaN", [] {
        Hall h = makeHall(base());
        Out o = render(h, int(5 * FS), impulse);
        bool finite = true;
        float peak = 0;
        for (size_t i = 0; i < o.l.size(); ++i) {
            if (!std::isfinite(o.l[i]) || !std::isfinite(o.r[i])) finite = false;
            peak = std::max(peak, std::max(std::fabs(o.l[i]), std::fabs(o.r[i])));
        }
        CHECK(finite, "saída com NaN ou infinito");
        CHECK(peak > 1e-3f && peak < 2.f, "pico fora do esperado: %g", peak);
    });

    run("estável no extremo (tudo no máximo, 30 s de ruído)", [] {
        HallParams p = base();
        p.decaySec = 20; p.size = 1; p.lowEnd = 1; p.mid = 1; p.tone = 1; p.mod = 1;
        Hall h = makeHall(p);
        Out o = render(h, int(30 * FS), [](int) { return noise() * 0.5f; });
        double late = energyDb(o, 29, 30);
        CHECK(std::isfinite(late) && late < 20, "energia explodiu: %.1f dB", late);
    });

    run("Decay maior = cauda mais longa", [] {
        HallParams p = base();
        p.decaySec = 2;
        Hall a = makeHall(p);
        p.decaySec = 8;
        Hall b = makeHall(p);
        double ea = energyDb(render(a, int(2.5 * FS), impulse), 2.0, 2.5);
        double eb = energyDb(render(b, int(2.5 * FS), impulse), 2.0, 2.5);
        CHECK(eb - ea > 20, "Decay 8 s só %.1f dB acima do Decay 2 s aos 2 s", eb - ea);
    });

    run("Decay de 2 s: cai cerca de 60 dB em 2 s", [] {
        HallParams p = base();
        p.decaySec = 2;
        Hall h = makeHall(p);
        Out o = render(h, int(3 * FS), impulse);
        double drop = energyDb(o, 0.3, 0.5) - energyDb(o, 2.3, 2.5);
        CHECK(drop > 45 && drop < 75, "queda de %.1f dB (esperado ~60)", drop);
    });

    run("Freeze segura a cauda", [] {
        HallParams p = base();
        p.decaySec = 1;
        Hall frozen = makeHall(p);
        Hall normal = makeHall(p);
        const int at = int(0.3 * FS);
        Out of = render(frozen, int(5 * FS), impulse, [&](int i) { if (i == at) frozen.setFreeze(true); });
        Out on = render(normal, int(5 * FS), impulse);
        double dropFrozen = energyDb(of, 0.35, 0.6) - energyDb(of, 4.7, 5.0);
        double dropNormal = energyDb(on, 0.35, 0.6) - energyDb(on, 4.7, 5.0);
        CHECK(dropFrozen < 6, "congelado perdeu %.1f dB em 4,5 s", dropFrozen);
        CHECK(dropNormal > 60, "sem Freeze só caiu %.1f dB", dropNormal);
    });

    run("Freeze não deixa som novo entrar", [] {
        HallParams p = base();
        Hall h = makeHall(p);
        h.setFreeze(true);
        Out o = render(h, int(FS), [](int) { return noise(); });
        CHECK(onset(o) == -1, "entrou som com Freeze ligado (amostra %d)", onset(o));
    });

    run("Pre-delay desconta os 50 ms de latência", [] {
        HallParams p = base();
        p.latencyMs = 50;
        p.preDelayMs = 50;   // 50 - 50 = 0 ms efetivo
        Hall a = makeHall(p);
        p.preDelayMs = 200;  // 200 - 50 = 150 ms efetivo
        Hall b = makeHall(p);
        p.preDelayMs = 20;   // abaixo da latência: fica em 0
        Hall c = makeHall(p);
        int oa = onset(render(a, int(FS), impulse));
        int ob = onset(render(b, int(FS), impulse));
        int oc = onset(render(c, int(FS), impulse));
        int expected = int(0.150f * FS);
        CHECK(std::abs((ob - oa) - expected) <= 2, "diferença de %d amostras (esperado %d)", ob - oa, expected);
        CHECK(oc == oa, "pre-delay abaixo da latência deveria valer 0 (%d vs %d)", oc, oa);
    });

    run("Mix em 0 = mudo", [] {
        HallParams p = base();
        p.mix = 0;
        Hall h = makeHall(p);
        Out o = render(h, int(FS), impulse);
        CHECK(onset(o) == -1, "saiu som com Mix 0");
    });

    run("Tone escuro tem menos agudos que Tone brilhante", [] {
        HallParams p = base();
        p.tone = 0;
        Hall dark = makeHall(p);
        p.tone = 1;
        Hall bright = makeHall(p);
        auto hf = [](const Out &o) {  // energia da diferença entre amostras = medida de agudos
            double e = 0;
            for (size_t i = size_t(0.1 * FS); i < size_t(0.6 * FS); ++i) {
                double d = o.l[i] - o.l[i - 1];
                e += d * d;
            }
            return 10 * std::log10(e + 1e-30);
        };
        double d = hf(render(bright, int(FS), impulse)) - hf(render(dark, int(FS), impulse));
        CHECK(d > 6, "Tone brilhante só %.1f dB mais agudo", d);
    });

    run("Persist ligado: a cauda continua depois de desligar", [] {
        Pedalzinho ped;
        ped.s.setPersist(true);
        const int off = int(0.5 * FS);
        std::vector<float> l(size_t(1.5 * FS)), r(l.size());
        for (int i = 0; i < int(l.size()); ++i) {
            if (i == off) ped.s.setOn(false);
            ped.process(i < off ? noise() * 0.5f : noise() * 0.5f, l[size_t(i)], r[size_t(i)]);
        }
        Out o{l, r};
        double drop = energyDb(o, 0.4, 0.5) - energyDb(o, 0.8, 1.0);
        CHECK(drop < 20, "cauda caiu %.1f dB logo depois de desligar", drop);
    });

    run("Persist desligado: some em até 50 ms e não volta", [] {
        Pedalzinho ped;
        ped.s.setPersist(false);
        const int off = int(0.5 * FS);
        int lastSound = -1;
        for (int i = 0; i < int(1.5 * FS); ++i) {
            if (i == off) ped.s.setOn(false);
            float l, r;
            ped.process(noise() * 0.5f, l, r);
            if (l != 0.f || r != 0.f) lastSound = i;
        }
        CHECK(lastSound >= off && lastSound <= off + int(0.05 * FS),
              "último som em %.1f ms depois de desligar", (lastSound - off) * 1000.0 / FS);
    });

    run("Religar sem Persist começa limpo (sem resto da cauda antiga)", [] {
        Pedalzinho ped;
        ped.s.setPersist(false);
        float l, r;
        for (int i = 0; i < int(0.5 * FS); ++i) ped.process(noise(), l, r);
        ped.s.setOn(false);
        for (int i = 0; i < int(0.2 * FS); ++i) ped.process(0.f, l, r);
        ped.s.setOn(true);
        int heard = -1;
        for (int i = 0; i < int(0.5 * FS); ++i) {
            ped.process(0.f, l, r);
            if (heard < 0 && (std::fabs(l) > 1e-6f || std::fabs(r) > 1e-6f)) heard = i;
        }
        CHECK(heard == -1, "voltou som antigo na amostra %d", heard);
    });

    if (failures) {
        std::printf("\n%d verificação(ões) falharam.\n", failures);
        return 1;
    }
    std::printf("\nTodos os testes do Hall passaram.\n");
    return 0;
}
