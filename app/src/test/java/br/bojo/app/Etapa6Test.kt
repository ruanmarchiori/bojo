package br.bojo.app

import br.bojo.app.foot.Acao
import br.bojo.app.foot.BotaoPe
import br.bojo.app.foot.Disparo
import br.bojo.app.foot.FootController
import br.bojo.app.foot.MidiConfig
import br.bojo.app.foot.MidiEvent
import br.bojo.app.foot.MidiParser
import br.bojo.app.foot.PatchMidi
import br.bojo.app.preset.PedalState
import br.bojo.app.preset.Preset
import br.bojo.app.state.BojoStore
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Etapa6Test {
    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    // ---- leitura das mensagens MIDI ----

    @Test
    fun `le CC, Program Change e nota, com o canal`() {
        val p = MidiParser()
        val ev = p.feed(bytes(0xB0, 20, 127, 0xC2, 5, 0x91, 60, 100))
        assertEquals(
            listOf(MidiEvent.Cc(1, 20, 127), MidiEvent.Pc(3, 5), MidiEvent.Note(2, 60, 100)),
            ev,
        )
    }

    @Test
    fun `status repetido (running status) e clock no meio da mensagem`() {
        val p = MidiParser()
        // CC 20=127, depois só os dados de outro CC 21=0, com um pulso de clock no meio.
        val ev = p.feed(bytes(0xB0, 20, 0xF8, 127, 21, 0))
        // O clock chega antes de o CC terminar, e sai na ordem em que chegou.
        assertEquals(listOf(MidiEvent.Clock, MidiEvent.Cc(1, 20, 127), MidiEvent.Cc(1, 21, 0)), ev)
    }

    @Test
    fun `mensagem partida em dois pacotes`() {
        val p = MidiParser()
        assertTrue(p.feed(bytes(0xB0, 20)).isEmpty())
        assertEquals(listOf(MidiEvent.Cc(1, 20, 64)), p.feed(bytes(64)))
    }

    @Test
    fun `sysex e ignorado sem estragar o resto`() {
        val p = MidiParser()
        val ev = p.feed(bytes(0xF0, 0x00, 0x20, 0x33, 0xF7, 0xC0, 7, 0xFA))
        assertEquals(listOf(MidiEvent.Pc(1, 7), MidiEvent.Start), ev)
    }

    @Test
    fun `nota com velocidade zero e soltar`() {
        assertEquals(listOf(MidiEvent.Note(1, 60, 0)), MidiParser().feed(bytes(0x90, 60, 0)))
        assertEquals(listOf(MidiEvent.Note(1, 60, 0)), MidiParser().feed(bytes(0x80, 60, 90)))
    }

    // ---- botões do pé ----

    private val cc20 = Disparo("bt", Disparo.CC, 1, 20)
    private fun ctl(vararg b: BotaoPe) = FootController().apply { botoes = b.toList() }

    @Test
    fun `botao momentaneo (aperta 127, solta 0) faz a acao uma vez`() {
        val f = ctl(BotaoPe("A", cc20, Acao.CenaSeguinte))
        assertEquals(listOf(Acao.CenaSeguinte), f.onEvent("bt", MidiEvent.Cc(1, 20, 127), 0))
        assertTrue(f.onEvent("bt", MidiEvent.Cc(1, 20, 0), 150).isEmpty())
    }

    @Test
    fun `botao alternado (127 numa pisada, 0 na outra) faz a acao nas duas`() {
        val f = ctl(BotaoPe("A", cc20, Acao.CenaSeguinte))
        assertEquals(1, f.onEvent("bt", MidiEvent.Cc(1, 20, 127), 0).size)
        assertEquals(1, f.onEvent("bt", MidiEvent.Cc(1, 20, 0), 3000).size)
        assertEquals(1, f.onEvent("bt", MidiEvent.Cc(1, 20, 127), 6000).size)
    }

    @Test
    fun `segurar o botao faz a outra acao e soltar nao faz a de apertar`() {
        val f = ctl(BotaoPe("D", cc20, Acao.Freeze, segurar = Acao.PresetSeguinte))
        assertTrue(f.onEvent("bt", MidiEvent.Cc(1, 20, 127), 0).isEmpty())  // espera para saber se é segurar
        assertTrue(f.poll(300).isEmpty())
        assertEquals(listOf(Acao.PresetSeguinte), f.poll(700))
        assertTrue(f.poll(900).isEmpty())
        assertTrue(f.onEvent("bt", MidiEvent.Cc(1, 20, 0), 1500).isEmpty())
    }

    @Test
    fun `pisada curta num botao com segurar faz a acao de apertar ao soltar`() {
        val f = ctl(BotaoPe("D", cc20, Acao.Freeze, segurar = Acao.PresetSeguinte))
        f.onEvent("bt", MidiEvent.Cc(1, 20, 127), 0)
        assertEquals(listOf(Acao.Freeze), f.onEvent("bt", MidiEvent.Cc(1, 20, 0), 200))
        assertTrue(f.poll(1000).isEmpty())
    }

    @Test
    fun `mensagem de outro aparelho ou outro canal nao dispara`() {
        val f = ctl(BotaoPe("A", cc20, Acao.CenaSeguinte))
        assertTrue(f.onEvent("usb", MidiEvent.Cc(1, 20, 127), 0).isEmpty())
        assertTrue(f.onEvent("bt", MidiEvent.Cc(2, 20, 127), 0).isEmpty())
        assertTrue(f.onEvent("bt", MidiEvent.Cc(1, 21, 127), 0).isEmpty())
    }

    @Test
    fun `Program Change e nota tambem servem de botao`() {
        val f = ctl(
            BotaoPe("A", Disparo("bt", Disparo.PC, 1, 3), Acao.Cena(2)),
            BotaoPe("B", Disparo("bt", Disparo.NOTE, 1, 60), Acao.Tap),
        )
        assertEquals(listOf(Acao.Cena(2)), f.onEvent("bt", MidiEvent.Pc(1, 3), 0))
        assertEquals(listOf(Acao.Tap), f.onEvent("bt", MidiEvent.Note(1, 60, 90), 0))
        assertTrue(f.onEvent("bt", MidiEvent.Note(1, 60, 0), 100).isEmpty())
    }

    @Test
    fun `aprender MIDI liga o botao a proxima pisada`() {
        val f = ctl(BotaoPe("C", null, Acao.LigaDesliga(1)))
        f.aprender(0)
        assertTrue(f.onEvent("bt", MidiEvent.Clock, 0).isEmpty())          // clock não conta
        assertTrue(f.onEvent("bt", MidiEvent.Cc(1, 64, 127), 10).isEmpty()) // aprendeu, não executa
        assertEquals(Disparo("bt", Disparo.CC, 1, 64), f.botoes[0].disparo)
        assertNull(f.aprendendo)
        assertEquals(listOf(Acao.LigaDesliga(1)), f.onEvent("bt", MidiEvent.Cc(1, 64, 127), 5000))
    }

    @Test
    fun `aprender o mesmo disparo tira ele do botao antigo`() {
        val f = ctl(BotaoPe("A", cc20, Acao.CenaSeguinte), BotaoPe("B", null, Acao.CenaAnterior))
        f.aprender(1)
        f.onEvent("bt", MidiEvent.Cc(1, 20, 127), 0)
        assertNull(f.botoes[0].disparo)
        assertEquals(cc20, f.botoes[1].disparo)
    }

    // ---- configuração salva ----

    @Test
    fun `configuracao de MIDI vai para JSON e volta, e a padrao tem os 4 botoes do projeto`() {
        val c = MidiConfig.padrao()
        assertEquals(listOf("A", "B", "C", "D"), c.botoes.map { it.nome })
        assertEquals(Acao.CenaAnterior, c.botoes[0].apertar)
        assertEquals(Acao.CenaSeguinte, c.botoes[1].apertar)
        assertEquals(Acao.PresetSeguinte, c.botoes[3].segurar)
        val c2 = c.copy(botoes = c.botoes.mapIndexed { i, b -> if (i == 2) b.copy(disparo = cc20) else b })
        assertEquals(c2, MidiConfig.decode(MidiConfig.encode(c2)))
        assertEquals(MidiConfig.padrao(), MidiConfig.decode("lixo"))
    }

    // ---- patch da GP-180 ----

    @Test
    fun `mensagem de troca de patch por Program Change ou por CC`() {
        val pc = MidiConfig.padrao().copy(patchModo = MidiConfig.PATCH_PC, patchCanal = 1, patchDe1 = true)
        assertArrayEquals(bytes(0xC0, 11), PatchMidi.mensagem(pc, 12))
        val cc = pc.copy(patchModo = MidiConfig.PATCH_CC, patchCc = 0, patchDe1 = false, patchCanal = 2)
        assertArrayEquals(bytes(0xB1, 0, 12), PatchMidi.mensagem(cc, 12))
        assertNull(PatchMidi.mensagem(pc.copy(patchModo = MidiConfig.PATCH_OFF), 12))
        assertNull(PatchMidi.mensagem(pc, 0))  // começa em 1: o 0 não existe
    }

    @Test
    fun `patch que chega da GP-180 vira o numero do preset`() {
        val pc = MidiConfig.padrao().copy(patchModo = MidiConfig.PATCH_PC, patchCanal = 1, patchDe1 = true)
        assertEquals(12, PatchMidi.lerPatch(pc, MidiEvent.Pc(1, 11)))
        assertNull(PatchMidi.lerPatch(pc, MidiEvent.Pc(2, 11)))
        val cc = pc.copy(patchModo = MidiConfig.PATCH_CC, patchCc = 0, patchDe1 = false)
        assertEquals(5, PatchMidi.lerPatch(cc, MidiEvent.Cc(1, 0, 5)))
        assertNull(PatchMidi.lerPatch(cc, MidiEvent.Cc(1, 7, 5)))
    }

    // ---- ações no pedalboard ----

    private fun store(): BojoStore {
        val s = BojoStore(
            FakeEngine(),
            Preset(
                pedals = listOf(
                    PedalState("hall-1", "hall"),
                    PedalState("delay-1", "delay", on = false),
                    PedalState("ir-1", "ir"),
                ),
            ),
        )
        s.pushChain()
        return s
    }

    @Test
    fun `cena seguinte e anterior andam so pelas cenas que existem, dando a volta`() {
        val s = store()
        s.stepScene(1)
        assertEquals(0, s.preset.scene)  // só existe a A
        s.selectScene(2)                  // cria C
        s.selectScene(5)                  // cria F
        s.selectScene(0)
        s.stepScene(1); assertEquals(2, s.preset.scene)
        s.stepScene(1); assertEquals(5, s.preset.scene)
        s.stepScene(1); assertEquals(0, s.preset.scene)
        s.stepScene(-1); assertEquals(5, s.preset.scene)
    }

    @Test
    fun `Freeze pelo pe congela os pedais ligados que tem Freeze, e solta todos na proxima`() {
        val s = store()
        s.toggleFreezeAll()
        assertEquals(setOf("hall-1"), s.state.value.frozen)  // delay desligado, IR sem Freeze
        s.toggleFreezeAll()
        assertTrue(s.state.value.frozen.isEmpty())
    }

    @Test
    fun `liga e desliga pela posicao na cadeia, fora da cadeia nao faz nada`() {
        val s = store()
        s.togglePosition(1)
        assertTrue(s.preset.pedal("delay-1")!!.on)
        s.togglePosition(9)
        s.togglePosition(-1)
        assertFalse(s.preset.pedals.isEmpty())
    }
}
