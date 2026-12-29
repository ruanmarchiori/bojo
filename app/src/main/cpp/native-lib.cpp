#include <jni.h>
#include "AudioEngine.h"

static bojo::AudioEngine engine;

extern "C" {

JNIEXPORT jint JNICALL
Java_br_bojo_app_AudioEngine_nativeStart(JNIEnv *, jobject, jint inputId, jint outputId) {
    return engine.start(inputId, outputId);
}

JNIEXPORT void JNICALL
Java_br_bojo_app_AudioEngine_nativeStop(JNIEnv *, jobject) { engine.stop(); }

JNIEXPORT void JNICALL
Java_br_bojo_app_AudioEngine_nativeSetParam(JNIEnv *, jobject, jint id, jfloat v) { engine.setParam(id, v); }

JNIEXPORT jboolean JNICALL
Java_br_bojo_app_AudioEngine_nativeIsRunning(JNIEnv *, jobject) { return engine.isRunning(); }

JNIEXPORT jfloat JNICALL
Java_br_bojo_app_AudioEngine_nativeInputLevel(JNIEnv *, jobject) { return engine.inputLevel(); }

JNIEXPORT jfloat JNICALL
Java_br_bojo_app_AudioEngine_nativeOutputLevel(JNIEnv *, jobject) { return engine.outputLevel(); }

JNIEXPORT jint JNICALL
Java_br_bojo_app_AudioEngine_nativeSampleRate(JNIEnv *, jobject) { return engine.sampleRate(); }

JNIEXPORT jint JNICALL
Java_br_bojo_app_AudioEngine_nativeInputChannels(JNIEnv *, jobject) { return engine.inputChannels(); }

JNIEXPORT jdouble JNICALL
Java_br_bojo_app_AudioEngine_nativeOutputLatencyMs(JNIEnv *, jobject) { return engine.outputLatencyMs(); }

}
