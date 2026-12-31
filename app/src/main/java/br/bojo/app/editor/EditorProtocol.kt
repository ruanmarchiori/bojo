package br.bojo.app.editor

import br.bojo.app.PresetItem
import br.bojo.app.pedals.PedalCatalog
import br.bojo.app.pedals.PedalSpec
import br.bojo.app.preset.Preset
import br.bojo.app.preset.PresetCodec
import br.bojo.app.state.BojoStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** O que o editor pede ao app além do pedalboard. */
interface EditorHost {
    val store: BojoStore
    fun stepPreset(delta: Int)
    fun openFile(file: String)
    fun saveAs(name: String)
    fun import(p: Preset)
    fun tap()
    fun deleteIr(name: String)
}

/** Mensagens entre o tablet e o editor no PC (JSON pelo WebSocket). */
object EditorProtocol {
    internal val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun hex(c: Long) = "#%06X".format(c and 0xFFFFFF)

    /** Descrição de todos os pedais, para o editor desenhar cada um como no tablet. */
    fun catalog(): JsonElement = buildJsonArray {
        PedalCatalog.all.forEach { add(spec(it)) }
    }

    private fun spec(s: PedalSpec) = buildJsonObject {
        put("type", s.type)
        put("name", s.name)
        put("subtitle", s.subtitle)
        put("colorTop", hex(s.colorTop))
        put("colorBottom", hex(s.colorBottom))
        put("hasFreeze", s.hasFreeze)
        s.fileKey?.let { put("fileKey", it) }
        s.tempoKey?.let { put("tempoKey", it) }
        put("knobs", buildJsonArray {
            s.knobs.forEach { k ->
                add(buildJsonObject {
                    put("key", k.key)
                    put("label", k.label)
                    put("min", k.min)
                    put("max", k.max)
                    put("def", k.default)
                    put("unit", k.unit.name)
                    put("section", k.section.name)
                    put("curve", k.curve.name)
                    put("choices", buildJsonArray { k.choices.forEach { add(JsonPrimitive(it)) } })
                })
            }
        })
    }

    /** O estado do tablet para o editor (mandado a cada mudança). */
    fun state(store: BojoStore, presets: List<PresetItem>, irs: List<String>, atual: String): String {
        val st = store.state.value
        return buildJsonObject {
            put("t", "estado")
            put("preset", json.encodeToJsonElement(Preset.serializer(), store.saved().copy(scene = st.preset.scene)))
            put("congelados", buildJsonArray { st.frozen.sorted().forEach { add(JsonPrimitive(it)) } })
            put("arquivosRuins", buildJsonArray { st.badFiles.sorted().forEach { add(JsonPrimitive(it)) } })
            put("cenas", buildJsonArray { store.sceneNames().sorted().forEach { add(JsonPrimitive(it)) } })
            st.clockBpm?.let { put("clock", it) }
            put("presets", buildJsonArray {
                presets.forEach { p ->
                    add(buildJsonObject {
                        put("arquivo", p.file)
                        put("nome", p.name)
                        p.patch?.let { put("patch", it) }
                    })
                }
            })
            put("atual", atual)
            put("irs", buildJsonArray { irs.forEach { add(JsonPrimitive(it)) } })
        }.toString()
    }
}

/**
 * Uma conexão do editor. Até parear (código ou token) tudo é negado. `handle` roda na thread
 * da tela (mexe no BojoStore) e devolve a resposta direta, se houver; o estado novo vai para
 * todos os editores pelo servidor.
 */
class EditorSession(private val host: EditorHost, val pairing: Pairing) {
    var paired = false
        private set

    fun handle(text: String): String? {
        val m = runCatching { EditorProtocol.json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        val t = m.str("t") ?: return null
        if (t == "ola") {
            val token = m.str("token")?.takeIf { pairing.valid(it) } ?: m.str("codigo")?.let { pairing.tryCode(it) }
            paired = token != null
            return if (token == null) negado() else buildJsonObject {
                put("t", "ok")
                put("token", token)
                put("catalogo", EditorProtocol.catalog())
            }.toString()
        }
        if (!paired) return negado()
        return runCatching { comando(t, m) }.getOrNull()
    }

    private fun comando(t: String, m: JsonObject): String? {
        val s = host.store
        when (t) {
            "knob" -> s.setKnob(m.str("id")!!, m.str("key")!!, m["v"]!!.jsonPrimitive.float)
            "liga" -> s.toggleOn(m.str("id")!!)
            "persist" -> s.togglePersist(m.str("id")!!)
            "freeze" -> s.toggleFreeze(m.str("id")!!)
            "cena" -> s.selectScene(m.int("n")!!)
            "mover" -> s.movePedal(m.int("de")!!, m.int("para")!!)
            "por" -> s.addPedal(m.str("type")!!, m.int("em")!!)
            "tirar" -> s.removePedal(m.str("id")!!)
            "arquivo" -> s.setFile(m.str("id")!!, m.str("key")!!, m.str("nome").orEmpty())
            "nome" -> s.setName(m.str("nome")!!)
            "patch" -> s.setPatch(m.int("patch"))
            "preset" -> host.stepPreset(m.int("delta")!!)
            "abrir" -> host.openFile(m.str("arquivo")!!)
            "salvarComo" -> host.saveAs(m.str("nome").orEmpty())
            "tap" -> host.tap()
            "apagarIr" -> host.deleteIr(m.str("nome")!!)
            "importar" -> {
                val p = PresetCodec.decode(m.str("json").orEmpty()) ?: return aviso("Esse arquivo não é um preset do Bojo.")
                host.import(p)
            }
            "exportar" -> return buildJsonObject {
                put("t", "exportar")
                put("nome", s.preset.name)
                put("json", s.json())
            }.toString()
            else -> return null
        }
        return null
    }

    private fun negado() = buildJsonObject { put("t", "negado") }.toString()
    private fun aviso(txt: String) = buildJsonObject { put("t", "aviso"); put("texto", txt) }.toString()

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonObject.int(k: String): Int? = (this[k] as? JsonPrimitive)?.let { runCatching { it.int }.getOrNull() }
}
