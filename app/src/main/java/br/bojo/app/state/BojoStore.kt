package br.bojo.app.state

import br.bojo.app.pedals.PedalCatalog
import br.bojo.app.preset.PedalState
import br.bojo.app.preset.Preset
import br.bojo.app.preset.PresetCodec
import br.bojo.app.preset.Scene
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** O que o estado precisa do motor de áudio. Na tela é o AudioEngine; nos testes, um falso. */
interface EngineLink {
    val isRunning: Boolean
    fun paramIndex(type: String, key: String): Int
    fun chainBegin()
    fun chainAdd(type: String): Int
    /** O mesmo pedal que está tocando no lugar `oldSlot` da última cadeia publicada (a cauda continua). */
    fun chainKeep(oldSlot: Int, type: String): Int
    fun chainParam(slot: Int, param: Int, value: Float)
    fun chainFlags(slot: Int, on: Boolean, persist: Boolean, freeze: Boolean)
    fun chainCommit(): Boolean
    fun setParam(slot: Int, param: Int, value: Float): Boolean
    fun setFlag(slot: Int, flag: Int, value: Boolean): Boolean
    /** Arquivo do pedal (caminho completo; vazio = o embutido). Falso se o arquivo não pôde ser usado. */
    fun chainFile(slot: Int, key: String, path: String): Boolean

    companion object {
        const val FLAG_ON = 0
        const val FLAG_PERSIST = 1
        const val FLAG_FREEZE = 2
    }
}

/**
 * Estado da tela: o preset (salvo), os pedais congelados (nunca salvos) e os pedais cujo arquivo
 * não pôde ser lido (estão usando o IR embutido).
 */
data class BoardState(
    val preset: Preset,
    val frozen: Set<String> = emptySet(),
    val badFiles: Set<String> = emptySet(),
    /** Tempo do clock MIDI da GP-180 (null = não está chegando clock). */
    val clockBpm: Float? = null,
)

/**
 * Lugar único do estado do pedalboard. A tela e, na etapa 8, o editor no PC leem daqui
 * e mudam por aqui; cada mudança vai para o motor na hora e avisa para salvar.
 */
class BojoStore(
    private val engine: EngineLink,
    initial: Preset,
    /** Nome do arquivo no preset → caminho completo no aparelho ("" = o embutido). */
    private val filePath: (String) -> String = { it },
) {
    private val _state = MutableStateFlow(BoardState(initial))
    val state: StateFlow<BoardState> = _state.asStateFlow()

    /** Chamado a cada mudança que precisa ser salva. */
    var onChanged: (() -> Unit)? = null

    // Posição de cada pedal na cadeia do motor (-1 = tipo desconhecido, sem som).
    private var slots: Map<String, Int> = emptyMap()
    // Pedais que estão tocando no motor agora (id → lugar e tipo). Vazio = a próxima montagem é toda nova.
    private var live: Map<String, Pair<Int, String>> = emptyMap()
    private val indexCache = HashMap<Pair<String, String>, Int>()

    val preset: Preset get() = _state.value.preset

    /** O preset para salvar, com a cena atual já guardada nele. */
    fun saved(): Preset = withScene(preset)

    fun json(): String = PresetCodec.encode(saved())

    fun setName(name: String) {
        val n = name.trim().take(40)
        if (n.isEmpty() || n == preset.name) return
        update { it.copy(preset = it.preset.copy(name = n)) }
        onChanged?.invoke()
    }

    /** Patch da GP-180 ligado a este preset (null = nenhum). */
    fun setPatch(patch: Int?) {
        val p = patch?.coerceIn(0, 999)
        if (p == preset.patch) return
        update { it.copy(preset = it.preset.copy(patch = p)) }
        onChanged?.invoke()
    }

    /** Letras das cenas que existem (a atual sempre existe). */
    fun sceneNames(): Set<String> =
        preset.scenes.map { it.name }.toSet() + Preset.SCENES[preset.scene.coerceIn(0, 7)].toString()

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

    /** Escolhe o arquivo do pedal (nome na pasta de IRs; vazio = o embutido) e remonta a cadeia. */
    fun setFile(pedalId: String, key: String, name: String) {
        val p = preset.pedal(pedalId) ?: return
        update {
            it.copy(
                preset = it.preset.updatePedal(pedalId) { s ->
                    s.copy(files = if (name.isEmpty()) s.files - key else s.files + (key to name))
                },
            )
        }
        if (PedalCatalog.byType(p.type)?.fileKey == key) {
            live = live - pedalId  // arquivo novo: esse pedal é montado de novo, os outros continuam
            pushChain(keep = true)
        }
        onChanged?.invoke()
    }

    /**
     * Clock da GP-180: o tempo novo vai para o Time de todo pedal que segue o clock (knob "sync" = 1).
     * null = o clock parou; os pedais ficam no último tempo.
     */
    fun setClock(bpm: Float?) {
        if (bpm != _state.value.clockBpm) update { it.copy(clockBpm = bpm) }
        if (bpm == null || bpm <= 0f) return
        for (p in preset.pedals) {
            val spec = PedalCatalog.byType(p.type) ?: continue
            val key = spec.tempoKey ?: continue
            val sync = spec.knob("sync")?.let { p.value(it) } ?: 0f
            if (sync < 0.5f) continue
            val knob = spec.knob(key) ?: continue
            val ms = knob.clamp(60_000f / bpm)
            val now = p.value(knob)
            if (kotlin.math.abs(ms - now) / now > 0.005f) setKnob(p.id, key, ms)
        }
    }

    /** Tap tempo: o tempo vai para o Time de todo pedal com tempo (o delay), limitado à faixa do knob. */
    fun setTempoMs(ms: Float) {
        for (p in preset.pedals) {
            val spec = PedalCatalog.byType(p.type) ?: continue
            val key = spec.tempoKey ?: continue
            spec.knob(key)?.let { setKnob(p.id, key, it.clamp(ms)) }
        }
    }

    /** Troca o preset inteiro (abrir, importar, editor no PC). Mantém o tempo do clock e as caudas dos pedais iguais. */
    fun load(p: Preset) {
        val old = preset
        val clock = _state.value.clockBpm
        update { BoardState(p.copy(scene = p.scene.coerceIn(0, 7)), clockBpm = clock) }
        // Pedal que existe nos dois presets (mesmo id, tipo e arquivo) continua o mesmo no motor:
        // a cauda do preset anterior segue soando, já com os knobs novos.
        live = live.filter { (id, at) ->
            val np = p.pedal(id)
            np != null && np.type == at.second && np.files == old.pedal(id)?.files
        }
        pushChain(keep = true)
        onChanged?.invoke()
    }

    // ---- cadeia: pôr, tirar e mudar a ordem ----

    /** Pedal novo, ligado e no padrão, na posição `at` da cadeia. Devolve o id. */
    fun addPedal(type: String, at: Int): String? {
        if (PedalCatalog.byType(type) == null) return null
        val id = PresetCodec.newId(preset, type)
        val pos = at.coerceIn(0, preset.pedals.size)
        val list = preset.pedals.toMutableList().apply { add(pos, PedalState(id = id, type = type)) }
        update { it.copy(preset = it.preset.copy(pedals = list)) }
        pushChain(keep = true)
        onChanged?.invoke()
        return id
    }

    fun removePedal(pedalId: String) {
        if (preset.pedal(pedalId) == null) return
        update {
            it.copy(
                preset = it.preset.copy(
                    pedals = it.preset.pedals.filter { p -> p.id != pedalId },
                    scenes = it.preset.scenes.map { sc -> sc.copy(on = sc.on - pedalId, knobs = sc.knobs - pedalId) },
                ),
                frozen = it.frozen - pedalId,
                badFiles = it.badFiles - pedalId,
            )
        }
        pushChain(keep = true)
        onChanged?.invoke()
    }

    /** Leva o pedal da posição `from` para a `to` (as outras andam). */
    fun movePedal(from: Int, to: Int) {
        val n = preset.pedals.size
        if (from !in 0 until n || to !in 0 until n || from == to) return
        val list = preset.pedals.toMutableList()
        list.add(to, list.removeAt(from))
        update { it.copy(preset = it.preset.copy(pedals = list)) }
        pushChain(keep = true)
        onChanged?.invoke()
    }

    // ---- cenas A–H ----

    /**
     * Vai para a cena `n` (0 = A). A atual fica guardada; uma cena vazia começa como cópia da atual.
     * Só manda ao motor o que muda (liga/desliga e knobs): a cadeia não é remontada e as caudas continuam.
     */
    fun selectScene(n: Int) {
        if (n !in 0..7 || n == preset.scene) return
        val saved = withScene(preset)
        val name = Preset.SCENES[n].toString()
        val target = saved.scenes.firstOrNull { it.name == name }
        val before = saved.pedals.associateBy { it.id }
        val pedals = if (target == null) saved.pedals else saved.pedals.map { p ->
            p.copy(on = target.on[p.id] ?: p.on, knobs = target.knobs[p.id] ?: p.knobs)
        }
        update { it.copy(preset = saved.copy(pedals = pedals, scene = n)) }
        for (p in pedals) {
            val old = before[p.id] ?: continue
            val slot = slots[p.id]?.takeIf { it >= 0 } ?: continue
            val spec = PedalCatalog.byType(p.type) ?: continue
            if (old.on != p.on) engine.setFlag(slot, EngineLink.FLAG_ON, p.on)
            for (k in spec.knobs) {
                val v = p.value(k)
                if (v != old.value(k)) index(p.type, k.key).takeIf { it >= 0 }?.let { engine.setParam(slot, it, v) }
            }
        }
        onChanged?.invoke()
    }

    /** Cena seguinte (+1) ou anterior (-1), só entre as cenas que existem, dando a volta. */
    fun stepScene(delta: Int) {
        val have = sceneNames().map { Preset.SCENES.indexOf(it[0]) }.sorted()
        if (have.size < 2) return
        val i = have.indexOf(preset.scene).coerceAtLeast(0)
        selectScene(have[((i + delta) % have.size + have.size) % have.size])
    }

    /** Freeze pelo pé: se algum está congelado, solta todos; senão congela os ligados que têm Freeze. */
    fun toggleFreezeAll() {
        val frozen = _state.value.frozen
        if (frozen.isNotEmpty()) {
            frozen.forEach { toggleFreeze(it) }
            return
        }
        preset.pedals.filter { it.on && PedalCatalog.byType(it.type)?.hasFreeze == true }.forEach { toggleFreeze(it.id) }
    }

    /** Liga/desliga o pedal na posição da cadeia (0 = o primeiro). */
    fun togglePosition(pos: Int) {
        preset.pedals.getOrNull(pos)?.let { toggleOn(it.id) }
    }

    /** O preset com a cena atual guardada na lista de cenas. */
    private fun withScene(p: Preset): Preset {
        val name = Preset.SCENES[p.scene.coerceIn(0, 7)].toString()
        val sc = Scene(name, on = p.pedals.associate { it.id to it.on }, knobs = p.pedals.associate { it.id to it.knobs })
        val others = p.scenes.filter { it.name != name }
        return p.copy(scenes = (others + sc).sortedBy { it.name })
    }

    /**
     * Monta a cadeia no motor com tudo do estado atual. Chamar sempre que o áudio abre (keep = falso:
     * tudo novo). Com keep, os pedais que já estão tocando continuam os mesmos, com a cauda.
     * Devolve falso se o áudio ainda não está aberto.
     */
    fun pushChain(keep: Boolean = false): Boolean {
        val st = _state.value
        val was = if (keep) live else emptyMap()
        engine.chainBegin()
        val map = HashMap<String, Int>()
        val kept = ArrayList<PedalState>()
        val bad = HashSet<String>()
        for (p in st.preset.pedals) {
            val spec = PedalCatalog.byType(p.type)
            val old = was[p.id]?.takeIf { it.second == p.type }
            if (spec != null && old != null) {
                map[p.id] = engine.chainKeep(old.first, p.type)
                kept += p
                if (p.id in st.badFiles) bad += p.id
                continue
            }
            val slot = if (spec != null) engine.chainAdd(p.type) else -1
            map[p.id] = slot
            if (slot < 0 || spec == null) continue
            for (k in spec.knobs) {
                val idx = index(p.type, k.key)
                if (idx >= 0) engine.chainParam(slot, idx, p.value(k))
            }
            spec.fileKey?.let { key ->
                val name = p.files[key].orEmpty()
                if (!engine.chainFile(slot, key, filePath(name)) && name.isNotEmpty()) bad += p.id
            }
            engine.chainFlags(slot, p.on, p.persist, p.id in st.frozen)
        }
        slots = map
        if (bad != st.badFiles) update { it.copy(badFiles = bad) }
        val ok = engine.chainCommit()
        live = if (!ok) emptyMap() else st.preset.pedals.mapNotNull { p ->
            map[p.id]?.takeIf { it >= 0 }?.let { p.id to (it to p.type) }
        }.toMap()
        // Mudanças que iam para a cadeia anterior podem não ter chegado: manda de novo aos guardados.
        if (ok) for (p in kept) {
            val slot = map[p.id] ?: continue
            val spec = PedalCatalog.byType(p.type) ?: continue
            for (k in spec.knobs) index(p.type, k.key).takeIf { it >= 0 }?.let { engine.setParam(slot, it, p.value(k)) }
            engine.setFlag(slot, EngineLink.FLAG_ON, p.on)
            engine.setFlag(slot, EngineLink.FLAG_PERSIST, p.persist)
            engine.setFlag(slot, EngineLink.FLAG_FREEZE, p.id in st.frozen)
        }
        return ok
    }

    private fun index(type: String, key: String): Int =
        indexCache.getOrPut(type to key) { engine.paramIndex(type, key) }

    private inline fun update(f: (BoardState) -> BoardState) {
        _state.value = f(_state.value)
    }
}
