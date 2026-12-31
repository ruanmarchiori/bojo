package br.bojo.app

import br.bojo.app.editor.EditorHost
import br.bojo.app.editor.EditorProtocol
import br.bojo.app.editor.EditorSession
import br.bojo.app.editor.Pairing
import br.bojo.app.editor.isLocalAddress
import br.bojo.app.preset.PedalState
import br.bojo.app.preset.Preset
import br.bojo.app.preset.PresetCodec
import br.bojo.app.state.BojoStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Etapa8Test {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `IR enviado do PC e guardado com nome seguro, o que nao e WAV e recusado`() {
        val dir = tmp.newFolder("irs")
        val wav = "RIFF\u0000\u0000\u0000\u0000WAVEfmt ".toByteArray(Charsets.US_ASCII) + ByteArray(32)
        val name = saveWav(dir, "../Igreja São Paulo.wav", wav)
        assertFalse(name.contains("/"))
        assertTrue(java.io.File(dir, name).exists())
        assertTrue(runCatching { saveWav(dir, "x.wav", "não é wav".toByteArray()) }.isFailure)
        assertEquals(1, dir.listFiles()!!.size)
    }

    // ---- pareamento ----

    @Test
    fun `codigo de 4 digitos e token depois do codigo certo`() {
        var now = 0L
        val p = Pairing(clock = { now })
        assertTrue(p.code.matches(Regex("\\d{4}")))
        assertNull(p.tryCode("errado"))
        val t = p.tryCode(p.code)
        assertNotNull(t)
        assertTrue(p.valid(t!!))
        assertFalse(p.valid("outro"))
        assertTrue(t.length >= 32)
    }

    @Test
    fun `cinco codigos errados bloqueiam por 30 s, ate o certo`() {
        var now = 0L
        val p = Pairing(clock = { now })
        val wrong = if (p.code == "0000") "1111" else "0000"
        repeat(5) { assertNull(p.tryCode(wrong)) }
        assertNull(p.tryCode(p.code))      // bloqueado
        now = 29_000
        assertNull(p.tryCode(p.code))
        now = 31_000
        assertNotNull(p.tryCode(p.code))   // passou o bloqueio
    }

    @Test
    fun `novo codigo derruba os tokens antigos`() {
        val p = Pairing(clock = { 0L })
        val t = p.tryCode(p.code)!!
        p.renew()
        assertFalse(p.valid(t))
    }

    @Test
    fun `so aceita enderecos da rede local`() {
        for (a in listOf("192.168.0.10", "10.0.0.5", "172.16.3.4", "172.31.255.1", "127.0.0.1", "169.254.1.1", "::1", "fe80::1", "fd12::3", "::ffff:192.168.1.2")) {
            assertTrue(a, isLocalAddress(a))
        }
        for (a in listOf("8.8.8.8", "172.32.0.1", "200.1.2.3", "2001:db8::1", "", "lixo")) {
            assertFalse(a, isLocalAddress(a))
        }
    }

    // ---- mensagens do editor ----

    private class Host(override val store: BojoStore) : EditorHost {
        val log = mutableListOf<String>()
        override fun stepPreset(delta: Int) { log += "preset $delta" }
        override fun openFile(file: String) { log += "open $file" }
        override fun saveAs(name: String) { log += "saveAs $name" }
        override fun import(p: Preset) { log += "import ${p.name}" }
        override fun tap() { log += "tap" }
        override fun deleteIr(name: String) { log += "deleteIr $name" }
    }

    private val json = Json { ignoreUnknownKeys = true }

    private fun session(): Pair<Host, EditorSession> {
        val s = BojoStore(
            FakeEngine(),
            Preset(name = "Culto", pedals = listOf(PedalState("hall-1", "hall"), PedalState("delay-1", "delay", on = false))),
        )
        s.pushChain()
        val h = Host(s)
        return h to EditorSession(h, Pairing(clock = { 0L }))
    }

    private fun obj(text: String) = json.parseToJsonElement(text).jsonObject
    private fun EditorSession.send(text: String): JsonObject? = handle(text)?.let { obj(it) }

    @Test
    fun `sem parear nada muda e a resposta e negado`() {
        val (h, e) = session()
        val r = e.send("""{"t":"knob","id":"hall-1","key":"mix","v":0.1}""")
        assertEquals("negado", r!!["t"]!!.jsonPrimitive.content)
        assertNull(h.store.preset.pedal("hall-1")!!.knobs["mix"])
        assertFalse(e.paired)
    }

    @Test
    fun `parear pelo codigo devolve o token e o catalogo de pedais`() {
        val (_, e) = session()
        val r = e.send("""{"t":"ola","codigo":"${e.pairing.code}"}""")!!
        assertEquals("ok", r["t"]!!.jsonPrimitive.content)
        assertTrue(r["token"]!!.jsonPrimitive.content.isNotEmpty())
        val pedais = r["catalogo"]!!.jsonArray
        assertTrue(pedais.any { it.jsonObject["type"]!!.jsonPrimitive.content == "shimmer" })
        val hall = pedais.first { it.jsonObject["type"]!!.jsonPrimitive.content == "hall" }.jsonObject
        assertEquals("#", hall["colorTop"]!!.jsonPrimitive.content.take(1))
        assertTrue(hall["knobs"]!!.jsonArray.any { it.jsonObject["key"]!!.jsonPrimitive.content == "decay" })
        assertTrue(e.paired)
    }

    @Test
    fun `reconectar com o token pareia sem o codigo`() {
        val (h, e) = session()
        val token = e.send("""{"t":"ola","codigo":"${e.pairing.code}"}""")!!["token"]!!.jsonPrimitive.content
        val e2 = EditorSession(h, e.pairing)
        assertEquals("ok", e2.send("""{"t":"ola","token":"$token"}""")!!["t"]!!.jsonPrimitive.content)
        val e3 = EditorSession(h, e.pairing)
        assertEquals("negado", e3.send("""{"t":"ola","token":"falso"}""")!!["t"]!!.jsonPrimitive.content)
    }

    private fun paired(): Pair<Host, EditorSession> {
        val (h, e) = session()
        e.send("""{"t":"ola","codigo":"${e.pairing.code}"}""")
        return h to e
    }

    @Test
    fun `knob, liga, cena, ordem e pedais mudam o pedalboard do tablet`() {
        val (h, e) = paired()
        val s = h.store
        e.send("""{"t":"knob","id":"hall-1","key":"mix","v":0.25}""")
        assertEquals(0.25f, s.preset.pedal("hall-1")!!.knobs["mix"]!!, 1e-6f)
        e.send("""{"t":"liga","id":"delay-1"}""")
        assertTrue(s.preset.pedal("delay-1")!!.on)
        e.send("""{"t":"cena","n":2}""")
        assertEquals(2, s.preset.scene)
        e.send("""{"t":"mover","de":0,"para":1}""")
        assertEquals(listOf("delay-1", "hall-1"), s.preset.pedals.map { it.id })
        e.send("""{"t":"por","type":"plate","em":0}""")
        assertEquals("plate", s.preset.pedals[0].type)
        e.send("""{"t":"tirar","id":"hall-1"}""")
        assertNull(s.preset.pedal("hall-1"))
        e.send("""{"t":"persist","id":"delay-1"}""")
        assertFalse(s.preset.pedal("delay-1")!!.persist)
        e.send("""{"t":"freeze","id":"delay-1"}""")
        assertTrue("delay-1" in s.state.value.frozen)
        e.send("""{"t":"nome","nome":"Ensaio"}""")
        assertEquals("Ensaio", s.preset.name)
        e.send("""{"t":"patch","patch":12}""")
        assertEquals(12, s.preset.patch)
    }

    @Test
    fun `preset, salvar como, tap, importar e IR vao para o app`() {
        val (h, e) = paired()
        e.send("""{"t":"preset","delta":1}""")
        e.send("""{"t":"abrir","arquivo":"preset-2.json"}""")
        e.send("""{"t":"salvarComo","nome":"Novo"}""")
        e.send("""{"t":"tap"}""")
        e.send("""{"t":"apagarIr","nome":"sala.wav"}""")
        val txt = PresetCodec.encode(Preset(name = "Do PC"))
        e.send("""{"t":"importar","json":${Json.encodeToString(kotlinx.serialization.serializer<String>(), txt)}}""")
        assertEquals(listOf("preset 1", "open preset-2.json", "saveAs Novo", "tap", "deleteIr sala.wav", "import Do PC"), h.log)
    }

    @Test
    fun `importar arquivo que nao e preset avisa e nao muda nada`() {
        val (h, e) = paired()
        val r = e.send("""{"t":"importar","json":"isto não é preset"}""")!!
        assertEquals("aviso", r["t"]!!.jsonPrimitive.content)
        assertTrue(h.log.isEmpty())
    }

    @Test
    fun `exportar devolve o preset aberto em JSON`() {
        val (_, e) = paired()
        val r = e.send("""{"t":"exportar"}""")!!
        assertEquals("exportar", r["t"]!!.jsonPrimitive.content)
        assertEquals("Culto", PresetCodec.decode(r["json"]!!.jsonPrimitive.content)!!.name)
    }

    @Test
    fun `mensagem estragada ou desconhecida e ignorada sem travar`() {
        val (_, e) = paired()
        assertNull(e.send("""{"t":"algoNovo"}"""))
        assertNull(e.send("nem é json"))
        assertNull(e.send("""{"t":"knob","id":"hall-1"}"""))  // falta o valor
    }

    @Test
    fun `estado manda o preset, cenas, congelados, presets e IRs`() {
        val (h, _) = paired()
        h.store.toggleFreeze("hall-1")
        val txt = EditorProtocol.state(
            h.store,
            presets = listOf(PresetItem("a.json", "Culto", 3)),
            irs = listOf("sala.wav"),
            atual = "a.json",
        )
        val o = obj(txt)
        assertEquals("estado", o["t"]!!.jsonPrimitive.content)
        assertEquals("Culto", o["preset"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals("hall-1", o["congelados"]!!.jsonArray[0].jsonPrimitive.content)
        assertEquals("A", o["cenas"]!!.jsonArray[0].jsonPrimitive.content)
        assertEquals("sala.wav", o["irs"]!!.jsonArray[0].jsonPrimitive.content)
        assertEquals(3, o["presets"]!!.jsonArray[0].jsonObject["patch"]!!.jsonPrimitive.content.toInt())
        assertEquals("a.json", o["atual"]!!.jsonPrimitive.content)
    }
}
