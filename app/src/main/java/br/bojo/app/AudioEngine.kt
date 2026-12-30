package br.bojo.app

import br.bojo.app.state.EngineLink

/** Ponte para o motor de áudio em C++ (Oboe + cadeia de pedais). */
object AudioEngine : EngineLink {
    init {
        System.loadLibrary("bojo")
    }

    /** Abre entrada e saída nos dispositivos (0 = padrão). Devolve 0 ou o código de erro do Oboe. */
    fun start(inputDeviceId: Int, outputDeviceId: Int): Int = nativeStart(inputDeviceId, outputDeviceId)
    fun stop() = nativeStop()
    override val isRunning: Boolean get() = nativeIsRunning()
    fun inputLevel(): Float = nativeInputLevel()
    fun outputLevel(): Float = nativeOutputLevel()
    val sampleRate: Int get() = nativeSampleRate()
    val inputChannels: Int get() = nativeInputChannels()
    val outputLatencyMs: Double get() = nativeOutputLatencyMs()
    /** Maior carga do processador desde a última leitura (1 = no limite; acima disso, estalos). */
    fun cpuLoad(): Float = nativeCpuLoad()

    override fun paramIndex(type: String, key: String): Int = nativeParamIndex(type, key)
    override fun chainBegin() = nativeChainBegin()
    override fun chainAdd(type: String): Int = nativeChainAdd(type)
    override fun chainKeep(oldSlot: Int, type: String): Int = nativeChainKeep(oldSlot, type)

    /** Knobs Input e Output do rack (1 = sem mudança). */
    fun setGains(input: Float, output: Float) = nativeSetGains(input, output)
    /** Nota do violão agora, em Hz (0 = sem nota clara). */
    fun tunerHz(): Float = nativeTunerHz()
    override fun chainParam(slot: Int, param: Int, value: Float) = nativeChainParam(slot, param, value)
    override fun chainFlags(slot: Int, on: Boolean, persist: Boolean, freeze: Boolean) =
        nativeChainFlags(slot, on, persist, freeze)
    override fun chainCommit(): Boolean = nativeChainCommit()
    override fun setParam(slot: Int, param: Int, value: Float): Boolean = nativeSetParam(slot, param, value)
    override fun setFlag(slot: Int, flag: Int, value: Boolean): Boolean = nativeSetFlag(slot, flag, value)
    override fun chainFile(slot: Int, key: String, path: String): Boolean = nativeChainFile(slot, key, path)

    private external fun nativeStart(inputId: Int, outputId: Int): Int
    private external fun nativeStop()
    private external fun nativeIsRunning(): Boolean
    private external fun nativeInputLevel(): Float
    private external fun nativeOutputLevel(): Float
    private external fun nativeSampleRate(): Int
    private external fun nativeInputChannels(): Int
    private external fun nativeOutputLatencyMs(): Double
    private external fun nativeCpuLoad(): Float
    private external fun nativeChainFile(slot: Int, key: String, path: String): Boolean
    private external fun nativeParamIndex(type: String, key: String): Int
    private external fun nativeChainBegin()
    private external fun nativeChainAdd(type: String): Int
    private external fun nativeChainKeep(oldSlot: Int, type: String): Int
    private external fun nativeSetGains(input: Float, output: Float)
    private external fun nativeTunerHz(): Float
    private external fun nativeChainParam(slot: Int, param: Int, value: Float)
    private external fun nativeChainFlags(slot: Int, on: Boolean, persist: Boolean, freeze: Boolean)
    private external fun nativeChainCommit(): Boolean
    private external fun nativeSetParam(slot: Int, param: Int, value: Float): Boolean
    private external fun nativeSetFlag(slot: Int, flag: Int, value: Boolean): Boolean
}
