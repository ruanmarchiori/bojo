package br.bojo.app.preset

import br.bojo.app.pedals.KnobSpec
import br.bojo.app.pedals.PedalCatalog
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Preset do Bojo em JSON. O mesmo arquivo serve para o tablet, o editor no PC e as cópias
 * de segurança. Regras para não quebrar presets antigos:
 * - campos novos sempre com valor padrão;
 * - knob que falta no arquivo usa o padrão do pedal;
 * - pedal ou campo desconhecido (de uma versão mais nova) é mantido no arquivo e ignorado no som.
 */
@Serializable
data class Preset(
    val version: Int = CURRENT_VERSION,
    val name: String = "Meu som",
    /** Pedais na ordem da cadeia. */
    val pedals: List<PedalState> = emptyList(),
    /** Cenas de A a H (só as usadas). O nome da cena é a letra. */
    val scenes: List<Scene> = emptyList(),
    /** Cena atual: 0 = A ... 7 = H. */
    val scene: Int = 0,
    /** Patch da GP-180 ligado a este preset (etapa 6 troca o preset junto com o patch). */
    val patch: Int? = null,
) {
    fun pedal(id: String): PedalState? = pedals.firstOrNull { it.id == id }

    fun updatePedal(id: String, f: (PedalState) -> PedalState): Preset =
        copy(pedals = pedals.map { if (it.id == id) f(it) else it })

    companion object {
        /** 2: cenas, cena atual e patch da GP-180. */
        const val CURRENT_VERSION = 2
        const val SCENES = "ABCDEFGH"
    }
}

@Serializable
data class PedalState(
    /** Identifica o pedal na cadeia (pode haver dois do mesmo tipo). */
    val id: String,
    val type: String,
    val on: Boolean = true,
    val persist: Boolean = true,
    /** Valores na unidade real, pela chave do knob ("decay" → 4.0 s). */
    val knobs: Map<String, Float> = emptyMap(),
    /** Arquivos escolhidos, pela chave ("ir" → "igreja.wav", na pasta de IRs). Sem entrada = o embutido. */
    val files: Map<String, String> = emptyMap(),
) {
    /** Valor do knob: o salvo (limitado à faixa) ou o padrão. */
    fun value(spec: KnobSpec): Float = knobs[spec.key]?.let { spec.clamp(it) } ?: spec.default
}

/** Uma cena: quais pedais ligados e quais knobs mudam. */
@Serializable
data class Scene(
    val name: String,
    val on: Map<String, Boolean> = emptyMap(),
    val knobs: Map<String, Map<String, Float>> = emptyMap(),
)

object PresetCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
        coerceInputValues = true
    }

    fun encode(p: Preset): String = json.encodeToString(Preset.serializer(), p)

    /** null se o arquivo não é um preset válido. */
    fun decode(text: String): Preset? = try {
        val p = json.decodeFromString(Preset.serializer(), text)
        // Preset de uma versão anterior: os campos novos já vieram com o padrão; passa para a atual.
        if (p.version < Preset.CURRENT_VERSION) p.copy(version = Preset.CURRENT_VERSION) else p
    } catch (e: Exception) {
        null
    }

    /** O preset do primeiro uso: o Hall ligado e um Delay desligado, todos no padrão. */
    fun default(): Preset = Preset(
        pedals = listOf(
            PedalState(id = "hall-1", type = PedalCatalog.hall.type),
            PedalState(id = "delay-1", type = PedalCatalog.delay.type, on = false),
        ),
    )

    /** Id livre para mais um pedal desse tipo ("delay-2" se já existe "delay-1"). */
    fun newId(p: Preset, type: String): String {
        val ids = p.pedals.map { it.id }.toSet()
        var n = 1
        while ("$type-$n" in ids) n++
        return "$type-$n"
    }
}
