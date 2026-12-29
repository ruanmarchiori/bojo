#include "AudioEngine.h"
#include <android/log.h>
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
    pedal_.init(static_cast<float>(output_->getSampleRate()));
    appliedVersion_ = 0;
    applyParams();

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

void AudioEngine::stop() {
    std::lock_guard<std::mutex> guard(lock_);
    closeStreams();
}

void AudioEngine::closeStreams() {
    running_.store(false);
    if (output_ || input_) FullDuplexStream::stop();
    if (output_) { output_->close(); output_.reset(); }
    if (input_) { input_->close(); input_.reset(); }
}

// Copia os knobs para o pedal. Roda no começo de cada bloco de áudio, só quando algo mudou.
void AudioEngine::applyParams() {
    const unsigned v = paramsVersion_.load();
    if (v == appliedVersion_) return;
    appliedVersion_ = v;
    HallParams p;
    p.decaySec = params_[Decay].load();
    p.preDelayMs = params_[PreDelay].load();
    p.mix = params_[Mix].load();
    p.tone = params_[Tone].load();
    p.mod = params_[Mod].load();
    p.size = params_[Size].load();
    p.lowEnd = params_[LowEnd].load();
    p.mid = params_[Mid].load();
    p.latencyMs = 50.f;  // caminho tablet + GP-180: descontado do pre-delay
    pedal_.setParams(p);
    pedal_.setPersist(params_[Persist].load() > 0.5f);
    pedal_.setOn(params_[On].load() > 0.5f);
    pedal_.setFreeze(params_[Freeze].load() > 0.5f);
}

double AudioEngine::outputLatencyMs() {
    std::lock_guard<std::mutex> guard(lock_);
    if (!output_) return -1;
    auto l = output_->calculateLatencyMillis();
    return l ? l.value() : -1;
}

oboe::DataCallbackResult AudioEngine::onBothStreamsReady(const void *inputData, int numInputFrames,
                                                         void *outputData, int numOutputFrames) {
    const float *in = static_cast<const float *>(inputData);
    float *out = static_cast<float *>(outputData);
    const int inCh = getInputStream()->getChannelCount();
    const int outCh = getOutputStream()->getChannelCount();
    applyParams();
    float inPeak = 0.f, outPeak = 0.f;

    for (int i = 0; i < numOutputFrames; ++i) {
        // Mono do violão: média dos canais de entrada (quadro ausente vira silêncio).
        float x = 0.f;
        if (i < numInputFrames) {
            for (int c = 0; c < inCh; ++c) x += in[i * inCh + c];
            x /= static_cast<float>(inCh);
        }
        inPeak = std::fmax(inPeak, std::fabs(x));

        float l, r;
        pedal_.process(x, l, r);
        // Proteção: nunca manda pico acima de 0 dBFS para a GP-180.
        l = std::fmax(-1.f, std::fmin(1.f, l));
        r = std::fmax(-1.f, std::fmin(1.f, r));
        outPeak = std::fmax(outPeak, std::fmax(std::fabs(l), std::fabs(r)));

        if (outCh >= 2) {
            out[i * outCh] = l;
            out[i * outCh + 1] = r;
            for (int c = 2; c < outCh; ++c) out[i * outCh + c] = 0.f;
        } else {
            out[i] = 0.5f * (l + r);
        }
    }

    if (inPeak > inPeak_.load()) inPeak_.store(inPeak);
    if (outPeak > outPeak_.load()) outPeak_.store(outPeak);
    return oboe::DataCallbackResult::Continue;
}

void AudioEngine::onErrorAfterClose(oboe::AudioStream *, oboe::Result error) {
    // Cabo solto ou GP-180 desligada: só o efeito some; a tela avisa e tenta reconectar.
    LOG("Fluxo de áudio encerrado: %s", oboe::convertToText(error));
    running_.store(false);
}

}  // namespace bojo
