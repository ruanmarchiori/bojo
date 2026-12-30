#include <jni.h>
#include <memory>
#include <string>

#include "AudioEngine.h"
#include "core/Registry.h"
#include "dsp/Pitch.h"
#include <vector>

static bojo::AudioEngine engine;
// Cadeia sendo montada pela tela (só a thread da tela mexe aqui).
static std::unique_ptr<bojo::Chain> building;

static std::string str(JNIEnv *env, jstring s) {
    const char *c = env->GetStringUTFChars(s, nullptr);
    std::string out = c ? c : "";
    if (c) env->ReleaseStringUTFChars(s, c);
    return out;
}

extern "C" {

JNIEXPORT jint JNICALL
Java_br_bojo_app_AudioEngine_nativeStart(JNIEnv *, jobject, jint inputId, jint outputId) {
    return engine.start(inputId, outputId);
}

JNIEXPORT void JNICALL
Java_br_bojo_app_AudioEngine_nativeStop(JNIEnv *, jobject) { engine.shutdown(); }

JNIEXPORT jboolean JNICALL
Java_br_bojo_app_AudioEngine_nativeIsRunning(JNIEnv *, jobject) { return engine.isRunning(); }

JNIEXPORT jfloat JNICALL
Java_br_bojo_app_AudioEngine_nativeInputLevel(JNIEnv *, jobject) { return engine.inputLevel(); }

JNIEXPORT jfloat JNICALL
Java_br_bojo_app_AudioEngine_nativeOutputLevel(JNIEnv *, jobject) { return engine.outputLevel(); }

JNIEXPORT jint JNICALL
Java_br_bojo_app_AudioEngine_nativeSampleRate(JNIEnv *, jobject) { return engine.sampleRate(); }

JNIEXPORT jfloat JNICALL
Java_br_bojo_app_AudioEngine_nativeCpuLoad(JNIEnv *, jobject) { return engine.cpuLoad(); }

JNIEXPORT jint JNICALL
Java_br_bojo_app_AudioEngine_nativeInputChannels(JNIEnv *, jobject) { return engine.inputChannels(); }

JNIEXPORT jdouble JNICALL
Java_br_bojo_app_AudioEngine_nativeOutputLatencyMs(JNIEnv *, jobject) { return engine.outputLatencyMs(); }

// ---- pedais ----

JNIEXPORT jint JNICALL
Java_br_bojo_app_AudioEngine_nativeParamIndex(JNIEnv *env, jobject, jstring type, jstring key) {
    return bojo::paramIndexOf(str(env, type).c_str(), str(env, key).c_str());
}

JNIEXPORT void JNICALL
Java_br_bojo_app_AudioEngine_nativeChainBegin(JNIEnv *, jobject) {
    building = std::make_unique<bojo::Chain>();
}

/** Devolve a posição do pedal na cadeia, ou -1 se o tipo não existe nesta versão. */
JNIEXPORT jint JNICALL
Java_br_bojo_app_AudioEngine_nativeChainAdd(JNIEnv *env, jobject, jstring type) {
    if (!building) return -1;
    auto p = bojo::createPedal(str(env, type).c_str());
    return p ? building->add(std::move(p)) : -1;
}

/** O pedal que está tocando no lugar oldSlot da última cadeia publicada: a cauda continua. */
JNIEXPORT jint JNICALL
Java_br_bojo_app_AudioEngine_nativeChainKeep(JNIEnv *env, jobject, jint oldSlot, jstring type) {
    if (!building) return -1;
    return building->keep(oldSlot, str(env, type).c_str());
}

JNIEXPORT void JNICALL
Java_br_bojo_app_AudioEngine_nativeChainParam(JNIEnv *, jobject, jint slot, jint param, jfloat value) {
    if (!building) return;
    if (auto *s = building->slot(slot)) s->pedal().setParam(param, value);
}

JNIEXPORT void JNICALL
Java_br_bojo_app_AudioEngine_nativeChainFlags(JNIEnv *, jobject, jint slot, jboolean on, jboolean persist,
                                              jboolean freeze) {
    if (!building) return;
    if (auto *s = building->slot(slot)) {
        s->setOn(on);
        s->setPersist(persist);
        s->setFreeze(freeze);
    }
}

/** Arquivo do pedal (o IR). Caminho vazio = o embutido. Falso se o arquivo não pôde ser usado. */
JNIEXPORT jboolean JNICALL
Java_br_bojo_app_AudioEngine_nativeChainFile(JNIEnv *env, jobject, jint slot, jstring key, jstring path) {
    if (!building) return false;
    auto *s = building->slot(slot);
    return s && s->pedal().setFile(str(env, key).c_str(), str(env, path).c_str());
}

/** Publica a cadeia montada. Falso se o áudio ainda não abriu (a tela manda de novo quando abrir). */
JNIEXPORT jboolean JNICALL
Java_br_bojo_app_AudioEngine_nativeChainCommit(JNIEnv *, jobject) {
    if (!building) return false;
    return engine.board().commit(std::move(building));
}

JNIEXPORT jboolean JNICALL
Java_br_bojo_app_AudioEngine_nativeSetParam(JNIEnv *, jobject, jint slot, jint param, jfloat value) {
    return engine.board().send(slot, param, value);
}

/** flag: 0 = ligado, 1 = Persist, 2 = Freeze. */
JNIEXPORT jboolean JNICALL
Java_br_bojo_app_AudioEngine_nativeSetFlag(JNIEnv *, jobject, jint slot, jint flag, jboolean value) {
    static const int ids[] = {bojo::Command::On, bojo::Command::Persist, bojo::Command::Freeze};
    if (flag < 0 || flag > 2) return false;
    return engine.board().send(slot, ids[flag], value ? 1.f : 0.f);
}


/** Ganho de entrada (o que os pedais ouvem) e de saída (o efeito); 1 = sem mudança. */
JNIEXPORT void JNICALL
Java_br_bojo_app_AudioEngine_nativeSetGains(JNIEnv *, jobject, jfloat in, jfloat out) {
    engine.board().setGains(in, out);
}

/** Nota do violão agora, em Hz (0 = sem nota clara). Roda na thread da tela. */
JNIEXPORT jfloat JNICALL
Java_br_bojo_app_AudioEngine_nativeTunerHz(JNIEnv *, jobject) {
    const int fs = engine.sampleRate();
    if (fs <= 0 || !engine.isRunning()) return 0.f;
    static std::vector<float> buf(4096);
    engine.board().readInput(buf.data(), int(buf.size()));
    return bojo::detectPitch(buf.data(), int(buf.size()), float(fs));
}

}
