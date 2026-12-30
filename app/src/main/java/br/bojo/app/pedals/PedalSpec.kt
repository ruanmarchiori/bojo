package br.bojo.app.pedals

import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/** Onde o knob aparece no pedal. */
enum class Section { FIXED, OWN, ADVANCED }

/** Como a posição do knob (0 a 1) vira valor: linear ou logarítmica (bom para tempos). */
enum class Curve { LINEAR, LOG }

private val ptBR: Locale = Locale.forLanguageTag("pt-BR")

/** Como o valor aparece na tela. */
enum class Unidade {
    SECONDS, MS, PERCENT;

    fun format(v: Float): String = when (this) {
        SECONDS -> if (v < 10f) String.format(ptBR, "%.1f s", v) else "${v.roundToInt()} s"
        MS -> "${v.roundToInt()} ms"
        PERCENT -> "${(v * 100).roundToInt()}%"
    }
}

/**
 * Um knob, na unidade real. `key` é fixa e igual à do C++ (ParamInfo): é ela que vai nos presets.
 * Os presets guardam o valor real (4,0 s), não a posição do knob: mudar a curva depois
 * não muda o som de um preset antigo.
 */
data class KnobSpec(
    val key: String,
    val label: String,
    val min: Float,
    val max: Float,
    val default: Float,
    val unit: Unidade,
    val section: Section,
    val curve: Curve = Curve.LINEAR,
) {
    fun clamp(v: Float): Float = if (v.isNaN()) default else v.coerceIn(min, max)

    /** Posição do knob (0 a 1) → valor. */
    fun valueAt(pos: Float): Float {
        val p = pos.coerceIn(0f, 1f)
        return when (curve) {
            Curve.LINEAR -> min + (max - min) * p
            Curve.LOG -> min * (max / min).pow(p)
        }
    }

    /** Valor → posição do knob (0 a 1). */
    fun posOf(value: Float): Float {
        val v = clamp(value)
        return when (curve) {
            Curve.LINEAR -> (v - min) / (max - min)
            Curve.LOG -> (ln(v / min) / ln(max / min))
        }.coerceIn(0f, 1f)
    }

    fun format(value: Float): String = unit.format(clamp(value))
}

/** Um tipo de pedal: nome, cor e knobs. O `type` é igual ao do C++ (Registry.h). */
data class PedalSpec(
    val type: String,
    val name: String,
    val subtitle: String,
    val colorTop: Long,
    val colorBottom: Long,
    val knobs: List<KnobSpec>,
    val hasFreeze: Boolean,
) {
    fun knob(key: String): KnobSpec? = knobs.firstOrNull { it.key == key }
    fun section(s: Section): List<KnobSpec> = knobs.filter { it.section == s }
}

/** Lista dos pedais do app: alimenta o "+" da cadeia. Pedal novo = uma entrada aqui e uma no Registry.h. */
object PedalCatalog {
    val hall = PedalSpec(
        type = "hall",
        name = "Hall",
        subtitle = "salão grande e natural",
        colorTop = 0xFF26404D,
        colorBottom = 0xFF182A33,
        hasFreeze = true,
        knobs = listOf(
            KnobSpec("decay", "Decay", 0.5f, 20f, 4f, Unidade.SECONDS, Section.FIXED, Curve.LOG),
            // O knob mostra o pre-delay que você ouve: os 50 ms do caminho USB já contam.
            KnobSpec("predelay", "Pre-delay", 50f, 500f, 60f, Unidade.MS, Section.FIXED),
            KnobSpec("mix", "Mix", 0f, 1f, 0.5f, Unidade.PERCENT, Section.FIXED),
            KnobSpec("tone", "Tone", 0f, 1f, 0.5f, Unidade.PERCENT, Section.FIXED),
            KnobSpec("mod", "Mod", 0f, 1f, 0.3f, Unidade.PERCENT, Section.FIXED),
            KnobSpec("size", "Size", 0f, 1f, 0.6f, Unidade.PERCENT, Section.OWN),
            KnobSpec("lowend", "Low End", 0f, 1f, 0.5f, Unidade.PERCENT, Section.OWN),
            KnobSpec("mid", "Mid", 0f, 1f, 0.5f, Unidade.PERCENT, Section.ADVANCED),
        ),
    )

    val all: List<PedalSpec> = listOf(hall)

    /** null para um tipo que esta versão não conhece (preset de uma versão mais nova). */
    fun byType(type: String): PedalSpec? = all.firstOrNull { it.type == type }
}
