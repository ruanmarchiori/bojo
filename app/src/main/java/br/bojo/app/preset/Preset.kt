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
    /** Cenas de A a H (etapa 5). */
    val scenes: List<Scene> = emptyList(),
) {
    fun pedal(id: String): PedalState? = pedals.firstOrNull { it.id == id }

    fun updatePedal(id: String, f: (PedalState) -> PedalState): Preset =
        copy(pedals = pedals.map { if (it.id == id) f(it) else it })

    companion object {
        const val CURRENT_VERSION = 1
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
        json.decodeFromString(Preset.serializer(), text)
    } catch (e: Exception) {
        null
    }

    /** O preset do primeiro uso: o Hall ligado e os outros pedais desligados, todos no padrão. */
    fun default(): Preset = withCatalog(
        Preset(pedals = listOf(PedalState(id = "hall-1", type = PedalCatalog.hall.type))),
    )

    /**
     * Garante um pedal de cada tipo do catálogo: os que faltam (pedais novos desta versão)
     * entram no fim, desligados. Nada do que já estava no preset muda.
     */
    fun withCatalog(p: Preset): Preset {
        val missing = PedalCatalog.all.filter { spec -> p.pedals.none { it.type == spec.type } }
        if (missing.isEmpty()) return p
        val ids = p.pedals.map { it.id }.toMutableSet()
        val added = missing.map { spec ->
            var n = 1
            while ("${spec.type}-$n" in ids) n++
            val id = "${spec.type}-$n"
            ids += id
            PedalState(id = id, type = spec.type, on = false)
        }
        return p.copy(pedals = p.pedals + added)
    }
}
