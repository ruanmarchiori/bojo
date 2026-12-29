#pragma once
#include <atomic>
#include <memory>
#include <mutex>
#include <oboe/Oboe.h>
#include "dsp/Hall.h"

namespace bojo {

// Recebe a cópia do violão pela GP-180 (USB) e devolve só o efeito (Hall).
// O som seco nunca passa por aqui: se o app parar, o violão continua na mesa.
class AudioEngine : public oboe::FullDuplexStream {
public:
    // Abre entrada e saída nos dispositivos indicados (0 = padrão do sistema).
    // Devolve 0 se deu certo ou o código de erro do Oboe.
    int start(int inputDeviceId, int outputDeviceId);
    void stop();

    // Knobs e chaves do pedal. Os ids batem com Param.kt.
    enum Param { Decay, PreDelay, Mix, Tone, Mod, Size, LowEnd, Mid, Persist, On, Freeze, Count };
    void setParam(int id, float v) {
        if (id < 0 || id >= Count) return;
        params_[id].store(v);
        paramsVersion_.fetch_add(1);
    }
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
    void applyParams();

    std::mutex lock_;
    std::shared_ptr<oboe::AudioStream> input_;
    std::shared_ptr<oboe::AudioStream> output_;
    HallPedal pedal_;
    std::atomic<float> params_[Count] = {4.f, 60.f, 0.5f, 0.5f, 0.3f, 0.6f, 0.5f, 0.5f, 1.f, 1.f, 0.f};
    std::atomic<unsigned> paramsVersion_{1};
    unsigned appliedVersion_ = 0;
    std::atomic<bool> running_{false};
    std::atomic<float> inPeak_{0.f};
    std::atomic<float> outPeak_{0.f};
    std::atomic<int> sampleRate_{0};
    std::atomic<int> inChannels_{0};
};

}  // namespace bojo
