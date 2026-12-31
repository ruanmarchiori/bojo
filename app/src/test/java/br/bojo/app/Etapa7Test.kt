package br.bojo.app

import br.bojo.app.preset.PedalState
import br.bojo.app.preset.Preset
import br.bojo.app.state.BojoStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Etapa 7: trocar de preset no meio do culto sem cortar a cauda. */
class Etapa7Test {
    private fun ready(p: Preset): Pair<FakeEngine, BojoStore> {
        val e = FakeEngine()
        val s = BojoStore(e, p)
        s.pushChain()
        e.log.clear()
        return e to s
    }

    private val culto = Preset(
        name = "Culto",
        pedals = listOf(PedalState("hall-1", "hall", knobs = mapOf("decay" to 8f)), PedalState("delay-1", "delay")),
    )

    @Test
    fun `trocar de preset mantem a cauda dos pedais iguais e manda os knobs novos`() {
        val (e, s) = ready(culto)
        val louvor = Preset(
            name = "Louvor",
            pedals = listOf(PedalState("plate-1", "plate"), PedalState("hall-1", "hall", knobs = mapOf("decay" to 3f))),
        )
        s.load(louvor)
        assertEquals(listOf("begin", "add plate"), e.log.take(2))
        assertTrue(e.log.contains("keep 0 hall"))
        val after = e.log.drop(e.log.indexOf("commit"))
        assertTrue(after.contains("set 1 0 3.0"))  // decay novo no hall que continuou
        assertEquals("Louvor", s.preset.name)
    }

    @Test
    fun `mesmo id com outro tipo e montado de novo`() {
        val (e, s) = ready(culto)
        s.load(Preset(pedals = listOf(PedalState("hall-1", "plate"))))
        assertFalse(e.log.any { it.startsWith("keep") })
    }

    @Test
    fun `mesmo IR Reverb com outro arquivo e montado de novo, com o mesmo arquivo continua`() {
        val a = Preset(pedals = listOf(PedalState("ir-1", "ir", files = mapOf("ir" to "igreja.wav"))))
        val (e, s) = ready(a)
        s.load(Preset(pedals = listOf(PedalState("ir-1", "ir", files = mapOf("ir" to "sala.wav")))))
        assertFalse(e.log.any { it.startsWith("keep") })
        e.log.clear()
        s.load(Preset(pedals = listOf(PedalState("ir-1", "ir", files = mapOf("ir" to "sala.wav")))))
        assertTrue(e.log.contains("keep 0 ir"))
    }

    @Test
    fun `Freeze nao passa para o preset seguinte`() {
        val (e, s) = ready(culto)
        s.toggleFreeze("hall-1")
        e.log.clear()
        s.load(culto.copy(name = "Outro"))
        assertTrue(s.state.value.frozen.isEmpty())
        assertTrue(e.log.contains("flag 0 2 false"))
    }

    @Test
    fun `sem audio aberto, trocar de preset monta tudo novo quando o audio abrir`() {
        val e = FakeEngine(running = false)
        val s = BojoStore(e, culto)
        s.pushChain()
        s.load(culto.copy(name = "Outro"))
        e.running = true
        e.log.clear()
        s.pushChain()
        assertFalse(e.log.any { it.startsWith("keep") })
    }
}
