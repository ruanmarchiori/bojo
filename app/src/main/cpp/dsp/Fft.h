#pragma once
// FFT complexa radix-2, in-place, com partes real e imaginária em vetores separados.
#include <cmath>
#include <vector>

namespace bojo {

class Fft {
public:
    /** `n` potência de 2. Fora da thread de áudio. */
    void init(int n) {
        n_ = n;
        rev_.assign(size_t(n), 0);
        int bits = 0;
        while ((1 << bits) < n) ++bits;
        for (int i = 0; i < n; ++i) {
            int r = 0;
            for (int b = 0; b < bits; ++b)
                if (i & (1 << b)) r |= 1 << (bits - 1 - b);
            rev_[size_t(i)] = r;
        }
        cos_.resize(size_t(n / 2));
        sin_.resize(size_t(n / 2));
        for (int k = 0; k < n / 2; ++k) {
            const double a = 2.0 * 3.14159265358979323846 * k / n;
            cos_[size_t(k)] = float(std::cos(a));
            sin_[size_t(k)] = float(std::sin(a));
        }
    }
    int size() const { return n_; }

    void forward(float *re, float *im) const { run(re, im, -1.f); }

    /** Inversa já dividida por n. */
    void inverse(float *re, float *im) const {
        run(re, im, 1.f);
        const float s = 1.f / float(n_);
        for (int i = 0; i < n_; ++i) { re[i] *= s; im[i] *= s; }
    }

private:
    void run(float *re, float *im, float sign) const {
        for (int i = 0; i < n_; ++i) {
            const int j = rev_[size_t(i)];
            if (j > i) { std::swap(re[i], re[j]); std::swap(im[i], im[j]); }
        }
        for (int len = 2; len <= n_; len <<= 1) {
            const int half = len / 2, step = n_ / len;
            for (int i = 0; i < n_; i += len) {
                for (int j = 0; j < half; ++j) {
                    const float wr = cos_[size_t(j * step)], wi = sign * sin_[size_t(j * step)];
                    const int a = i + j, b = a + half;
                    const float xr = re[b] * wr - im[b] * wi;
                    const float xi = re[b] * wi + im[b] * wr;
                    re[b] = re[a] - xr;
                    im[b] = im[a] - xi;
                    re[a] += xr;
                    im[a] += xi;
                }
            }
        }
    }

    int n_ = 0;
    std::vector<int> rev_;
    std::vector<float> cos_, sin_;
};

}  // namespace bojo
