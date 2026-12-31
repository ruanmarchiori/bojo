package br.bojo.app

import br.bojo.app.preset.PedalState
import br.bojo.app.preset.Preset
import br.bojo.app.preset.PresetCodec
import br.bojo.app.preset.PresetLibrary
import br.bojo.app.state.BojoStore
import br.bojo.app.tuner.Afinador
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class Etapa5Test {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun board() = Preset(
        pedals = listOf(
            PedalState("hall-1", "hall", knobs = mapOf("decay" to 8f)),
            PedalState("plate-1", "plate", on = false),
        ),
    )

    private fun ready(p: Preset = board()): Pair<FakeEngine, BojoStore> {
        val e = FakeEngine()
        val s = BojoStore(e, p)
        s.pushChain()
        e.log.clear()
        return e to s
    }

    // ---- cadeia: pôr, tirar e mudar a ordem sem cortar a cauda ----

    @Test
    fun `adicionar pedal entra ligado na posicao pedida e os outros continuam tocando`() {
        val (e, s) = ready()
        s.addPedal("delay", 1)
        assertEquals(listOf("hall", "delay", "plate"), s.preset.pedals.map { it.type })
        assertTrue(s.preset.pedals[1].on)
        assertEquals(listOf("begin", "keep 0 hall", "add delay"), e.log.take(3))
        assertTrue(e.log.contains("keep 1 plate"))
        assertTrue(e.log.indexOf("commit") > e.log.indexOf("keep 1 plate"))
    }

    @Test
    fun `dois pedais do mesmo tipo tem ids diferentes`() {
        val (_, s) = ready()
        s.addPedal("delay", 2)
        s.addPedal("delay", 3)
        val ids = s.preset.pedals.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(2, s.preset.pedals.count { it.type == "delay" })
    }

    @Test
    fun `remover pedal tira do preset e das cenas, o resto e guardado`() {
        val (e, s) = ready()
        s.selectScene(1)
        s.removePedal("hall-1")
        assertEquals(listOf("plate-1"), s.preset.pedals.map { it.id })
        assertEquals(listOf("begin", "keep 1 plate", "commit"), e.log.take(3))
        val saved = PresetCodec.decode(s.json())!!
        assertTrue(saved.scenes.all { "hall-1" !in it.on && "hall-1" !in it.knobs })
    }

    @Test
    fun `mudar a ordem guarda cada pedal pelo lugar antigo`() {
        val (e, s) = ready()
        s.movePedal(0, 1)
        assertEquals(listOf("plate-1", "hall-1"), s.preset.pedals.map { it.id })
        assertEquals(listOf("begin", "keep 1 plate", "keep 0 hall", "commit"), e.log.take(4))
        // Os knobs seguem o pedal para o lugar novo.
        s.setKnob("hall-1", "mix", 0.3f)
        assertEquals("set 1 2 0.3", e.log.last())
    }

    @Test
    fun `depois de remontar, knobs e chaves dos pedais guardados sao mandados de novo`() {
        val (e, s) = ready()
        s.movePedal(0, 1)
        val after = e.log.drop(e.log.indexOf("commit"))
        assertTrue(after.contains("set 1 0 8.0"))        // decay do hall, agora no lugar 1
        assertTrue(after.contains("flag 0 0 false"))     // plate desligado, agora no lugar 0
    }

    @Test
    fun `sem audio aberto nada e guardado, a proxima montagem e toda nova`() {
        val e = FakeEngine(running = false)
        val s = BojoStore(e, board())
        s.pushChain()
        s.movePedal(0, 1)
        e.running = true
        e.log.clear()
        s.pushChain()
        assertFalse(e.log.any { it.startsWith("keep") })
        assertEquals(listOf("begin", "add plate"), e.log.take(2))
    }

    @Test
    fun `trocar o IR monta so aquele pedal de novo`() {
        val p = Preset(pedals = listOf(PedalState("hall-1", "hall"), PedalState("ir-1", "ir")))
        val (e, s) = ready(p)
        s.setFile("ir-1", "ir", "igreja.wav")
        assertEquals(listOf("begin", "keep 0 hall", "add ir"), e.log.take(3))
    }

    @Test
    fun `abrir outro preset com outros pedais monta tudo do zero`() {
        val (e, s) = ready()
        s.load(Preset(pedals = listOf(PedalState("hall-9", "hall"), PedalState("plate-9", "plate"))))
        assertFalse(e.log.any { it.startsWith("keep") })
    }

    @Test
    fun `mover para fora da lista nao faz nada`() {
        val (e, s) = ready()
        s.movePedal(0, 5)
        s.movePedal(-1, 0)
        assertEquals(listOf("hall-1", "plate-1"), s.preset.pedals.map { it.id })
        assertTrue(e.log.isEmpty())
    }

    // ---- cenas A–H ----

    @Test
    fun `cena vazia comeca como copia da atual e trocar de cena nao remonta a cadeia`() {
        val (e, s) = ready()
        s.selectScene(1)
        assertEquals(1, s.preset.scene)
        assertFalse(e.log.contains("begin"))
        assertEquals(8f, s.preset.pedal("hall-1")!!.knobs["decay"])
    }

    @Test
    fun `cada cena guarda seus pedais ligados e seus knobs`() {
        val (e, s) = ready()
        s.selectScene(1)              // B
        s.setKnob("hall-1", "decay", 12f)
        s.toggleOn("plate-1")
        e.log.clear()
        s.selectScene(0)              // volta para A
        assertEquals(8f, s.preset.pedal("hall-1")!!.knobs["decay"])
        assertFalse(s.preset.pedal("plate-1")!!.on)
        assertTrue(e.log.contains("set 0 0 8.0"))
        assertTrue(e.log.contains("flag 1 0 false"))
        assertFalse(e.log.contains("begin"))
        s.selectScene(1)
        assertEquals(12f, s.preset.pedal("hall-1")!!.knobs["decay"])
        assertTrue(s.preset.pedal("plate-1")!!.on)
    }

    @Test
    fun `cenas vao para o arquivo e voltam`() {
        val (_, s) = ready()
        s.selectScene(2)
        s.setKnob("hall-1", "mix", 0.9f)
        val back = PresetCodec.decode(s.json())!!
        assertEquals(2, back.scene)
        val c = back.scenes.first { it.name == "C" }
        assertEquals(0.9f, c.knobs["hall-1"]!!["mix"]!!, 1e-6f)
        assertNotNull(back.scenes.firstOrNull { it.name == "A" })
        assertEquals(setOf("A", "C"), s.sceneNames())
    }

    @Test
    fun `pedal posto depois fica como esta numa cena que nao o conhece`() {
        val (_, s) = ready()
        s.selectScene(1)
        s.addPedal("delay", 2)
        val id = s.preset.pedals[2].id
        s.setKnob(id, "repeats", 0.7f)
        s.selectScene(0)
        assertTrue(s.preset.pedal(id)!!.on)
        assertEquals(0.7f, s.preset.pedal(id)!!.knobs["repeats"]!!, 1e-6f)
    }

    @Test
    fun `preset antigo sem cenas abre na cena A`() {
        val old = """{"version":1,"name":"velho","pedals":[{"id":"hall-1","type":"hall"}]}"""
        val p = PresetCodec.decode(old)!!
        assertEquals(0, p.scene)
        assertNull(p.patch)
        assertEquals(Preset.CURRENT_VERSION, PresetCodec.decode(PresetCodec.encode(p))!!.version)
    }

    @Test
    fun `cena fora de A a H e ignorada`() {
        val (_, s) = ready()
        s.selectScene(8)
        s.selectScene(-1)
        assertEquals(0, s.preset.scene)
    }

    @Test
    fun `tap da barra muda o tempo de todos os delays e nada mais`() {
        val p = Preset(pedals = listOf(PedalState("h", "hall"), PedalState("d1", "delay"), PedalState("d2", "delay")))
        val (_, s) = ready(p)
        s.setTempoMs(450f)
        assertEquals(450f, s.preset.pedal("d1")!!.knobs["time"]!!, 0.01f)
        assertEquals(450f, s.preset.pedal("d2")!!.knobs["time"]!!, 0.01f)
        assertTrue(s.preset.pedal("h")!!.knobs.isEmpty())
        s.setTempoMs(5000f)
        assertEquals(2000f, s.preset.pedal("d1")!!.knobs["time"]!!, 0.01f)
    }

    // ---- afinador ----

    @Test
    fun `afinador da o nome da nota e os cents`() {
        val e = Afinador.ler(82.41f)!!
        assertEquals("E", e.nota)
        assertEquals(2, e.oitava)
        assertEquals(0f, e.cents, 1f)
        val a = Afinador.ler(445f)!!
        assertEquals("A", a.nota)
        assertEquals(20f, a.cents, 1f)
        val g = Afinador.ler(196f * 0.995f)!!
        assertEquals("G", g.nota)
        assertTrue(g.cents < -5f)
        assertEquals("C#", Afinador.ler(277.18f)!!.nota)
        assertNull(Afinador.ler(0f))
    }

    // ---- presets salvos ----

    @Test
    fun `biblioteca guarda, lista pelo patch e apaga presets`() {
        val lib = PresetLibrary(tmp.newFolder("presets"))
        val f1 = lib.newFile()
        lib.write(f1, Preset(name = "Louvor", patch = 7))
        val f2 = lib.newFile()
        assertTrue(f1 != f2)
        lib.write(f2, Preset(name = "Culto", patch = 3))
        val f3 = lib.newFile()
        lib.write(f3, Preset(name = "Ensaio"))      // sem patch: no fim
        assertEquals(listOf(f2, f1, f3), lib.files())
        assertEquals("Louvor", lib.read(f1)!!.name)
        lib.delete(f1)
        assertEquals(listOf(f2, f3), lib.files())
    }

    @Test
    fun `arquivo estragado na pasta de presets e ignorado`() {
        val dir = tmp.newFolder("presets")
        File(dir, "ruim.json").writeText("isto não é um preset")
        val lib = PresetLibrary(dir)
        lib.write("bom.json", Preset(name = "Bom"))
        assertEquals(listOf("bom.json"), lib.files())
    }

    @Test
    fun `o preset de antes (atual json) continua na lista`() {
        val dir = tmp.newFolder("presets")
        File(dir, "atual.json").writeText(PresetCodec.encode(Preset(name = "Meu som")))
        assertEquals(listOf("atual.json"), PresetLibrary(dir).files())
    }
}
