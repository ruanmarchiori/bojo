// Testes da cadeia de pedais e de todo pedal registrado. Rodam no GitHub Actions antes do APK.
//   g++ -std=c++17 -O2 -I app/src/main/cpp tests/dsp/board_test.cpp -o board_test && ./board_test
#include <cmath>
#include <cstdio>
#include <functional>
#include <vector>

#include "core/Board.h"
#include "core/Registry.h"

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

static float noise() {
    static uint32_t s = 777;
    s = s * 1664525u + 1013904223u;
    return float(int32_t(s)) / 2147483648.f;
}

/** Roda o Board em blocos de tamanho variado (como o Android entrega). Devolve L e R. */
static void play(Board &b, int n, const std::function<float(int)> &in, std::vector<float> &l, std::vector<float> &r,
                 const std::function<void(int)> &beforeBlock = nullptr) {
    l.assign(size_t(n), 0.f);
    r.assign(size_t(n), 0.f);
    std::vector<float> buf;
    int i = 0, k = 0;
    const int sizes[] = {192, 96, 512, 37, 240};
    while (i < n) {
        int m = std::min(sizes[k++ % 5], n - i);
        if (beforeBlock) beforeBlock(i);
        buf.resize(size_t(m));
        for (int j = 0; j < m; ++j) buf[size_t(j)] = in(i + j);
        b.process(buf.data(), l.data() + i, r.data() + i, m);
        i += m;
    }
}

static double rmsDb(const std::vector<float> &v, int a, int b) {
    double e = 0;
    for (int i = a; i < b; ++i) e += double(v[size_t(i)]) * v[size_t(i)];
    return 10 * std::log10(e / std::max(1, b - a) + 1e-30);
}

static bool allZero(const std::vector<float> &v, int a, int b) {
    for (int i = a; i < b; ++i)
        if (v[size_t(i)] != 0.f) return false;
    return true;
}

static std::unique_ptr<Chain> chainOf(const char *type) {
    auto c = std::make_unique<Chain>();
    c->add(createPedal(type));
    return c;
}

int main() {
    // ---- todo pedal registrado ----
    for (const auto &def : kPedals) {
        std::string t = def.type;

        run((t + ": parâmetros com chave única e padrão dentro da faixa").c_str(), [&] {
            auto p = def.create();
            CHECK(std::string(p->type()) == t, "type() = %s", p->type());
            for (int i = 0; i < p->paramCount(); ++i) {
                const ParamInfo &pi = p->param(i);
                CHECK(pi.min < pi.max && pi.def >= pi.min && pi.def <= pi.max, "%s fora da faixa", pi.key);
                CHECK(p->paramIndex(pi.key) == i, "chave %s repetida", pi.key);
                CHECK(std::fabs(p->getParam(i) - pi.def) < 1e-6f, "%s não começa no padrão", pi.key);
            }
            CHECK(p->paramIndex("nao-existe") == -1, "chave inexistente achada");
        });

        run((t + ": valores fora da faixa são limitados").c_str(), [&] {
            auto p = def.create();
            for (int i = 0; i < p->paramCount(); ++i) {
                p->setParam(i, 1e9f);
                CHECK(p->getParam(i) == p->param(i).max, "%s acima do máximo", p->param(i).key);
                p->setParam(i, -1e9f);
                CHECK(p->getParam(i) == p->param(i).min, "%s abaixo do mínimo", p->param(i).key);
                p->setParam(i, NAN);
                CHECK(p->getParam(i) == p->param(i).def, "%s com NaN", p->param(i).key);
            }
        });

        run((t + ": silêncio entra, silêncio sai").c_str(), [&] {
            Board b;
            b.reset(FS);
            b.commit(chainOf(t.c_str()));
            std::vector<float> l, r;
            play(b, int(FS), [](int) { return 0.f; }, l, r);
            CHECK(allZero(l, 0, int(FS)) && allZero(r, 0, int(FS)), "saiu som sem entrada");
        });

        run((t + ": estável com tudo no máximo (20 s de ruído)").c_str(), [&] {
            auto c = std::make_unique<Chain>();
            auto p = def.create();
            for (int i = 0; i < p->paramCount(); ++i) p->setParam(i, p->param(i).max);
            c->add(std::move(p));
            Board b;
            b.reset(FS);
            b.commit(std::move(c));
            std::vector<float> l, r;
            play(b, int(20 * FS), [](int) { return noise() * 0.5f; }, l, r);
            bool finite = true;
            for (float v : l) finite = finite && std::isfinite(v);
            double late = rmsDb(l, int(19 * FS), int(20 * FS));
            CHECK(finite && late < 20, "instável: %.1f dB, finito=%d", late, int(finite));
        });

        run((t + ": desligado sem Persist fica mudo").c_str(), [&] {
            auto c = chainOf(t.c_str());
            c->slot(0)->setOn(false);
            c->slot(0)->setPersist(false);
            Board b;
            b.reset(FS);
            b.commit(std::move(c));
            std::vector<float> l, r;
            play(b, int(FS), [](int) { return noise(); }, l, r);
            CHECK(allZero(l, 0, int(FS)), "pedal desligado fez som");
        });
    }

    // ---- registro ----
    run("tipo desconhecido não cria pedal (preset de versão mais nova)", [] {
        CHECK(createPedal("pedal-do-futuro") == nullptr, "criou pedal inexistente");
        CHECK(paramIndexOf("hall", "decay") == 0, "decay do hall = %d", paramIndexOf("hall", "decay"));
        CHECK(paramIndexOf("hall", "xyz") == -1, "chave inexistente");
    });

    // ---- cadeia ----
    run("sem cadeia publicada, a saída é silêncio", [] {
        Board b;
        b.reset(FS);
        std::vector<float> l, r;
        play(b, 4800, [](int) { return noise(); }, l, r);
        CHECK(allZero(l, 0, 4800), "saiu som sem cadeia");
    });

    run("sem taxa de amostragem não publica", [] {
        Board b;
        CHECK(!b.commit(chainOf("hall")), "publicou com fs = 0");
    });

    run("em série: o 2º pedal recebe o seco + o efeito do 1º; a saída não tem o seco", [] {
        // Referência feita à mão com dois pedais soltos.
        auto a = createPedal("hall"), bb = createPedal("hall");
        a->setParam(HallPedal::Mod, 0);
        bb->setParam(HallPedal::Mod, 0);
        bb->setParam(HallPedal::Decay, 1.5f);
        a->init(FS, kLatencyMs);
        bb->init(FS, kLatencyMs);
        const int n = int(FS);
        std::vector<float> in(static_cast<size_t>(n) + 0), ref(static_cast<size_t>(n) + 0);
        for (int i = 0; i < n; ++i) in[size_t(i)] = i < 2000 ? noise() : 0.f;
        for (int i = 0; i < n; ++i) {
            float x = in[size_t(i)], al, ar, bl, br;
            a->process(&x, &x, &al, &ar, 1);
            float xl = x + al, xr = x + ar;
            bb->process(&xl, &xr, &bl, &br, 1);
            ref[size_t(i)] = al + bl;
        }
        auto c = std::make_unique<Chain>();
        auto p1 = createPedal("hall"), p2 = createPedal("hall");
        p1->setParam(HallPedal::Mod, 0);
        p2->setParam(HallPedal::Mod, 0);
        p2->setParam(HallPedal::Decay, 1.5f);
        c->add(std::move(p1));
        c->add(std::move(p2));
        Board b;
        b.reset(FS);
        b.commit(std::move(c));
        std::vector<float> l, r;
        play(b, n, [&](int i) { return in[size_t(i)]; }, l, r);
        double maxErr = 0;
        for (int i = 0; i < n; ++i) maxErr = std::max(maxErr, double(std::fabs(l[size_t(i)] - ref[size_t(i)])));
        CHECK(maxErr < 1e-5, "diferença máxima %g", maxErr);
    });

    run("knob enviado pela fila muda o som", [] {
        Board b;
        b.reset(FS);
        b.commit(chainOf("hall"));
        std::vector<float> l, r;
        bool sent = false;
        play(b, int(FS), [](int) { return noise() * 0.3f; }, l, r, [&](int i) {
            if (!sent && i >= int(0.5 * FS)) { b.send(0, HallPedal::Mix, 0.f); sent = true; }
        });
        double before = rmsDb(l, int(0.3 * FS), int(0.5 * FS));
        double after = rmsDb(l, int(0.9 * FS), int(FS));
        CHECK(before - after > 40, "Mix 0 pela fila só baixou %.1f dB", before - after);
    });

    run("liga/desliga pela fila (sem Persist some, com Persist a cauda continua)", [] {
        for (bool persist : {false, true}) {
            Board b;
            b.reset(FS);
            b.commit(chainOf("hall"));
            b.send(0, Command::Persist, persist ? 1.f : 0.f);
            std::vector<float> l, r;
            const int off = int(0.5 * FS);
            bool sent = false;
            play(b, int(1.2 * FS), [](int) { return noise() * 0.3f; }, l, r, [&](int i) {
                if (!sent && i >= off) { b.send(0, Command::On, 0.f); sent = true; }
            });
            if (persist) {
                double drop = rmsDb(l, int(0.3 * FS), off) - rmsDb(l, int(0.8 * FS), int(FS));
                CHECK(drop < 25, "com Persist a cauda caiu %.1f dB", drop);
            } else {
                CHECK(allZero(l, off + int(0.06 * FS), int(1.2 * FS)), "sem Persist ainda saiu som");
            }
        }
    });

    run("comando de uma cadeia antiga não mexe na nova", [] {
        Board b;
        b.reset(FS);
        b.commit(chainOf("hall"));
        b.send(0, HallPedal::Mix, 0.f);  // para a cadeia 1, que nunca tocou
        b.commit(chainOf("hall"));       // cadeia 2, Mix padrão
        std::vector<float> l, r;
        play(b, int(0.5 * FS), [](int) { return noise() * 0.3f; }, l, r);
        CHECK(rmsDb(l, int(0.3 * FS), int(0.5 * FS)) > -60, "o Mix 0 da cadeia antiga vazou para a nova");
    });

    run("comando enviado antes da troca vale quando a cadeia entra", [] {
        Board b;
        b.reset(FS);
        b.commit(chainOf("hall"));
        b.send(0, HallPedal::Mix, 0.f);  // mesma cadeia, antes do 1º bloco
        std::vector<float> l, r;
        play(b, int(0.5 * FS), [](int) { return noise() * 0.3f; }, l, r);
        CHECK(rmsDb(l, int(0.3 * FS), int(0.5 * FS)) < -80, "o Mix 0 se perdeu");
    });

    run("troca de cadeia durante o som libera a antiga só na thread da tela", [] {
        Board b;
        b.reset(FS);
        b.commit(chainOf("hall"));
        std::vector<float> l, r;
        int commits = 0;
        play(b, int(2 * FS), [](int) { return noise() * 0.3f; }, l, r, [&](int i) {
            if (i % 4800 < 300) { b.commit(chainOf("hall")); ++commits; }
        });
        b.collect();
        bool finite = true;
        for (float v : l) finite = finite && std::isfinite(v);
        CHECK(finite && commits > 10, "trocas %d, finito %d", commits, int(finite));
    });

    run("fila cheia recusa sem travar", [] {
        Board b;
        b.reset(FS);
        b.commit(chainOf("hall"));
        int ok = 0;
        for (int i = 0; i < 5000; ++i) ok += b.send(0, HallPedal::Mix, 0.5f) ? 1 : 0;
        CHECK(ok > 1000 && ok < 1024, "aceitou %d", ok);
        std::vector<float> l, r;
        play(b, 4800, [](int) { return 0.f; }, l, r);
        CHECK(b.send(0, HallPedal::Mix, 0.5f), "fila não esvaziou depois do áudio rodar");
    });

    if (failures) {
        std::printf("\n%d verificação(ões) falharam.\n", failures);
        return 1;
    }
    std::printf("\nTodos os testes da cadeia passaram.\n");
    return 0;
}
