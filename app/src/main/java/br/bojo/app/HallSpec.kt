package br.bojo.app

import android.content.Context
import kotlin.math.pow
import kotlin.math.roundToInt

/** Ids dos parâmetros: iguais ao enum Param de AudioEngine.h. */
object Param {
    const val DECAY = 0
    const val PRE_DELAY = 1
    const val MIX = 2
    const val TONE = 3
    const val MOD = 4
    const val SIZE = 5
    const val LOW_END = 6
    const val MID = 7
    const val PERSIST = 8
    const val ON = 9
    const val FREEZE = 10
}

/**
 * Um knob: guarda a posição de 0 a 1 e converte para a unidade do motor (`value`)
 * e para o texto da tela (`format`).
 */
class KnobSpec(
    val param: Int,
    val key: String,
    val label: String,
    val default: Float,
    val value: (Float) -> Float,
    private val text: (Float) -> String,
) {
    fun format(pos: Float): String = text(value(pos))
}

private fun pct(v: Float) = "${(v * 100).roundToInt()}%"

object HallSpec {
    // Decay de 0,5 a 20 s em escala logarítmica (o meio do knob fica perto de 3 s).
    val decay = KnobSpec(Param.DECAY, "decay", "Decay", 0.5637f, { 0.5f * 40f.pow(it) }) { v ->
        if (v < 10f) "%.1f s".format(v) else "${v.roundToInt()} s"
    }

    // O knob mostra o pre-delay que você ouve: os 50 ms do caminho USB já contam, por isso começa em 50.
    val preDelay = KnobSpec(Param.PRE_DELAY, "predelay", "Pre-delay", 10f / 450f, { 50f + 450f * it }) { v ->
        "${v.roundToInt()} ms"
    }
    val mix = KnobSpec(Param.MIX, "mix", "Mix", 0.5f, { it }, ::pct)
    val tone = KnobSpec(Param.TONE, "tone", "Tone", 0.5f, { it }, ::pct)
    val mod = KnobSpec(Param.MOD, "mod", "Mod", 0.3f, { it }, ::pct)
    val size = KnobSpec(Param.SIZE, "size", "Size", 0.6f, { it }, ::pct)
    val lowEnd = KnobSpec(Param.LOW_END, "lowend", "Low End", 0.5f, { it }, ::pct)
    val mid = KnobSpec(Param.MID, "mid", "Mid", 0.5f, { it }, ::pct)

    val fixed = listOf(decay, preDelay, mix, tone, mod)
    val own = listOf(size, lowEnd)
    val advanced = listOf(mid)
    val all = fixed + own + advanced
}

/**
 * Ajustes do Hall guardados no aparelho. Cada valor tem a sua chave: um knob novo
 * em versões futuras só usa o padrão dele, sem estragar o que já estava salvo.
 */
class HallStore(context: Context) {
    private val prefs = context.getSharedPreferences("pedal_hall", Context.MODE_PRIVATE)

    fun knob(spec: KnobSpec): Float = prefs.getFloat(spec.key, spec.default).coerceIn(0f, 1f)
    fun setKnob(spec: KnobSpec, pos: Float) = prefs.edit().putFloat(spec.key, pos).apply()

    var on: Boolean
        get() = prefs.getBoolean("on", true)
        set(v) = prefs.edit().putBoolean("on", v).apply()

    var persist: Boolean
        get() = prefs.getBoolean("persist", true)
        set(v) = prefs.edit().putBoolean("persist", v).apply()
}
