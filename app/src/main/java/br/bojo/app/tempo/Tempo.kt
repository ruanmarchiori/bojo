package br.bojo.app.tempo

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Tempo a partir do clock MIDI (24 pulsos por semínima) que a GP-180 manda pelo USB quando o
 * "Clock Out (USB)" está ligado. O tap da pedaleira muda o clock, e o clock muda o delay do app.
 *
 * Média de uma semínima inteira (24 pulsos): o USB entrega os pulsos com atraso irregular, e a
 * média apaga isso. Só avisa quando o tempo muda de verdade (mais de 0,5%).
 */
class ClockTempo(private val ppqn: Int = 24) {
    private val times = LongArray(ppqn + 1)
    private var count = 0
    private var last = 0L
    private var reported = 0f

    /** Um pulso de clock no instante `nanos`. Devolve o bpm novo, ou null se nada mudou. */
    fun tick(nanos: Long): Float? {
        if (count > 0 && nanos - last > GAP_NS) count = 0  // clock parou e voltou: recomeça a média
        last = nanos
        times[count % times.size] = nanos
        count++
        if (count < times.size) return null
        val newest = (count - 1) % times.size
        val oldest = count % times.size  // ppqn pulsos antes do mais novo
        val beat = times[newest] - times[oldest]
        if (beat <= 0) return null
        val bpm = (60e9 / beat).toFloat()
        if (bpm !in 20f..400f) return null
        val rounded = (bpm * 10f).roundToInt() / 10f
        if (reported > 0f && abs(rounded - reported) / reported < 0.005f) return null
        reported = rounded
        return rounded
    }

    /** Verdadeiro se chegou pulso no último meio segundo. */
    fun alive(nanos: Long): Boolean = count > 0 && nanos - last <= GAP_NS

    fun reset() {
        count = 0
        reported = 0f
    }

    companion object {
        const val GAP_NS = 500_000_000L
    }
}

/** Tap na tela: média dos últimos toques. Mais de 2 s sem tocar recomeça. */
class TapTempo {
    private val taps = ArrayDeque<Long>()

    /** Um toque em `nanos`. Devolve a semínima em ms a partir do 2º toque. */
    fun tap(nanos: Long): Float? {
        if (taps.isNotEmpty() && nanos - taps.last() > 2_000_000_000L) taps.clear()
        taps.addLast(nanos)
        while (taps.size > 5) taps.removeFirst()
        if (taps.size < 2) return null
        return ((taps.last() - taps.first()) / (taps.size - 1) / 1e6).toFloat()
    }
}

fun bpmToMs(bpm: Float): Float = 60_000f / bpm
fun msToBpm(ms: Float): Float = 60_000f / ms
