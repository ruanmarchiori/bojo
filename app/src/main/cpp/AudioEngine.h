#pragma once
#include <atomic>
#include <memory>
#include <mutex>
#include <oboe/Oboe.h>
#include <vector>
#include "core/Board.h"

namespace bojo {

// Só entrada e saída de áudio (Oboe). Os pedais ficam no Board, em C++ puro.
// Recebe a cópia do violão pela GP-180 (USB) e devolve só o efeito.
// O som seco nunca passa por aqui: se o app parar, o violão continua na mesa.
// FullDuplexStream junta entrada e saída; AudioStreamErrorCallback avisa quando o fluxo cai (cabo solto).
class AudioEngine : public oboe::FullDuplexStream, public oboe::AudioStreamErrorCallback {
public:
    // Abre entrada e saída nos dispositivos indicados (0 = padrão do sistema).
    // Devolve 0 se deu certo ou o código de erro do Oboe.
    int start(int inputDeviceId, int outputDeviceId);
    // Fecha tudo. (O nome não é stop() porque o FullDuplexStream já tem um stop() próprio.)
    void shutdown();

    // Cadeia de pedais: a tela publica cadeias e manda knobs por aqui.
    Board &board() { return board_; }
    bool isRunning() const { return running_.load(); }
    // Picos recentes (0..1) para os medidores da tela.
    float inputLevel() { return inPeak_.exchange(0.f); }
    float outputLevel() { return outPeak_.exchange(0.f); }
    // Maior carga recente do processador (tempo do callback / duração do bloco; 1 = no limite).
    float cpuLoad() { return cpuPeak_.exchange(0.f); }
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
    Board board_;
    std::vector<float> mono_, outL_, outR_;
    std::atomic<bool> running_{false};
    std::atomic<float> inPeak_{0.f};
    std::atomic<float> outPeak_{0.f};
    std::atomic<float> cpuPeak_{0.f};
    std::atomic<int> sampleRate_{0};
    std::atomic<int> inChannels_{0};
};

}  // namespace bojo
