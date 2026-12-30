package br.bojo.app.state

import br.bojo.app.pedals.PedalCatalog
import br.bojo.app.preset.Preset
import br.bojo.app.preset.PresetCodec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** O que o estado precisa do motor de áudio. Na tela é o AudioEngine; nos testes, um falso. */
interface EngineLink {
    val isRunning: Boolean
    fun paramIndex(type: String, key: String): Int
    fun chainBegin()
    fun chainAdd(type: String): Int
    fun chainParam(slot: Int, param: Int, value: Float)
    fun chainFlags(slot: Int, on: Boolean, persist: Boolean, freeze: Boolean)
    fun chainCommit(): Boolean
    fun setParam(slot: Int, param: Int, value: Float): Boolean
    fun setFlag(slot: Int, flag: Int, value: Boolean): Boolean

    companion object {
        const val FLAG_ON = 0
        const val FLAG_PERSIST = 1
        const val FLAG_FREEZE = 2
    }
}

/** Estado da tela: o preset (salvo) e os pedais congelados (nunca salvos). */
data class BoardState(val preset: Preset, val frozen: Set<String> = emptySet())

/**
 * Lugar único do estado do pedalboard. A tela e, na etapa 8, o editor no PC leem daqui
 * e mudam por aqui; cada mudança vai para o motor na hora e avisa para salvar.
 */
class BojoStore(private val engine: EngineLink, initial: Preset) {
    private val _state = MutableStateFlow(BoardState(initial))
    val state: StateFlow<BoardState> = _state.asStateFlow()

    /** Chamado a cada mudança que precisa ser salva. */
    var onChanged: (() -> Unit)? = null

    // Posição de cada pedal na cadeia do motor (-1 = tipo desconhecido, sem som).
    private var slots: Map<String, Int> = emptyMap()
    private val indexCache = HashMap<Pair<String, String>, Int>()

    val preset: Preset get() = _state.value.preset

    fun json(): String = PresetCodec.encode(preset)

    /** Chaves de knob que o motor não conhece (descrição em Kotlin diferente da do C++). */
    fun missingKeys(): List<String> = PedalCatalog.all.flatMap { spec ->
        spec.knobs.filter { index(spec.type, it.key) < 0 }.map { "${spec.type}.${it.key}" }
    }

    fun setKnob(pedalId: String, key: String, value: Float) {
        val p = preset.pedal(pedalId) ?: return
        val spec = PedalCatalog.byType(p.type)?.knob(key) ?: return
        val v = spec.clamp(value)
        update { it.copy(preset = it.preset.updatePedal(pedalId) { s -> s.copy(knobs = s.knobs + (key to v)) }) }
        val slot = slots[pedalId] ?: -1
        val idx = index(p.type, key)
        if (slot >= 0 && idx >= 0) engine.setParam(slot, idx, v)
        onChanged?.invoke()
    }

    fun toggleOn(pedalId: String) {
        val p = preset.pedal(pedalId) ?: return
        update { it.copy(preset = it.preset.updatePedal(pedalId) { s -> s.copy(on = !p.on) }) }
        slots[pedalId]?.takeIf { it >= 0 }?.let { engine.setFlag(it, EngineLink.FLAG_ON, !p.on) }
        onChanged?.invoke()
    }

    fun togglePersist(pedalId: String) {
        val p = preset.pedal(pedalId) ?: return
        update { it.copy(preset = it.preset.updatePedal(pedalId) { s -> s.copy(persist = !p.persist) }) }
        slots[pedalId]?.takeIf { it >= 0 }?.let { engine.setFlag(it, EngineLink.FLAG_PERSIST, !p.persist) }
        onChanged?.invoke()
    }

    /** Freeze não vai para o preset: ao abrir o app, nada começa congelado. */
    fun toggleFreeze(pedalId: String) {
        val p = preset.pedal(pedalId) ?: return
        if (PedalCatalog.byType(p.type)?.hasFreeze != true) return
        val now = pedalId !in _state.value.frozen
        update { it.copy(frozen = if (now) it.frozen + pedalId else it.frozen - pedalId) }
        slots[pedalId]?.takeIf { it >= 0 }?.let { engine.setFlag(it, EngineLink.FLAG_FREEZE, now) }
    }

    /** Troca o preset inteiro (abrir, importar, editor no PC). */
    fun load(p: Preset) {
        update { BoardState(p) }
        pushChain()
        onChanged?.invoke()
    }

    /**
     * Monta a cadeia no motor com tudo do estado atual. Chamar sempre que o áudio abre.
     * Devolve falso se o áudio ainda não está aberto.
     */
    fun pushChain(): Boolean {
        val st = _state.value
        engine.chainBegin()
        val map = HashMap<String, Int>()
        for (p in st.preset.pedals) {
            val spec = PedalCatalog.byType(p.type)
            val slot = if (spec != null) engine.chainAdd(p.type) else -1
            map[p.id] = slot
            if (slot < 0 || spec == null) continue
            for (k in spec.knobs) {
                val idx = index(p.type, k.key)
                if (idx >= 0) engine.chainParam(slot, idx, p.value(k))
            }
            engine.chainFlags(slot, p.on, p.persist, p.id in st.frozen)
        }
        slots = map
        return engine.chainCommit()
    }

    private fun index(type: String, key: String): Int =
        indexCache.getOrPut(type to key) { engine.paramIndex(type, key) }

    private inline fun update(f: (BoardState) -> BoardState) {
        _state.value = f(_state.value)
    }
}
