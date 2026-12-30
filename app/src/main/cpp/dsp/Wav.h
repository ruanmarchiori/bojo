#pragma once
// Leitura de WAV (PCM 16/24/32 bits ou float 32) e conversão de taxa de amostragem.
#include <cmath>
#include <cstdint>
#include <cstring>
#include <fstream>
#include <string>
#include <vector>

namespace bojo {

struct AudioData {
    float sampleRate = 0.f;
    std::vector<float> left, right;  // right vazio = mono
};

/** Lê um WAV da memória. Devolve falso e o motivo em `error` se não for um WAV aceito. */
inline bool parseWav(const uint8_t *d, size_t size, AudioData &out, std::string &error) {
    auto u16 = [&](size_t p) { return uint16_t(d[p] | (d[p + 1] << 8)); };
    auto u32 = [&](size_t p) { return uint32_t(d[p] | (d[p + 1] << 8) | (d[p + 2] << 16) | (uint32_t(d[p + 3]) << 24)); };
    if (size < 12 || std::memcmp(d, "RIFF", 4) != 0 || std::memcmp(d + 8, "WAVE", 4) != 0) {
        error = "não é um arquivo WAV";
        return false;
    }
    int format = 0, channels = 0, bits = 0;
    uint32_t rate = 0;
    size_t dataPos = 0, dataLen = 0;
    for (size_t p = 12; p + 8 <= size;) {
        const uint32_t len = u32(p + 4);
        const size_t body = p + 8;
        if (std::memcmp(d + p, "fmt ", 4) == 0 && body + 16 <= size) {
            format = u16(body);
            channels = u16(body + 2);
            rate = u32(body + 4);
            bits = u16(body + 14);
            if (format == 0xFFFE && len >= 26 && body + 26 <= size) format = u16(body + 24);  // extensível
        } else if (std::memcmp(d + p, "data", 4) == 0) {
            dataPos = body;
            dataLen = std::min<size_t>(len, size - body);
        }
        p = body + len + (len & 1);
    }
    if (!dataPos || channels < 1 || rate < 8000 || rate > 384000) {
        error = "WAV sem dados de áudio válidos";
        return false;
    }
    const bool isFloat = format == 3 && bits == 32;
    const bool isPcm = format == 1 && (bits == 16 || bits == 24 || bits == 32);
    if (!isFloat && !isPcm) {
        error = "formato de WAV não aceito (use PCM 16/24/32 bits ou float 32)";
        return false;
    }
    const int bytes = bits / 8;
    const size_t frames = dataLen / size_t(bytes * channels);
    out.sampleRate = float(rate);
    out.left.assign(frames, 0.f);
    out.right.assign(channels >= 2 ? frames : 0, 0.f);
    for (size_t f = 0; f < frames; ++f) {
        for (int c = 0; c < std::min(channels, 2); ++c) {
            const size_t p = dataPos + (f * size_t(channels) + size_t(c)) * size_t(bytes);
            float v;
            if (isFloat) { uint32_t u = u32(p); std::memcpy(&v, &u, 4); }
            else if (bits == 16) v = float(int16_t(u16(p))) / 32768.f;
            else if (bits == 24) v = float(int32_t(u32(p - 1) & 0xFFFFFF00u)) / 2147483648.f;
            else v = float(int32_t(u32(p))) / 2147483648.f;
            (c == 0 ? out.left : out.right)[f] = std::isfinite(v) ? v : 0.f;
        }
    }
    return true;
}

inline bool loadWav(const std::string &path, AudioData &out, std::string &error) {
    std::ifstream f(path, std::ios::binary);
    if (!f) { error = "não foi possível abrir o arquivo"; return false; }
    std::vector<uint8_t> bytes((std::istreambuf_iterator<char>(f)), std::istreambuf_iterator<char>());
    return parseWav(bytes.data(), bytes.size(), out, error);
}

/** Converte para `toRate` com interpolação sinc janelada (32 pontos). */
inline std::vector<float> resample(const std::vector<float> &x, float fromRate, float toRate) {
    if (x.empty() || std::fabs(fromRate - toRate) < 0.5f) return x;
    const double ratio = double(fromRate) / toRate;
    const size_t n = size_t(double(x.size()) / ratio);
    const double cutoff = std::min(1.0, 1.0 / ratio);  // corta acima do novo Nyquist ao baixar a taxa
    const int half = 16;
    std::vector<float> y(n, 0.f);
    for (size_t i = 0; i < n; ++i) {
        const double t = double(i) * ratio;
        const long c = long(std::floor(t));
        double acc = 0;
        for (long k = c - half + 1; k <= c + half; ++k) {
            if (k < 0 || k >= long(x.size())) continue;
            const double u = t - double(k);
            const double a = 3.14159265358979323846 * u * cutoff;
            const double sinc = std::fabs(a) < 1e-9 ? 1.0 : std::sin(a) / a;
            const double w = 0.5 + 0.5 * std::cos(3.14159265358979323846 * u / half);  // Hann
            acc += x[size_t(k)] * sinc * cutoff * w;
        }
        y[i] = float(acc);
    }
    return y;
}

}  // namespace bojo
