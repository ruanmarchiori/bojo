package br.bojo.app

/** Ponte para o motor de áudio em C++ (Oboe). */
object AudioEngine {
    init {
        System.loadLibrary("bojo")
    }

    /** Abre entrada e saída nos dispositivos (0 = padrão). Devolve 0 ou o código de erro do Oboe. */
    fun start(inputDeviceId: Int, outputDeviceId: Int): Int = nativeStart(inputDeviceId, outputDeviceId)
    fun stop() = nativeStop()
    /** Muda um knob ou chave do pedal (ids em Param). */
    fun setParam(id: Int, value: Float) = nativeSetParam(id, value)
    val isRunning: Boolean get() = nativeIsRunning()
    fun inputLevel(): Float = nativeInputLevel()
    fun outputLevel(): Float = nativeOutputLevel()
    val sampleRate: Int get() = nativeSampleRate()
    val inputChannels: Int get() = nativeInputChannels()
    val outputLatencyMs: Double get() = nativeOutputLatencyMs()

    private external fun nativeStart(inputId: Int, outputId: Int): Int
    private external fun nativeStop()
    private external fun nativeSetParam(id: Int, value: Float)
    private external fun nativeIsRunning(): Boolean
    private external fun nativeInputLevel(): Float
    private external fun nativeOutputLevel(): Float
    private external fun nativeSampleRate(): Int
    private external fun nativeInputChannels(): Int
    private external fun nativeOutputLatencyMs(): Double
}
