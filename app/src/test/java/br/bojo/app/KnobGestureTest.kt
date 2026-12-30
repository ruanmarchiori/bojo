package br.bojo.app

import br.bojo.app.pedals.KnobGesture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class KnobGestureTest {
    private val r = 100f

    /** Passa o dedo num arco de `from` a `to` graus (tela: 90° = embaixo), a `dist` do centro. */
    private fun arc(start: Float, from: Double, to: Double, dist: Float = 80f, steps: Int = 200): Float {
        var p = start
        for (i in 0 until steps) {
            val a0 = Math.toRadians(from + (to - from) * i / steps)
            val a1 = Math.toRadians(from + (to - from) * (i + 1) / steps)
            p = KnobGesture.step(
                p,
                (dist * cos(a0)).toFloat(), (dist * sin(a0)).toFloat(),
                (dist * cos(a1)).toFloat(), (dist * sin(a1)).toFloat(), r,
            )
        }
        return p
    }

    @Test
    fun `girar no sentido horario leva do minimo ao maximo, passando da metade`() {
        // Do início do curso (embaixo à esquerda, 135°) até o fim (embaixo à direita, 405°).
        assertEquals(1f, arc(0f, 135.0, 405.0), 1e-3f)
        // Só a segunda metade: do topo (270°) até o fim; é a parte que antes travava.
        assertEquals(1f, arc(0.5f, 270.0, 405.0), 1e-3f)
    }

    @Test
    fun `girar no sentido anti-horario diminui`() {
        assertEquals(0f, arc(1f, 405.0, 135.0), 1e-3f)
        assertEquals(0.5f, arc(1f, 405.0, 270.0), 1e-3f)
    }

    @Test
    fun `meia volta de 135 graus vale metade do curso`() {
        assertEquals(0.75f, arc(0.25f, 200.0, 335.0), 1e-3f)
    }

    @Test
    fun `nao passa dos limites`() {
        assertEquals(1f, arc(0.9f, 135.0, 405.0), 1e-6f)
        assertEquals(0f, arc(0.1f, 405.0, 135.0), 1e-6f)
    }

    @Test
    fun `perto do centro, arrastar para cima ou direita aumenta e para baixo diminui`() {
        val up = KnobGesture.step(0.5f, 0f, 10f, 0f, -10f, r)
        val right = KnobGesture.step(0.5f, -10f, 0f, 10f, 0f, r)
        val down = KnobGesture.step(0.5f, 0f, -10f, 0f, 10f, r)
        assertTrue("cima: $up", up > 0.5f)
        assertTrue("direita: $right", right > 0.5f)
        assertTrue("baixo: $down", down < 0.5f)
    }
}
