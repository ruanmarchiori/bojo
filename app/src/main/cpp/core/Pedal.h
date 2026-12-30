#pragma once
// Interface comum dos pedais do Bojo. C++ puro, sem Android: o mesmo código serve
// para o tablet (via Oboe), para os testes e para uma futura versão no PC.
#include <cstring>

namespace bojo {

/** Um parâmetro de pedal, na unidade real (s, ms, 0..1). A `key` é fixa: é ela que vai nos presets. */
struct ParamInfo {
    const char *key;
    float min;
    float max;
    float def;
};

/** Pedal de ambiência: recebe estéreo e devolve só o efeito (100% wet). */
class Pedal {
public:
    virtual ~Pedal() = default;

    virtual const char *type() const = 0;
    virtual int paramCount() const = 0;
    virtual const ParamInfo &param(int i) const = 0;

    /** Aloca memória. Fora da thread de áudio. Mantém os valores dos parâmetros. */
    virtual void init(float sampleRate, float latencyMs) = 0;
    /** Zera a cauda. */
    virtual void clear() = 0;
    /** Valor na unidade real; fora da faixa é limitado. Pode rodar na thread de áudio. */
    virtual void setParam(int i, float value) = 0;
    virtual float getParam(int i) const = 0;

    virtual bool hasFreeze() const { return false; }
    virtual void setFreeze(bool) {}

    /**
     * Arquivo usado pelo pedal (o IR do IR Reverb), pela chave. Caminho vazio = o padrão embutido.
     * Fora da thread de áudio, antes do init. Falso se o arquivo não pôde ser usado (fica o padrão).
     */
    virtual bool setFile(const char * /*key*/, const char * /*path*/) { return false; }

    /** `n` amostras de entrada estéreo → `n` amostras só do efeito. */
    virtual void process(const float *inL, const float *inR, float *wetL, float *wetR, int n) = 0;

    /** Índice do parâmetro com essa chave, ou -1. */
    int paramIndex(const char *key) const {
        for (int i = 0; i < paramCount(); ++i)
            if (std::strcmp(param(i).key, key) == 0) return i;
        return -1;
    }
};

inline float clampParam(const ParamInfo &p, float v) {
    if (!(v == v)) return p.def;  // NaN vira o padrão
    return v < p.min ? p.min : (v > p.max ? p.max : v);
}

}  // namespace bojo
