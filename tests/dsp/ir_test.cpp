// Testes do IR Reverb: FFT, convolução particionada, leitura de WAV e o pedal. Rodam no GitHub Actions.
//   g++ -std=c++17 -O2 -I app/src/main/cpp tests/dsp/ir_test.cpp -o ir_test && ./ir_test
#include <cmath>
#include <cstdio>
#include <cstdint>
#include <fstream>
#include <functional>
#include <string>
#include <vector>

#include "dsp/Convolver.h"
#include "dsp/Fft.h"
#include "dsp/Wav.h"
#include "pedals/IrPedal.h"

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

static uint32_t seed = 99;
static float rnd() {
    seed = seed * 1664525u + 1013904223u;
    return float(int32_t(seed)) / 2147483648.f;
}

static std::vector<float> brute(const std::vector<float> &x, const std::vector<float> &h, int delay) {
    std::vector<float> y(x.size(), 0.f);
    for (size_t n = 0; n < x.size(); ++n) {
        if (long(n) - delay < 0) continue;
        const size_t m = n - size_t(delay);
        double acc = 0;
        for (size_t k = 0; k < h.size() && k <= m; ++k) acc += double(h[k]) * x[m - k];
        y[n] = float(acc);
    }
    return y;
}

static void putU16(std::vector<uint8_t> &b, uint32_t v) { b.push_back(uint8_t(v)); b.push_back(uint8_t(v >> 8)); }
static void putU32(std::vector<uint8_t> &b, uint32_t v) { putU16(b, v & 0xFFFF); putU16(b, v >> 16); }

/** Monta um WAV em memória. format 1 = PCM, 3 = float. */
static std::vector<uint8_t> makeWav(int format, int bits, int channels, uint32_t rate,
                                    const std::vector<float> &interleaved) {
    std::vector<uint8_t> data;
    for (float v : interleaved) {
        if (format == 3) { uint32_t u; std::memcpy(&u, &v, 4); putU32(data, u); }
        else if (bits == 16) putU16(data, uint16_t(int16_t(std::lround(v * 32767.f))));
        else if (bits == 24) {
            int32_t i = int32_t(std::lround(v * 8388607.f));
            data.push_back(uint8_t(i)); data.push_back(uint8_t(i >> 8)); data.push_back(uint8_t(i >> 16));
        }
    }
    std::vector<uint8_t> b = {'R', 'I', 'F', 'F'};
    putU32(b, uint32_t(36 + data.size() + 12));
    for (char c : std::string("WAVE")) b.push_back(uint8_t(c));
    for (char c : std::string("LIST")) b.push_back(uint8_t(c));  // bloco estranho: tem de ser pulado
    putU32(b, 4);
    for (char c : std::string("INFO")) b.push_back(uint8_t(c));
    for (char c : std::string("fmt ")) b.push_back(uint8_t(c));
    putU32(b, 16);
    putU16(b, uint16_t(format));
    putU16(b, uint16_t(channels));
    putU32(b, rate);
    putU32(b, rate * uint32_t(channels * bits / 8));
    putU16(b, uint16_t(channels * bits / 8));
    putU16(b, uint16_t(bits));
    for (char c : std::string("data")) b.push_back(uint8_t(c));
    putU32(b, uint32_t(data.size()));
    b.insert(b.end(), data.begin(), data.end());
    return b;
}

int main() {
    run("FFT ida e volta devolve o sinal e bate com a DFT", [] {
        const int n = 64;
        Fft f;
        f.init(n);
        std::vector<float> re(n), im(n), r0(n);
        for (int i = 0; i < n; ++i) re[size_t(i)] = r0[size_t(i)] = rnd();
        f.forward(re.data(), im.data());
        double errDft = 0;
        for (int k = 0; k < n; ++k) {
            double sr = 0, si = 0;
            for (int t = 0; t < n; ++t) {
                sr += r0[size_t(t)] * std::cos(2 * 3.14159265358979 * k * t / n);
                si -= r0[size_t(t)] * std::sin(2 * 3.14159265358979 * k * t / n);
            }
            errDft = std::max(errDft, std::fabs(sr - re[size_t(k)]) + std::fabs(si - im[size_t(k)]));
        }
        f.inverse(re.data(), im.data());
        double err = 0;
        for (int i = 0; i < n; ++i) err = std::max(err, double(std::fabs(re[size_t(i)] - r0[size_t(i)])));
        CHECK(errDft < 1e-4, "diferença da DFT %.2e", errDft);
        CHECK(err < 1e-5, "erro na volta %.2e", err);
    });

    for (int blockSize : {1, 37, 256, 700}) {
        char name[96];
        std::snprintf(name, sizeof name, "convolução igual à conta direta (blocos de %d, atraso de 512)", blockSize);
        run(name, [blockSize] {
            std::vector<float> h(3000), h2(2100), x(9000);
            for (auto &v : h) v = rnd() * 0.1f;
            for (auto &v : h2) v = rnd() * 0.1f;
            for (auto &v : x) v = rnd();
            Convolver c;
            c.setIr(h, h2);
            std::vector<float> l(x.size()), r(x.size());
            for (size_t i = 0; i < x.size(); i += size_t(blockSize)) {
                const int m = int(std::min(x.size() - i, size_t(blockSize)));
                c.process(&x[i], &l[i], &r[i], m);
            }
            auto el = brute(x, h, Convolver::P), er = brute(x, h2, Convolver::P);
            double e = 0;
            for (size_t i = 0; i < x.size(); ++i) e = std::max(e, double(std::fabs(l[i] - el[i]) + std::fabs(r[i] - er[i])));
            CHECK(e < 1e-3, "maior diferença %.2e", e);
        });
    }

    run("IR mono sai igual nos dois lados", [] {
        std::vector<float> h(800), x(4000);
        for (auto &v : h) v = rnd() * 0.1f;
        for (auto &v : x) v = rnd();
        Convolver c;
        c.setIr(h, {});
        std::vector<float> l(x.size()), r(x.size());
        c.process(x.data(), l.data(), r.data(), int(x.size()));
        double e = 0;
        for (size_t i = 0; i < x.size(); ++i) e = std::max(e, double(std::fabs(l[i] - r[i])));
        CHECK(e == 0, "diferença %.2e", e);
    });

    run("Length curto corta o fim do IR", [] {
        std::vector<float> h(48000, 0.f);
        h[100] = 1.f;
        h[40000] = 1.f;
        Convolver c;
        c.setIr(h, {});
        c.setLength(12000);
        std::vector<float> x(48000 + 1024, 0.f), l(x.size()), r(x.size());
        x[0] = 1.f;
        c.process(x.data(), l.data(), r.data(), int(x.size()));
        CHECK(std::fabs(l[100 + 512] - 1.f) < 1e-4, "começo do IR sumiu (%.3f)", l[100 + 512]);
        CHECK(std::fabs(l[40000 + 512]) < 1e-4, "fim do IR continuou (%.3f)", l[40000 + 512]);
    });

    run("WAV PCM 16 estéreo, PCM 24 mono e float 32 são lidos", [] {
        std::vector<float> st = {0.5f, -0.25f, 0.f, 1.f, -1.f, 0.125f};
        AudioData a;
        std::string err;
        auto b = makeWav(1, 16, 2, 44100, st);
        CHECK(parseWav(b.data(), b.size(), a, err), "16 bits: %s", err.c_str());
        CHECK(a.sampleRate == 44100.f && a.left.size() == 3 && a.right.size() == 3, "tamanho errado");
        CHECK(std::fabs(a.left[0] - 0.5f) < 1e-3 && std::fabs(a.right[0] + 0.25f) < 1e-3, "valores %.3f %.3f", a.left[0], a.right[0]);
        b = makeWav(1, 24, 1, 48000, {0.3f, -0.7f});
        CHECK(parseWav(b.data(), b.size(), a, err), "24 bits: %s", err.c_str());
        CHECK(a.right.empty() && std::fabs(a.left[1] + 0.7f) < 1e-4, "24 bits leu %.4f", a.left.empty() ? 0.f : a.left[1]);
        b = makeWav(3, 32, 1, 96000, {0.123f});
        CHECK(parseWav(b.data(), b.size(), a, err), "float: %s", err.c_str());
        CHECK(a.left.size() == 1 && a.left[0] == 0.123f, "float leu errado");
    });

    run("arquivo que não é WAV é recusado com motivo", [] {
        std::vector<uint8_t> junk = {'I', 'D', '3', 0, 1, 2, 3, 4, 5, 6, 7, 8, 9};
        AudioData a;
        std::string err;
        CHECK(!parseWav(junk.data(), junk.size(), a, err), "aceitou lixo");
        CHECK(!err.empty(), "sem motivo");
        auto b = makeWav(1, 8, 1, 48000, {});
        CHECK(!parseWav(b.data(), b.size(), a, err), "aceitou WAV vazio de 8 bits");
    });

    run("troca de taxa: 44,1 kHz → 48 kHz mantém a nota", [] {
        std::vector<float> x(44100);
        for (size_t i = 0; i < x.size(); ++i) x[i] = std::sin(2 * 3.14159265f * 1000.f * float(i) / 44100.f);
        auto y = resample(x, 44100.f, 48000.f);
        CHECK(std::abs(long(y.size()) - 48000) <= 1, "tamanho %zu", y.size());
        double err = 0;
        for (size_t i = 100; i + 100 < y.size(); ++i)
            err = std::max(err, std::fabs(double(y[i]) - std::sin(2 * 3.14159265 * 1000.0 * double(i) / 48000.0)));
        CHECK(err < 0.01, "erro %.4f", err);
    });

    // ---- o pedal ----
    auto render = [](IrPedal &p, int n, const std::function<float(int)> &in, std::vector<float> &l, std::vector<float> &r) {
        l.assign(size_t(n), 0.f);
        r.assign(size_t(n), 0.f);
        for (int i = 0; i < n; i += 256) {
            const int m = std::min(256, n - i);
            float buf[256];
            for (int k = 0; k < m; ++k) buf[k] = in(i + k);
            p.process(buf, buf, &l[size_t(i)], &r[size_t(i)], m);
        }
    };
    auto onset = [](const std::vector<float> &v) {
        for (size_t i = 0; i < v.size(); ++i) if (std::fabs(v[i]) > 1e-5f) return int(i);
        return -1;
    };

    run("IR embutido: soa, estéreo, cauda some em uns 2,5 s", [&] {
        IrPedal p;
        p.init(FS, 50);
        p.setParam(IrPedal::Mix, 1.f);
        std::vector<float> l, r;
        render(p, int(4 * FS), [](int i) { return i == 0 ? 1.f : 0.f; }, l, r);
        double e1 = 0, e3 = 0, diff = 0;
        for (size_t i = 0; i < size_t(0.5 * FS); ++i) { e1 += double(l[i]) * l[i]; diff += std::fabs(l[i] - r[i]); }
        for (size_t i = size_t(3 * FS); i < l.size(); ++i) e3 += double(l[i]) * l[i];
        CHECK(e1 > 1e-4, "quase mudo (%.2e)", e1);
        CHECK(diff > 1e-3, "esquerdo igual ao direito");
        CHECK(e3 < e1 * 1e-5, "cauda não acabou");
    });

    run("Pre-delay desconta a latência do USB e a da convolução", [&] {
        IrPedal p;
        p.init(FS, 50);
        p.setParam(IrPedal::Mix, 1.f);
        p.setParam(IrPedal::PreDelay, 160.f);  // 160 - 50 = 110 ms de atraso total
        std::vector<float> l, r;
        render(p, int(0.5 * FS), [](int i) { return i == 0 ? 1.f : 0.f; }, l, r);
        const int at = onset(l), want = int(0.110f * FS);
        CHECK(std::abs(at - want) < 48, "começou em %d, esperado %d", at, want);
    });

    run("Width 0 deixa mono; Mix 0 deixa mudo", [&] {
        IrPedal p;
        p.init(FS, 50);
        p.setParam(IrPedal::Mix, 1.f);
        p.setParam(IrPedal::Width, 0.f);
        std::vector<float> l, r;
        render(p, int(FS), [](int) { return rnd(); }, l, r);
        double d = 0;
        for (size_t i = 0; i < l.size(); ++i) d = std::max(d, double(std::fabs(l[i] - r[i])));
        CHECK(d < 1e-6, "diferença L/R %.2e", d);
        IrPedal q;
        q.setParam(IrPedal::Mix, 0.f);
        q.init(FS, 50);
        render(q, int(FS), [](int) { return rnd(); }, l, r);
        double e = 0;
        for (float v : l) e = std::max(e, double(std::fabs(v)));
        CHECK(e == 0, "saiu som com Mix 0 (%.2e)", e);
    });

    run("arquivo WAV é carregado; arquivo ruim volta ao embutido", [&] {
        // IR de teste: um único clique em 30 ms, a 44,1 kHz (a troca de taxa leva para 48 kHz).
        std::vector<float> h(44100, 0.f);
        h[size_t(0.03 * 44100)] = 0.9f;
        auto bytes = makeWav(1, 16, 1, 44100, h);
        const char *path = "ir_test_tmp.wav";
        { std::ofstream f(path, std::ios::binary); f.write(reinterpret_cast<const char *>(bytes.data()), long(bytes.size())); }
        IrPedal p;
        CHECK(p.setFile("ir", path), "não carregou");
        CHECK(p.usingFile(), "não marcou o arquivo");
        p.init(FS, 50);
        p.setParam(IrPedal::Mix, 1.f);
        p.setParam(IrPedal::LowCut, 20.f);
        std::vector<float> l, r;
        render(p, int(0.3 * FS), [](int i) { return i == 0 ? 1.f : 0.f; }, l, r);
        int peak = 0;
        for (size_t i = 0; i < l.size(); ++i) if (std::fabs(l[i]) > std::fabs(l[size_t(peak)])) peak = int(i);
        const int want = int(0.03f * FS) + Convolver::P;  // pre-delay 50 - 50 = 0; sobra a latência da convolução
        CHECK(std::abs(peak - want) < 8, "pico em %d, esperado %d", peak, want);
        std::remove(path);
        IrPedal q;
        CHECK(!q.setFile("ir", "nao-existe.wav"), "aceitou arquivo inexistente");
        CHECK(!q.usingFile(), "ficou sem IR");
        CHECK(!q.setFile("outro", ""), "aceitou chave desconhecida");
    });

    if (failures) {
        std::printf("\n%d verificação(ões) falharam.\n", failures);
        return 1;
    }
    std::printf("\nTodos os testes do IR Reverb passaram.\n");
    return 0;
}
