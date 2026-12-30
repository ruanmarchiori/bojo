package br.bojo.app.tuner

import kotlin.math.log2
import kotlin.math.roundToInt

/** Leitura do afinador: a nota mais perto e quantos cents acima (+) ou abaixo (−). */
data class Leitura(val nota: String, val oitava: Int, val cents: Float, val hz: Float)

object Afinador {
    private val nomes = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    /** null se não há nota (0 Hz = silêncio ou som sem nota clara). Lá = 440 Hz. */
    fun ler(hz: Float): Leitura? {
        if (hz <= 0f || hz.isNaN()) return null
        val semis = 12.0 * log2(hz / 440.0) + 69.0  // número MIDI com fração
        val n = semis.roundToInt()
        val cents = ((semis - n) * 100).toFloat()
        return Leitura(nomes[((n % 12) + 12) % 12], n / 12 - 1, cents, hz)
    }
}
