package br.bojo.app.pedals

import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Como o dedo gira o knob, como um knob físico: girar em volta do centro no sentido horário
 * aumenta, no anti-horário diminui, em qualquer ponto do curso. Perto do centro o ângulo fica
 * instável; ali vale arrastar para cima ou para a direita (aumenta) e para baixo ou esquerda (diminui).
 *
 * Coordenadas da tela (y para baixo), relativas ao centro do knob. `radius` é o raio do knob.
 */
object KnobGesture {
    /** Fração do raio abaixo da qual se usa o arraste em vez do giro. */
    const val INNER = 0.3f

    /** Nova posição (0 a 1) depois de o dedo ir de (x0, y0) para (x1, y1). */
    fun step(pos: Float, x0: Float, y0: Float, x1: Float, y1: Float, radius: Float): Float {
        val delta = if (hypot(x1, y1) > radius * INNER && hypot(x0, y0) > radius * INNER) {
            var d = Math.toDegrees(atan2(y1, x1).toDouble() - atan2(y0, x0).toDouble()).toFloat()
            if (d > 180f) d -= 360f
            if (d < -180f) d += 360f
            d / 270f  // o curso do knob é de 270°
        } else {
            ((x1 - x0) - (y1 - y0)) / (radius * 5f)
        }
        return (pos + delta).coerceIn(0f, 1f)
    }
}
