// Etapa 5: cadeia que muda sem cortar a cauda, ganhos de entrada/saída e afinador.
//   g++ -std=c++17 -O2 -I app/src/main/cpp tests/dsp/etapa5_test.cpp -o etapa5_test && ./etapa5_test
#include <cmath>
#include <cstdio>
#include <functional>
#include <vector>

#include "core/Board.h"
#include "core/Registry.h"
#include "dsp/Pitch.h"

using namespace bojo;

static const float FS = 48000.f;
static const double M_PI_ = 3.14159265358979323846;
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

static float noise() {
    static uint32_t s = 4242;
    s = s * 1664525u + 1013904223u;
    return float(int32_t(s)) / 2147483648.f;
}

/** Toca `n` amostras em blocos de 192; `in(i)` dá a entrada. Acrescenta em l/r. */
static void play(Board &b, int n, const std::function<float(int)> &in, std::vector<float> &l, std::vector<float> &r) {
    std::vector<float> buf(192), ol(192), orr(192);
    const int start = int(l.size());
    for (int i = 0; i < n; i += 192) {
        const int m = std::min(192, n - i);
        for (int j = 0; j < m; ++j) buf[size_t(j)] = in(start + i + j);
        b.process(buf.data(), ol.data(), orr.data(), m);
        l.insert(l.end(), ol.begin(), ol.begin() + m);
        r.insert(r.end(), orr.begin(), orr.begin() + m);
    }
}

static double rmsDb(const std::vector<float> &v, int a, int b) {
    double e = 0;
    for (int i = a; i < b; ++i) e += double(v[size_t(i)]) * v[size_t(i)];
    return 10 * std::log10(e / std::max(1, b - a) + 1e-30);
}

static std::unique_ptr<Chain> chainOf(std::initializer_list<const char *> types) {
    auto c = std::make_unique<Chain>();
    for (auto t : types) c->add(createPedal(t));
    return c;
}

/** Entrada: ruído no primeiro meio segundo, depois silêncio (só a cauda). */
static float burst(int i) {
    if (i >= int(FS / 2)) return 0.f;
    uint32_t h = uint32_t(i) * 2654435761u;  // depende só de i: a mesma entrada para dois Boards
    h ^= h >> 15;
    h *= 2246822519u;
    h ^= h >> 13;
    return 0.5f * float(int32_t(h)) / 2147483648.f;
}

int main() {
    run("trocar a ordem mantém a cauda do pedal (igual a quem não trocou)", [] {
        Board ref, b;
        ref.reset(FS);
        b.reset(FS);
        ref.commit(chainOf({"hall"}));
        b.commit(chainOf({"hall"}));
        std::vector<float> rl, rr, l, r;
        // Mesma entrada para os dois.
        std::vector<float> in(size_t(2 * FS));
        for (auto &x : in) x = 0.f;
        for (int i = 0; i < int(FS / 2); ++i) in[size_t(i)] = 0.5f * noise();
        auto src = [&](int i) { return in[size_t(i)]; };
        play(ref, int(FS), src, rl, rr);
        play(b, int(FS), src, l, r);
        // Pedal novo desligado na frente; o Hall continua o mesmo objeto.
        auto c = std::make_unique<Chain>();
        int d = c->add(createPedal("delay"));
        c->slot(d)->setOn(false);
        c->slot(d)->setPersist(false);
        c->keep(0, "hall");
        CHECK(b.commit(std::move(c)), "commit falhou");
        play(ref, int(FS), src, rl, rr);
        play(b, int(FS), src, l, r);
        float diff = 0.f;
        for (size_t i = 0; i < l.size(); ++i) diff = std::fmax(diff, std::fabs(l[i] - rl[i]));
        CHECK(diff < 1e-6f, "a cauda mudou com a troca de ordem: diferença %g", diff);
        CHECK(rmsDb(l, int(1.2 * FS), int(1.4 * FS)) > -60, "sem cauda depois da troca");
    });

    run("tipo diferente no lugar guardado: o lugar fica mudo, sem travar", [] {
        Board b;
        b.reset(FS);
        b.commit(chainOf({"hall"}));
        std::vector<float> l, r;
        play(b, int(FS / 2), burst, l, r);
        auto c = std::make_unique<Chain>();
        c->keep(0, "plate");  // lá está um hall
        b.commit(std::move(c));
        play(b, int(FS), burst, l, r);
        CHECK(rmsDb(l, int(FS), int(1.5 * FS)) < -200, "o lugar errado fez som");
    });

    run("duas mudanças antes do áudio rodar: a cauda continua", [] {
        Board ref, b;
        ref.reset(FS);
        b.reset(FS);
        ref.commit(chainOf({"hall"}));
        b.commit(chainOf({"hall"}));
        std::vector<float> rl, rr, l, r;
        auto src = [](int i) { return i < 24000 ? float(std::sin(i * 0.05)) * 0.3f : 0.f; };
        play(ref, int(FS), src, rl, rr);
        play(b, int(FS), src, l, r);
        // 1ª: [plate novo desligado, hall guardado]; 2ª, sem o áudio rodar: [hall (lugar 1 da 1ª)].
        auto c1 = std::make_unique<Chain>();
        int p = c1->add(createPedal("plate"));
        c1->slot(p)->setOn(false);
        c1->slot(p)->setPersist(false);
        c1->keep(0, "hall");
        b.commit(std::move(c1));
        auto c2 = std::make_unique<Chain>();
        c2->keep(1, "hall");
        b.commit(std::move(c2));
        play(ref, int(FS), src, rl, rr);
        play(b, int(FS), src, l, r);
        float diff = 0.f;
        for (size_t i = 0; i < l.size(); ++i) diff = std::fmax(diff, std::fabs(l[i] - rl[i]));
        CHECK(diff < 1e-6f, "a cauda mudou: diferença %g", diff);
    });

    run("pedal novo recém-montado (ainda não tocou) pode ser guardado na mudança seguinte", [] {
        Board b;
        b.reset(FS);
        b.commit(chainOf({"hall"}));
        auto c2 = std::make_unique<Chain>();
        c2->keep(0, "hall");
        c2->add(createPedal("delay"));
        b.commit(std::move(c2));
        auto c3 = std::make_unique<Chain>();
        c3->keep(1, "delay");  // o delay só existia na cadeia que nunca tocou
        b.commit(std::move(c3));
        std::vector<float> l, r;
        play(b, int(FS), burst, l, r);
        CHECK(rmsDb(l, int(0.6 * FS), int(FS)) > -60, "o delay guardado não tocou");
    });

    run("pedal removido some suave (sem corte seco) e depois silencia", [] {
        Board b;
        b.reset(FS);
        b.commit(chainOf({"hall"}));
        std::vector<float> l, r;
        play(b, int(FS / 2), [](int) { return 0.5f * noise(); }, l, r);
        const int at = int(l.size());
        b.commit(std::make_unique<Chain>());
        play(b, int(FS / 2), [](int) { return 0.5f * noise(); }, l, r);
        double before = rmsDb(l, at - 960, at);
        double first = rmsDb(l, at, at + 480);     // 10 ms depois
        double later = rmsDb(l, at + int(0.15 * FS), at + int(0.5 * FS));
        CHECK(first > before - 12, "cortou seco: %.1f dB antes, %.1f dB logo depois", before, first);
        CHECK(later < -200, "ainda soa depois de 150 ms: %.1f dB", later);
    });

    run("ganho de saída multiplica só o efeito", [] {
        Board a, b;
        a.reset(FS);
        b.reset(FS);
        a.commit(chainOf({"hall"}));
        b.commit(chainOf({"hall"}));
        b.setGains(1.f, 0.5f);
        std::vector<float> al, ar, bl, br;
        play(a, int(FS), burst, al, ar);
        play(b, int(FS), burst, bl, br);
        float err = 0.f;
        for (size_t i = 0; i < al.size(); ++i) err = std::fmax(err, std::fabs(bl[i] - 0.5f * al[i]));
        CHECK(err < 1e-6f, "saída não ficou na metade: erro %g", err);
    });

    run("ganho de entrada muda o que os pedais ouvem", [] {
        Board a, b;
        a.reset(FS);
        b.reset(FS);
        a.commit(chainOf({"hall"}));
        b.commit(chainOf({"hall"}));
        b.setGains(0.f, 1.f);
        std::vector<float> al, ar, bl, br;
        play(a, int(FS), burst, al, ar);
        play(b, int(FS), burst, bl, br);
        CHECK(rmsDb(al, 0, int(FS)) > -60, "referência sem som");
        CHECK(rmsDb(bl, 0, int(FS)) < -200, "entrada em zero ainda fez som");
    });

    run("o afinador lê as últimas amostras da entrada", [] {
        Board b;
        b.reset(FS);
        std::vector<float> l, r;
        play(b, 5000, [](int i) { return float(i); }, l, r);
        std::vector<float> got(1000);
        b.readInput(got.data(), 1000);
        CHECK(got[0] == 4000.f && got[999] == 4999.f, "leu %g … %g", got[0], got[999]);
    });

    // ---- detecção de nota ----
    const float notes[] = {82.41f, 110.f, 146.83f, 196.f, 246.94f, 329.63f, 440.f, 73.42f};
    for (float f0 : notes) {
        char name[64];
        std::snprintf(name, sizeof name, "afinador acha %.2f Hz (corda com harmônicos)", f0);
        run(name, [f0] {
            std::vector<float> x(4096);
            for (size_t i = 0; i < x.size(); ++i) {
                double t = double(i) / FS, w = 2 * M_PI_ * f0 * t;
                x[i] = float(0.3 * std::sin(w) + 0.25 * std::sin(2 * w + 0.4) + 0.15 * std::sin(3 * w + 1.1) +
                             0.08 * std::sin(4 * w) + 0.01 * noise());
            }
            float hz = detectPitch(x.data(), int(x.size()), FS);
            double cents = 1200 * std::log2(hz / f0);
            CHECK(std::fabs(cents) < 2.0, "achou %.3f Hz (%.2f cents)", hz, cents);
        });
    }
    run("afinador: silêncio e ruído fraco não dão nota", [] {
        std::vector<float> x(4096, 0.f);
        CHECK(detectPitch(x.data(), 4096, FS) == 0.f, "silêncio deu nota");
        for (auto &v : x) v = 0.0002f * noise();
        CHECK(detectPitch(x.data(), 4096, FS) == 0.f, "ruído fraco deu nota");
    });
    run("afinador: 3 cents acima é visto como acima", [] {
        std::vector<float> x(4096);
        const double f = 110.0 * std::pow(2.0, 3.0 / 1200);
        for (size_t i = 0; i < x.size(); ++i) x[i] = float(0.4 * std::sin(2 * M_PI_ * f * double(i) / FS));
        double c = 1200 * std::log2(detectPitch(x.data(), 4096, FS) / 110.0);
        CHECK(c > 2.0 && c < 4.0, "deu %.2f cents", c);
    });

    if (failures) {
        std::printf("\n%d verificação(ões) falharam.\n", failures);
        return 1;
    }
    std::printf("\nTodos os testes da etapa 5 passaram.\n");
    return 0;
}
