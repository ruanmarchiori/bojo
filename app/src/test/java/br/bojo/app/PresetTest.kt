package br.bojo.app

import br.bojo.app.pedals.Curve
import br.bojo.app.pedals.PedalCatalog
import br.bojo.app.pedals.Unidade
import br.bojo.app.preset.PedalState
import br.bojo.app.preset.Preset
import br.bojo.app.preset.PresetCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PresetTest {
    private val hall = PedalCatalog.hall

    @Test
    fun `salvar e abrir de volta devolve o mesmo preset`() {
        val p = Preset(
            name = "Culto",
            pedals = listOf(
                PedalState("hall-1", "hall", on = false, persist = false, knobs = mapOf("decay" to 8f, "mix" to 0.4f)),
            ),
        )
        assertEquals(p, PresetCodec.decode(PresetCodec.encode(p)))
    }

    @Test
    fun `o arquivo tem numero de versao e valores na unidade real`() {
        val text = PresetCodec.encode(
            Preset(pedals = listOf(PedalState("hall-1", "hall", knobs = mapOf("decay" to 4.5f, "predelay" to 120f)))),
        )
        assertTrue(text, text.contains("\"version\": ${Preset.CURRENT_VERSION}"))
        assertTrue(text, text.contains("\"decay\": 4.5"))
        assertTrue(text, text.contains("\"predelay\": 120.0"))
    }

    @Test
    fun `preset antigo sem um knob novo abre com o padrao do knob`() {
        val antigo = """{"version":1,"pedals":[{"id":"hall-1","type":"hall","knobs":{"decay":6.0}}]}"""
        val p = PresetCodec.decode(antigo)!!.pedal("hall-1")!!
        assertEquals(6f, p.value(hall.knob("decay")!!), 1e-6f)
        assertEquals(hall.knob("mid")!!.default, p.value(hall.knob("mid")!!), 1e-6f)
        assertTrue(p.on)
        assertTrue(p.persist)
    }

    @Test
    fun `campos e pedais de uma versao mais nova sao mantidos e nao quebram`() {
        val novo = """
            {"version":7,"name":"Futuro","algoNovo":123,
             "pedals":[{"id":"x-1","type":"pedal-do-futuro","knobs":{"zap":1.0}},
                       {"id":"hall-1","type":"hall","knobs":{"decay":3.0,"knobDoFuturo":0.7},"outro":true}]}
        """.trimIndent()
        val p = PresetCodec.decode(novo)
        assertNotNull(p)
        p!!
        assertEquals(2, p.pedals.size)
        assertEquals("pedal-do-futuro", p.pedals[0].type)
        // O knob desconhecido continua no preset: salvar de novo não apaga o que a versão nova gravou.
        val again = PresetCodec.decode(PresetCodec.encode(p))!!
        assertEquals(0.7f, again.pedal("hall-1")!!.knobs["knobDoFuturo"]!!, 1e-6f)
        assertEquals(1f, again.pedal("x-1")!!.knobs["zap"]!!, 1e-6f)
    }

    @Test
    fun `valor fora da faixa e limitado ao abrir`() {
        val p = PresetCodec.decode("""{"pedals":[{"id":"h","type":"hall","knobs":{"decay":999,"mix":-3}}]}""")!!
        val s = p.pedal("h")!!
        assertEquals(20f, s.value(hall.knob("decay")!!), 1e-6f)
        assertEquals(0f, s.value(hall.knob("mix")!!), 1e-6f)
    }

    @Test
    fun `arquivo invalido nao abre`() {
        assertNull(PresetCodec.decode("isso não é json"))
        assertNull(PresetCodec.decode("""{"pedals": 5}"""))
    }

    @Test
    fun `preset padrao tem o Hall ligado e o Delay desligado, na cena A`() {
        val p = PresetCodec.default()
        assertEquals(listOf("hall", "delay"), p.pedals.map { it.type })
        assertEquals(4f, p.pedals[0].value(hall.knob("decay")!!), 1e-6f)
        assertTrue(p.pedals[0].on)
        assertTrue(!p.pedals[1].on)
        assertEquals(0, p.scene)
    }

    @Test
    fun `knobs de todo pedal ida e volta entre posicao e valor`() {
        for (spec in PedalCatalog.all) {
            val keys = spec.knobs.map { it.key }
            assertEquals("chave repetida em ${spec.type}", keys.size, keys.toSet().size)
            for (k in spec.knobs) {
                assertTrue("${k.key}: padrão fora da faixa", k.default in k.min..k.max)
                if (k.unit == Unidade.CHOICE) continue  // em degraus: testado à parte
                for (pos in listOf(0f, 0.25f, 0.5f, 0.9f, 1f)) {
                    assertEquals("${spec.type}.${k.key} em $pos", pos, k.posOf(k.valueAt(pos)), 1e-4f)
                }
                assertEquals(k.min, k.valueAt(0f), 1e-4f)
                assertEquals(k.max, k.valueAt(1f), 1e-3f)
            }
        }
    }

    @Test
    fun `decay logaritmico deixa o meio do knob perto de 3 s`() {
        val d = hall.knob("decay")!!
        assertEquals(Curve.LOG, d.curve)
        assertEquals(3.16f, d.valueAt(0.5f), 0.05f)
        assertEquals("4,0 s", d.format(4f))
        assertEquals("12 s", d.format(12f))
        assertEquals("60 ms", hall.knob("predelay")!!.format(60f))
        assertEquals("40%", hall.knob("mix")!!.format(0.4f))
    }
}
