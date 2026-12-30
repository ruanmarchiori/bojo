package br.bojo.app

import br.bojo.app.tempo.ClockTempo
import br.bojo.app.tempo.TapTempo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TempoTest {
    /** Pulsos de clock a `bpm`, com atraso irregular de até `jitterMs` (como no USB). */
    private fun feed(c: ClockTempo, bpm: Double, beats: Int, start: Long = 0L, jitterMs: Double = 0.0): Pair<Float?, Long> {
        val step = 60e9 / bpm / 24
        var last: Float? = null
        var t = start
        val r = java.util.Random(3)
        for (i in 0 until beats * 24) {
            t = start + (i * step).toLong()
            val j = ((r.nextDouble() * 2 - 1) * jitterMs * 1e6).toLong()
            c.tick(t + j)?.let { last = it }
        }
        return last to t
    }

    @Test
    fun `clock a 120 bpm vira 120 bpm depois de uma seminima`() {
        val c = ClockTempo()
        val (bpm, _) = feed(c, 120.0, 2)
        assertEquals(120f, bpm!!, 0.05f)
    }

    @Test
    fun `atraso irregular do USB de 2 ms nao balanca o tempo`() {
        val c = ClockTempo()
        val (bpm, _) = feed(c, 93.0, 8, jitterMs = 2.0)
        assertEquals(93f, bpm!!, 0.8f)
    }

    @Test
    fun `tempo novo no tap da pedaleira chega em ate duas seminimas`() {
        val c = ClockTempo()
        val (_, t) = feed(c, 120.0, 4)
        val (bpm, _) = feed(c, 90.0, 2, start = t + (60e9 / 90 / 24).toLong())
        assertEquals(90f, bpm!!, 0.1f)
    }

    @Test
    fun `tempo parado nao repete aviso e clock parado e detectado`() {
        val c = ClockTempo()
        val (_, t) = feed(c, 100.0, 2)
        var again: Float? = null
        repeat(24) { i -> c.tick(t + ((i + 1) * 60e9 / 100 / 24).toLong())?.let { again = it } }
        assertNull(again)
        assertTrue(c.alive(t + 100_000_000L))
        assertFalse(c.alive(t + 2_000_000_000L))
    }

    @Test
    fun `tap tempo faz a media dos toques e recomeca depois de 2 s parado`() {
        val tap = TapTempo()
        assertNull(tap.tap(0))
        assertEquals(500f, tap.tap(500_000_000)!!, 0.01f)
        assertEquals(510f, tap.tap(1_020_000_000)!!, 0.01f)
        assertNull(tap.tap(5_000_000_000))  // pausa longa: primeiro toque de novo
        assertNotNull(tap.tap(5_400_000_000))
    }
}
