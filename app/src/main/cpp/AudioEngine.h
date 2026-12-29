#pragma once
#include <atomic>
#include <memory>
#include <mutex>
#include <oboe/Oboe.h>
#include "Reverb.h"

namespace bojo {

// Recebe a cópia do violão pela GP-180 (USB) e devolve só o reverb.
// O som seco nunca passa por aqui: se o app parar, o violão continua na mesa.
class AudioEngine : public oboe::FullDuplexStream {
public:
    // Abre entrada e saída nos dispositivos indicados (0 = padrão do sistema).
    // Devolve 0 se deu certo ou o código de erro do Oboe.
    int start(int inputDeviceId, int outputDeviceId);
    void stop();

    void setVolume(float v) { volume_.store(v); }
    bool isRunning() const { return running_.load(); }
    // Picos recentes (0..1) para os medidores da tela.
    float inputLevel() { return inPeak_.exchange(0.f); }
    float outputLevel() { return outPeak_.exchange(0.f); }
    int sampleRate() const { return sampleRate_.load(); }
    int inputChannels() const { return inChannels_.load(); }
    // Latência estimada da saída, em ms (-1 se indisponível).
    double outputLatencyMs();

    oboe::DataCallbackResult onBothStreamsReady(const void *inputData, int numInputFrames,
                                                void *outputData, int numOutputFrames) override;
    void onErrorAfterClose(oboe::AudioStream *stream, oboe::Result error) override;

private:
    void closeStreams();

    std::mutex lock_;
    std::shared_ptr<oboe::AudioStream> input_;
    std::shared_ptr<oboe::AudioStream> output_;
    SimpleReverb reverb_;
    std::atomic<float> volume_{0.5f};
    float gain_ = 0.f;  // volume suavizado (evita estalo ao girar o knob)
    std::atomic<bool> running_{false};
    std::atomic<float> inPeak_{0.f};
    std::atomic<float> outPeak_{0.f};
    std::atomic<int> sampleRate_{0};
    std::atomic<int> inChannels_{0};
};

}  // namespace bojo
