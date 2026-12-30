#include "AudioEngine.h"

#include <chrono>
#include <android/log.h>
#include <algorithm>
#include <cmath>

#define LOG(...) __android_log_print(ANDROID_LOG_INFO, "Bojo", __VA_ARGS__)

namespace bojo {

static constexpr int kSampleRate = 48000;

int AudioEngine::start(int inputDeviceId, int outputDeviceId) {
    std::lock_guard<std::mutex> guard(lock_);
    closeStreams();

    oboe::AudioStreamBuilder out;
    out.setDirection(oboe::Direction::Output)
        ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
        ->setSharingMode(oboe::SharingMode::Exclusive)
        ->setFormat(oboe::AudioFormat::Float)
        ->setChannelCount(oboe::ChannelCount::Stereo)
        ->setSampleRate(kSampleRate)
        ->setUsage(oboe::Usage::Media)
        ->setDataCallback(this)
        ->setErrorCallback(this);
    if (outputDeviceId > 0) out.setDeviceId(outputDeviceId);
    oboe::Result r = out.openStream(output_);
    if (r != oboe::Result::OK) {
        LOG("Falha ao abrir a saída: %s", oboe::convertToText(r));
        closeStreams();
        return static_cast<int>(r);
    }

    oboe::AudioStreamBuilder in;
    in.setDirection(oboe::Direction::Input)
        ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
        ->setSharingMode(oboe::SharingMode::Exclusive)
        ->setFormat(oboe::AudioFormat::Float)
        ->setChannelCount(oboe::ChannelCount::Stereo)
        ->setSampleRate(output_->getSampleRate())
        ->setInputPreset(oboe::InputPreset::Unprocessed)
        ->setBufferCapacityInFrames(output_->getBufferCapacityInFrames() * 2);
    if (inputDeviceId > 0) in.setDeviceId(inputDeviceId);
    r = in.openStream(input_);
    if (r != oboe::Result::OK) {
        LOG("Falha ao abrir a entrada: %s", oboe::convertToText(r));
        closeStreams();
        return static_cast<int>(r);
    }

    sampleRate_.store(output_->getSampleRate());
    inChannels_.store(input_->getChannelCount());
    // Áudio parado aqui: o Board pode descartar a cadeia antiga. A tela manda a cadeia de novo.
    board_.reset(static_cast<float>(output_->getSampleRate()));
    const int cap = output_->getBufferCapacityInFrames() + 1024;
    mono_.assign(size_t(cap), 0.f);
    outL_.assign(size_t(cap), 0.f);
    outR_.assign(size_t(cap), 0.f);

    setSharedInputStream(input_);
    setSharedOutputStream(output_);
    r = FullDuplexStream::start();
    if (r != oboe::Result::OK) {
        LOG("Falha ao iniciar: %s", oboe::convertToText(r));
        closeStreams();
        return static_cast<int>(r);
    }
    running_.store(true);
    LOG("Áudio iniciado: %d Hz, entrada %d canais, saída %d canais", output_->getSampleRate(),
        input_->getChannelCount(), output_->getChannelCount());
    return 0;
}

void AudioEngine::shutdown() {
    std::lock_guard<std::mutex> guard(lock_);
    closeStreams();
}

void AudioEngine::closeStreams() {
    running_.store(false);
    if (output_ || input_) FullDuplexStream::stop();
    if (output_) { output_->close(); output_.reset(); }
    if (input_) { input_->close(); input_.reset(); }
}

double AudioEngine::outputLatencyMs() {
    std::lock_guard<std::mutex> guard(lock_);
    if (!output_) return -1;
    auto l = output_->calculateLatencyMillis();
    return l ? l.value() : -1;
}

oboe::DataCallbackResult AudioEngine::onBothStreamsReady(const void *inputData, int numInputFrames,
                                                         void *outputData, int numOutputFrames) {
    const auto t0 = std::chrono::steady_clock::now();
    const float *in = static_cast<const float *>(inputData);
    float *out = static_cast<float *>(outputData);
    const int inCh = getInputStream()->getChannelCount();
    const int outCh = getOutputStream()->getChannelCount();
    float inPeak = 0.f, outPeak = 0.f;

    // Bloco maior que o previsto: processa em pedaços do tamanho dos buffers.
    const int cap = static_cast<int>(mono_.size());
    for (int off = 0; off < numOutputFrames; off += cap) {
        const int n = std::min(cap, numOutputFrames - off);
        // Mono do violão: média dos canais de entrada (quadro ausente vira silêncio).
        for (int i = 0; i < n; ++i) {
            const int f = off + i;
            float x = 0.f;
            if (f < numInputFrames) {
                for (int c = 0; c < inCh; ++c) x += in[f * inCh + c];
                x /= static_cast<float>(inCh);
            }
            mono_[size_t(i)] = x;
            inPeak = std::fmax(inPeak, std::fabs(x));
        }
        board_.process(mono_.data(), outL_.data(), outR_.data(), n);
        for (int i = 0; i < n; ++i) {
            const int f = off + i;
            // Proteção: nunca manda pico acima de 0 dBFS para a GP-180.
            const float l = std::fmax(-1.f, std::fmin(1.f, outL_[size_t(i)]));
            const float r = std::fmax(-1.f, std::fmin(1.f, outR_[size_t(i)]));
            outPeak = std::fmax(outPeak, std::fmax(std::fabs(l), std::fabs(r)));
            if (outCh >= 2) {
                out[f * outCh] = l;
                out[f * outCh + 1] = r;
                for (int c = 2; c < outCh; ++c) out[f * outCh + c] = 0.f;
            } else {
                out[f] = 0.5f * (l + r);
            }
        }
    }

    if (inPeak > inPeak_.load()) inPeak_.store(inPeak);
    if (outPeak > outPeak_.load()) outPeak_.store(outPeak);
    const int fs = sampleRate_.load();
    if (fs > 0 && numOutputFrames > 0) {
        const double used = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
        const float load = float(used * fs / numOutputFrames);
        if (load > cpuPeak_.load()) cpuPeak_.store(load);
    }
    return oboe::DataCallbackResult::Continue;
}

void AudioEngine::onErrorAfterClose(oboe::AudioStream *, oboe::Result error) {
    // Cabo solto ou GP-180 desligada: só o efeito some; a tela avisa e tenta reconectar.
    LOG("Fluxo de áudio encerrado: %s", oboe::convertToText(error));
    running_.store(false);
}

}  // namespace bojo
