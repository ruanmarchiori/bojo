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

/** Como o valor aparece na tela. CHOICE: o valor é a posição numa lista de opções (0, 1, 2...). */
enum class Unidade {
    SECONDS, MS, PERCENT, HZ, DB, CHOICE;

    fun format(v: Float): String = when (this) {
        SECONDS -> if (v < 10f) String.format(ptBR, "%.1f s", v) else "${v.roundToInt()} s"
        MS -> "${v.roundToInt()} ms"
        PERCENT -> "${(v * 100).roundToInt()}%"
        HZ -> when {
            v < 10f -> String.format(ptBR, "%.1f Hz", v)
            v < 1000f -> "${v.roundToInt()} Hz"
            else -> String.format(ptBR, "%.1f kHz", v / 1000f)
        }
        DB -> String.format(ptBR, "%+.0f dB", v)
        CHOICE -> v.roundToInt().toString()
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
    /** Nomes das opções de um knob CHOICE, na ordem dos valores (min, min+1, ...). */
    val choices: List<String> = emptyList(),
) {
    fun clamp(v: Float): Float {
        if (v.isNaN()) return default
        val c = v.coerceIn(min, max)
        return if (unit == Unidade.CHOICE) c.roundToInt().toFloat() else c
    }

    /** Posição do knob (0 a 1) → valor. */
    fun valueAt(pos: Float): Float {
        val p = pos.coerceIn(0f, 1f)
        return clamp(
            when (curve) {
                Curve.LINEAR -> min + (max - min) * p
                Curve.LOG -> min * (max / min).pow(p)
            },
        )
    }

    /** Valor → posição do knob (0 a 1). */
    fun posOf(value: Float): Float {
        val v = clamp(value)
        return when (curve) {
            Curve.LINEAR -> (v - min) / (max - min)
            Curve.LOG -> (ln(v / min) / ln(max / min))
        }.coerceIn(0f, 1f)
    }

    fun format(value: Float): String {
        val v = clamp(value)
        if (unit == Unidade.CHOICE) choices.getOrNull((v - min).roundToInt())?.let { return it }
        return unit.format(v)
    }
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
    /** Chave do arquivo que o pedal usa (o IR do IR Reverb); null = pedal sem arquivo. */
    val fileKey: String? = null,
    /**
     * Knob que guarda a semínima em ms (o Time do Delay): o tap e o clock da GP-180 mudam ele.
     * O knob "sync" do pedal diz se o clock manda (1) ou não (0).
     */
    val tempoKey: String? = null,
) {
    fun knob(key: String): KnobSpec? = knobs.firstOrNull { it.key == key }
    fun section(s: Section): List<KnobSpec> = knobs.filter { it.section == s }
}

// Knobs que se repetem nos reverbs. Os 5 fixos seguem a mesma ordem em todos.
// O knob mostra o pre-delay que você ouve: os 50 ms do caminho USB já contam.
private fun decay(min: Float, max: Float, def: Float) =
    KnobSpec("decay", "Decay", min, max, def, Unidade.SECONDS, Section.FIXED, Curve.LOG)
private fun predelay(max: Float = 500f, def: Float = 50f) =
    KnobSpec("predelay", "Pre-delay", 50f, max, def, Unidade.MS, Section.FIXED)
private fun pct(key: String, label: String, def: Float, section: Section) =
    KnobSpec(key, label, 0f, 1f, def, Unidade.PERCENT, section)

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
            decay(0.5f, 20f, 4f),
            predelay(def = 60f),
            pct("mix", "Mix", 0.5f, Section.FIXED),
            pct("tone", "Tone", 0.5f, Section.FIXED),
            pct("mod", "Mod", 0.3f, Section.FIXED),
            pct("size", "Size", 0.6f, Section.OWN),
            pct("lowend", "Low End", 0.5f, Section.OWN),
            pct("mid", "Mid", 0.5f, Section.ADVANCED),
        ),
    )

    val plate = PedalSpec(
        type = "plate",
        name = "Plate",
        subtitle = "denso e brilhante, para dedilhado",
        colorTop = 0xFF4A4038,
        colorBottom = 0xFF2E2722,
        hasFreeze = true,
        knobs = listOf(
            decay(0.5f, 10f, 2.5f),
            predelay(),
            pct("mix", "Mix", 0.5f, Section.FIXED),
            pct("tone", "Tone", 0.65f, Section.FIXED),
            pct("mod", "Mod", 0.2f, Section.FIXED),
            pct("size", "Size", 0.5f, Section.OWN),
            pct("lowend", "Low End", 0.4f, Section.OWN),
            pct("diffusion", "Diffusion", 0.7f, Section.ADVANCED),
        ),
    )

    val room = PedalSpec(
        type = "room",
        name = "Room",
        subtitle = "ambiência curta, dá corpo",
        colorTop = 0xFF3D4A35,
        colorBottom = 0xFF263022,
        hasFreeze = true,
        knobs = listOf(
            decay(0.2f, 4f, 0.9f),
            predelay(max = 300f),
            pct("mix", "Mix", 0.45f, Section.FIXED),
            pct("tone", "Tone", 0.5f, Section.FIXED),
            pct("mod", "Mod", 0.15f, Section.FIXED),
            pct("size", "Size", 0.5f, Section.OWN),
            pct("diffusion", "Diffusion", 0.5f, Section.OWN),
            pct("lowend", "Low End", 0.5f, Section.ADVANCED),
        ),
    )

    val shimmer = PedalSpec(
        type = "shimmer",
        name = "Shimmer",
        subtitle = "cauda com oitavas acima",
        colorTop = 0xFF3F3A5C,
        colorBottom = 0xFF27243B,
        hasFreeze = true,
        knobs = listOf(
            decay(1f, 30f, 8f),
            predelay(def = 60f),
            pct("mix", "Mix", 0.5f, Section.FIXED),
            pct("tone", "Tone", 0.5f, Section.FIXED),
            pct("mod", "Mod", 0.4f, Section.FIXED),
            pct("amount", "Amount", 0.5f, Section.OWN),
            KnobSpec("shift1", "Shift 1", 0f, 2f, 0f, Unidade.CHOICE, Section.OWN, choices = listOf("+12", "+7", "−12")),
            KnobSpec(
                "shift2", "Shift 2", 0f, 5f, 0f, Unidade.CHOICE, Section.ADVANCED,
                choices = listOf("desligado", "+12", "+7", "+5", "−12", "+24"),
            ),
            KnobSpec("mode", "Mode", 0f, 1f, 0f, Unidade.CHOICE, Section.ADVANCED, choices = listOf("Cascata", "Simples")),
            pct("lowend", "Low End", 0.5f, Section.ADVANCED),
        ),
    )

    val cloud = PedalSpec(
        type = "cloud",
        name = "Cloud",
        subtitle = "reverb gigante que vira um tapete",
        colorTop = 0xFF3A4E5E,
        colorBottom = 0xFF23313D,
        hasFreeze = true,
        knobs = listOf(
            decay(1f, 40f, 12f),
            predelay(),
            pct("mix", "Mix", 0.5f, Section.FIXED),
            pct("tone", "Tone", 0.4f, Section.FIXED),
            pct("mod", "Mod", 0.5f, Section.FIXED),
            pct("diffusion", "Diffusion", 0.7f, Section.OWN),
            pct("bloom", "Bloom", 0.6f, Section.OWN),
            pct("lowend", "Low End", 0.5f, Section.ADVANCED),
        ),
    )

    val swell = PedalSpec(
        type = "swell",
        name = "Swell",
        subtitle = "pad que cresce atrás do violão",
        colorTop = 0xFF5A3F3A,
        colorBottom = 0xFF3A2824,
        hasFreeze = true,
        knobs = listOf(
            decay(0.5f, 20f, 4f),
            predelay(),
            pct("mix", "Mix", 0.55f, Section.FIXED),
            pct("tone", "Tone", 0.5f, Section.FIXED),
            pct("mod", "Mod", 0.3f, Section.FIXED),
            KnobSpec("rise", "Rise", 0.1f, 4f, 1f, Unidade.SECONDS, Section.OWN, Curve.LOG),
            pct("sensitivity", "Sensitivity", 0.5f, Section.OWN),
            pct("lowend", "Low End", 0.5f, Section.ADVANCED),
        ),
    )

    /** Sem Freeze e sem Mod: a convolução não tem realimentação para congelar nem modular. */
    val ir = PedalSpec(
        type = "ir",
        name = "IR Reverb",
        subtitle = "a acústica de um espaço real",
        colorTop = 0xFF4D4433,
        colorBottom = 0xFF302A1F,
        hasFreeze = false,
        fileKey = "ir",
        knobs = listOf(
            KnobSpec("length", "Length", 0.2f, 6f, 6f, Unidade.SECONDS, Section.FIXED, Curve.LOG),
            predelay(),
            pct("mix", "Mix", 0.5f, Section.FIXED),
            KnobSpec("highcut", "High Cut", 1000f, 20000f, 12000f, Unidade.HZ, Section.FIXED, Curve.LOG),
            KnobSpec("lowcut", "Low Cut", 20f, 1000f, 100f, Unidade.HZ, Section.ADVANCED, Curve.LOG),
            KnobSpec("width", "Width", 0f, 1.5f, 1f, Unidade.PERCENT, Section.ADVANCED),
        ),
    )

    /** Os 7 controles na face; Freeze segura as repetições girando. O tempo segue o tap da GP-180 (clock MIDI pelo USB) ou o knob. */
    val delay = PedalSpec(
        type = "delay",
        name = "Delay",
        subtitle = "repetições no tempo da música",
        colorTop = 0xFF2F4A46,
        colorBottom = 0xFF1D2F2C,
        hasFreeze = true,
        tempoKey = "time",
        knobs = listOf(
            // O Time é a semínima; a repetição sai em Time × Subdivisão, já com os 50 ms do USB descontados.
            KnobSpec("time", "Time", 60f, 2000f, 500f, Unidade.MS, Section.FIXED, Curve.LOG),
            pct("repeats", "Repeats", 0.35f, Section.FIXED),
            pct("mix", "Mix", 0.4f, Section.FIXED),
            pct("filter", "Filter", 0.5f, Section.FIXED),
            pct("grit", "Grit", 0f, Section.FIXED),
            KnobSpec("modspeed", "Mod Speed", 0.1f, 8f, 0.8f, Unidade.HZ, Section.FIXED, Curve.LOG),
            pct("moddepth", "Mod Depth", 0.1f, Section.FIXED),
            KnobSpec(
                "subdiv", "Subdivisão", 0f, 6f, 0f, Unidade.CHOICE, Section.OWN,
                choices = listOf("1/4", "1/8 pontuada", "1/8", "1/4 tercina", "1/8 tercina", "1/16", "1/2"),
            ),
            KnobSpec("mode", "Modo", 0f, 2f, 0f, Unidade.CHOICE, Section.OWN, choices = listOf("simples", "duplo", "ping-pong")),
            KnobSpec("sync", "Tempo", 0f, 1f, 1f, Unidade.CHOICE, Section.ADVANCED, choices = listOf("knob", "GP-180")),
        ),
    )

    val all: List<PedalSpec> = listOf(hall, plate, room, shimmer, cloud, swell, ir, delay)

    /** null para um tipo que esta versão não conhece (preset de uma versão mais nova). */
    fun byType(type: String): PedalSpec? = all.firstOrNull { it.type == type }
}
