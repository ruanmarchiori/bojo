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
Java_br_bojo_app_AudioEngine_nativeSetVolume(JNIEnv *, jobject, jfloat v) { engine.setVolume(v); }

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
