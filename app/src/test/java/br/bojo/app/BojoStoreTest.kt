package br.bojo.app

import br.bojo.app.preset.PedalState
import br.bojo.app.preset.Preset
import br.bojo.app.preset.PresetCodec
import br.bojo.app.state.BojoStore
import br.bojo.app.state.EngineLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Motor falso: anota o que recebeu. Índices dos knobs iguais aos do C++ (HallPedal.h). */
private class FakeEngine(var running: Boolean = true) : EngineLink {
    val hallKeys = listOf("decay", "predelay", "mix", "tone", "mod", "size", "lowend", "mid")
    val log = mutableListOf<String>()
    override val isRunning get() = running
    override fun paramIndex(type: String, key: String) = if (type == "hall") hallKeys.indexOf(key) else -1
    private var n = 0
    override fun chainBegin() { log += "begin"; n = 0 }
    override fun chainAdd(type: String): Int {
        log += "add $type"
        return if (type == "hall" || type == "ir") n++ else -1
    }
    override fun chainParam(slot: Int, param: Int, value: Float) { log += "cp $slot $param $value" }
    override fun chainFlags(slot: Int, on: Boolean, persist: Boolean, freeze: Boolean) {
        log += "flags $slot $on $persist $freeze"
    }
    override fun chainCommit(): Boolean { log += "commit"; return running }
    override fun setParam(slot: Int, param: Int, value: Float): Boolean { log += "set $slot $param $value"; return true }
    override fun setFlag(slot: Int, flag: Int, value: Boolean): Boolean { log += "flag $slot $flag $value"; return true }
    var fileOk = true
    override fun chainFile(slot: Int, key: String, path: String): Boolean { log += "file $slot $key $path"; return fileOk }
}

class BojoStoreTest {
    private fun twoHalls() = Preset(
        pedals = listOf(
            PedalState("a", "hall", knobs = mapOf("decay" to 8f)),
            PedalState("b", "hall", on = false),
        ),
    )

    @Test
    fun `montar a cadeia manda todos os knobs e chaves de cada pedal`() {
        val e = FakeEngine()
        val s = BojoStore(e, twoHalls())
        assertTrue(s.pushChain())
        assertEquals("begin", e.log.first())
        assertEquals("commit", e.log.last())
        assertTrue(e.log.contains("cp 0 0 8.0"))      // decay salvo do pedal a
        assertTrue(e.log.contains("cp 1 0 4.0"))      // decay padrão do pedal b
        assertTrue(e.log.contains("flags 1 false true false"))
        assertEquals(2 * 8, e.log.count { it.startsWith("cp ") })
    }

    @Test
    fun `girar um knob muda o estado, vai para o motor e pede para salvar`() {
        val e = FakeEngine()
        val s = BojoStore(e, twoHalls())
        s.pushChain()
        var saves = 0
        s.onChanged = { saves++ }
        s.setKnob("b", "mix", 0.25f)
        assertEquals(0.25f, s.state.value.preset.pedal("b")!!.knobs["mix"]!!, 1e-6f)
        assertEquals("set 1 2 0.25", e.log.last())
        assertEquals(1, saves)
    }

    @Test
    fun `knob fora da faixa e limitado antes de ir para o motor`() {
        val e = FakeEngine()
        val s = BojoStore(e, twoHalls())
        s.pushChain()
        s.setKnob("a", "decay", 99f)
        assertEquals("set 0 0 20.0", e.log.last())
    }

    @Test
    fun `liga, Persist e Freeze vao para o pedal certo`() {
        val e = FakeEngine()
        val s = BojoStore(e, twoHalls())
        s.pushChain()
        s.toggleOn("b")
        assertEquals("flag 1 ${EngineLink.FLAG_ON} true", e.log.last())
        s.togglePersist("a")
        assertEquals("flag 0 ${EngineLink.FLAG_PERSIST} false", e.log.last())
        s.toggleFreeze("a")
        assertEquals("flag 0 ${EngineLink.FLAG_FREEZE} true", e.log.last())
        assertTrue("a" in s.state.value.frozen)
    }

    @Test
    fun `Freeze nao e salvo no preset`() {
        val s = BojoStore(FakeEngine(), twoHalls())
        s.toggleFreeze("a")
        assertFalse(s.json().contains("frozen"))
        assertEquals(twoHalls(), PresetCodec.decode(s.json()))
    }

    @Test
    fun `pedal de tipo desconhecido fica no preset mas nao entra no som`() {
        val e = FakeEngine()
        val p = Preset(pedals = listOf(PedalState("x", "pedal-do-futuro"), PedalState("h", "hall")))
        val s = BojoStore(e, p)
        s.pushChain()
        assertFalse(e.log.contains("add pedal-do-futuro"))
        s.setKnob("h", "mix", 0.1f)
        assertEquals("set 0 2 0.1", e.log.last())
        s.setKnob("x", "zap", 1f)  // sem descrição: ignorado
        assertEquals("set 0 2 0.1", e.log.last())
        assertEquals(2, PresetCodec.decode(s.json())!!.pedals.size)
    }

    @Test
    fun `mudancas antes do audio abrir valem quando a cadeia e montada`() {
        val e = FakeEngine(running = false)
        val s = BojoStore(e, twoHalls())
        assertFalse(s.pushChain())
        s.setKnob("a", "tone", 0.9f)
        e.running = true
        e.log.clear()
        assertTrue(s.pushChain())
        assertTrue(e.log.contains("cp 0 3 0.9"))
    }

    @Test
    fun `chaves de knob que o motor nao conhece sao apontadas`() {
        val e = object : EngineLink by FakeEngine() {
            override fun paramIndex(type: String, key: String) = if (key == "mid") -1 else 0
        }
        assertEquals(listOf("hall.mid"), BojoStore(e, twoHalls()).missingKeys())
    }

    @Test
    fun `IR Reverb recebe o caminho do arquivo antes de publicar a cadeia`() {
        val e = FakeEngine()
        val p = Preset(pedals = listOf(PedalState("ir-1", "ir", files = mapOf("ir" to "igreja.wav"))))
        val s = BojoStore(e, p, filePath = { if (it.isEmpty()) "" else "/irs/$it" })
        s.pushChain()
        val file = e.log.indexOf("file 0 ir /irs/igreja.wav")
        assertTrue(file >= 0)
        assertTrue(file < e.log.indexOf("commit"))
    }

    @Test
    fun `escolher outro IR salva no preset e remonta a cadeia`() {
        val e = FakeEngine()
        val s = BojoStore(e, Preset(pedals = listOf(PedalState("ir-1", "ir"))), filePath = { it })
        s.pushChain()
        var saves = 0
        s.onChanged = { saves++ }
        e.log.clear()
        s.setFile("ir-1", "ir", "sala.wav")
        assertEquals("sala.wav", s.preset.pedal("ir-1")!!.files["ir"])
        assertTrue(e.log.contains("file 0 ir sala.wav"))
        assertEquals(1, saves)
        s.setFile("ir-1", "ir", "")
        assertTrue(s.preset.pedal("ir-1")!!.files.isEmpty())
        assertTrue(e.log.contains("file 0 ir "))
    }

    @Test
    fun `arquivo que o motor recusa fica marcado, o embutido nunca`() {
        val e = FakeEngine().apply { fileOk = false }
        val s = BojoStore(e, Preset(pedals = listOf(PedalState("ir-1", "ir", files = mapOf("ir" to "ruim.wav")))))
        s.pushChain()
        assertEquals(setOf("ir-1"), s.state.value.badFiles)
        s.setFile("ir-1", "ir", "")
        assertTrue(s.state.value.badFiles.isEmpty())
    }

    @Test
    fun `abrir um preset antigo acrescenta os pedais novos desligados, sem mexer nos antigos`() {
        val e = FakeEngine()
        val s = BojoStore(e, twoHalls())
        s.load(twoHalls())
        val types = s.preset.pedals.map { it.type }
        assertEquals(listOf("hall", "hall"), types.take(2))
        assertEquals(8f, s.preset.pedal("a")!!.knobs["decay"])
        for (t in listOf("plate", "room", "shimmer", "cloud", "swell", "ir")) assertTrue(t in types)
        assertTrue(s.preset.pedals.drop(2).none { it.on })
        assertEquals(s.preset.pedals.size, s.preset.pedals.map { it.id }.toSet().size)
    }

    @Test
    fun `clock da GP-180 muda o Time so dos delays que seguem o clock`() {
        val e = FakeEngine()
        val p = Preset(
            pedals = listOf(
                PedalState("d1", "delay"),  // sync padrão = 1
                PedalState("d2", "delay", knobs = mapOf("sync" to 0f, "time" to 300f)),
                PedalState("h", "hall"),
            ),
        )
        val s = BojoStore(e, p)
        s.setClock(100f)
        assertEquals(600f, s.preset.pedal("d1")!!.knobs["time"]!!, 0.01f)
        assertEquals(300f, s.preset.pedal("d2")!!.knobs["time"]!!, 0.01f)
        assertEquals(100f, s.state.value.clockBpm)
        s.setClock(null)
        assertNull(s.state.value.clockBpm)
        assertEquals(600f, s.preset.pedal("d1")!!.knobs["time"]!!, 0.01f)  // fica no último tempo
    }

    @Test
    fun `clock muito lento fica no limite do knob`() {
        val s = BojoStore(FakeEngine(), Preset(pedals = listOf(PedalState("d1", "delay"))))
        s.setClock(25f)  // 2400 ms: acima do máximo de 2000 ms
        assertEquals(2000f, s.preset.pedal("d1")!!.knobs["time"]!!, 0.01f)
    }
}
