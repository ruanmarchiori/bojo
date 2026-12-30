package br.bojo.app.foot

/** Uma mensagem MIDI já lida. Canais de 1 a 16, como aparecem nos aparelhos. */
sealed interface MidiEvent {
    data class Cc(val canal: Int, val numero: Int, val valor: Int) : MidiEvent
    data class Pc(val canal: Int, val programa: Int) : MidiEvent
    /** Nota; velocidade 0 = soltar (Note Off também vira velocidade 0). */
    data class Note(val canal: Int, val nota: Int, val velocidade: Int) : MidiEvent
    data object Clock : MidiEvent
    data object Start : MidiEvent

    /** Texto curto para o monitor da tela. */
    fun descricao(): String = when (this) {
        is Cc -> "CC $numero = $valor · canal $canal"
        is Pc -> "Program Change $programa · canal $canal"
        is Note -> "Nota $nota ${if (velocidade > 0) "aperta" else "solta"} · canal $canal"
        Clock -> "Clock"
        Start -> "Start"
    }
}

/**
 * Lê bytes MIDI como chegam do USB ou do Bluetooth: mensagens partidas em pacotes, status repetido
 * (running status), clock no meio de outra mensagem e sysex (ignorado).
 */
class MidiParser {
    private var status = 0
    private val data = IntArray(2)
    private var count = 0
    private var inSysex = false

    fun feed(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset): List<MidiEvent> {
        val out = ArrayList<MidiEvent>(2)
        for (i in offset until offset + length) {
            val b = bytes[i].toInt() and 0xFF
            if (b >= 0xF8) {  // tempo real: pode vir no meio de qualquer coisa
                when (b) {
                    0xF8 -> out += MidiEvent.Clock
                    0xFA -> out += MidiEvent.Start
                }
                continue
            }
            if (b == 0xF0) { inSysex = true; status = 0; continue }
            if (b == 0xF7) { inSysex = false; continue }
            if (inSysex) continue
            if (b >= 0x80) {
                status = if (b < 0xF0) b else 0  // mensagens de sistema comuns: ignoradas
                count = 0
                continue
            }
            if (status == 0) continue
            data[count++] = b
            val type = status and 0xF0
            val ch = (status and 0x0F) + 1
            val need = if (type == 0xC0 || type == 0xD0) 1 else 2
            if (count < need) continue
            count = 0
            when (type) {
                0xB0 -> out += MidiEvent.Cc(ch, data[0], data[1])
                0xC0 -> out += MidiEvent.Pc(ch, data[0])
                0x90 -> out += MidiEvent.Note(ch, data[0], data[1])
                0x80 -> out += MidiEvent.Note(ch, data[0], 0)
            }
        }
        return out
    }
}
