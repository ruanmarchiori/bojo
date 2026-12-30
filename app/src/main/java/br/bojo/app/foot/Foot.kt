package br.bojo.app.foot

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** O que uma pisada faz no app. */
@Serializable
sealed interface Acao {
    @Serializable @SerialName("nada") data object Nada : Acao
    @Serializable @SerialName("cena_anterior") data object CenaAnterior : Acao
    @Serializable @SerialName("cena_seguinte") data object CenaSeguinte : Acao
    /** Cena pelo número: 0 = A ... 7 = H. */
    @Serializable @SerialName("cena") data class Cena(val n: Int) : Acao
    @Serializable @SerialName("preset_anterior") data object PresetAnterior : Acao
    @Serializable @SerialName("preset_seguinte") data object PresetSeguinte : Acao
    /** Liga/desliga o pedal na posição da cadeia (0 = o primeiro). */
    @Serializable @SerialName("liga_desliga") data class LigaDesliga(val posicao: Int) : Acao
    /** Congela os pedais ligados que têm Freeze; na próxima, solta todos. */
    @Serializable @SerialName("freeze") data object Freeze : Acao
    @Serializable @SerialName("tap") data object Tap : Acao
}

/** Qual mensagem dispara um botão: de qual aparelho ("usb" = GP-180, "bt" = Chocolate), tipo, canal e número. */
@Serializable
data class Disparo(val fonte: String, val tipo: String, val canal: Int, val numero: Int) {
    fun descricao(): String {
        val t = when (tipo) { CC -> "CC $numero"; PC -> "Program Change $numero"; else -> "Nota $numero" }
        return "$t · canal $canal · " + if (fonte == "bt") "Bluetooth" else "USB"
    }

    companion object {
        const val CC = "cc"
        const val PC = "pc"
        const val NOTE = "note"
    }
}

/** Um botão do pé: a mensagem que o dispara, o que faz ao apertar e, se houver, ao segurar. */
@Serializable
data class BotaoPe(val nome: String, val disparo: Disparo? = null, val apertar: Acao = Acao.Nada, val segurar: Acao? = null)

/** Configuração de MIDI (vale para todos os presets). */
@Serializable
data class MidiConfig(
    val botoes: List<BotaoPe> = emptyList(),
    /** Como o app manda (e entende) a troca de patch da GP-180: "pc", "cc" ou "off". */
    val patchModo: String = PATCH_PC,
    val patchCanal: Int = 1,
    /** Número do CC quando a troca é por CC. */
    val patchCc: Int = 0,
    /** Verdadeiro: o patch 1 da tela é o valor 0 na mensagem. */
    val patchDe1: Boolean = true,
    /** Trocar de patch na GP-180 abre o preset ligado a ele. */
    val seguirGp: Boolean = true,
    /** Endereço Bluetooth do Chocolate, para reconectar sozinho. */
    val chocolate: String? = null,
    val chocolateNome: String? = null,
) {
    companion object {
        const val PATCH_PC = "pc"
        const val PATCH_CC = "cc"
        const val PATCH_OFF = "off"

        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }

        /** O mapa inicial do projeto: A cena anterior, B próxima, C liga/desliga o 2º pedal, D Freeze (segurar: próximo preset). */
        fun padrao() = MidiConfig(
            botoes = listOf(
                BotaoPe("A", apertar = Acao.CenaAnterior),
                BotaoPe("B", apertar = Acao.CenaSeguinte),
                BotaoPe("C", apertar = Acao.LigaDesliga(1)),
                BotaoPe("D", apertar = Acao.Freeze, segurar = Acao.PresetSeguinte),
            ),
        )

        fun encode(c: MidiConfig): String = json.encodeToString(serializer(), c)
        fun decode(text: String): MidiConfig = runCatching { json.decodeFromString(serializer(), text) }.getOrElse { padrao() }
    }
}

/** Mensagens de troca de patch da GP-180. */
object PatchMidi {
    /** A mensagem que manda a GP-180 para o patch, ou null (desligado ou número fora da faixa). */
    fun mensagem(c: MidiConfig, patch: Int): ByteArray? {
        val v = patch - if (c.patchDe1) 1 else 0
        if (v !in 0..127) return null
        val ch = (c.patchCanal - 1).coerceIn(0, 15)
        return when (c.patchModo) {
            MidiConfig.PATCH_PC -> byteArrayOf((0xC0 or ch).toByte(), v.toByte())
            MidiConfig.PATCH_CC -> byteArrayOf((0xB0 or ch).toByte(), c.patchCc.coerceIn(0, 127).toByte(), v.toByte())
            else -> null
        }
    }

    /** O patch que a GP-180 avisou, ou null se a mensagem não é de troca de patch. */
    fun lerPatch(c: MidiConfig, e: MidiEvent): Int? {
        val add = if (c.patchDe1) 1 else 0
        return when {
            c.patchModo == MidiConfig.PATCH_PC && e is MidiEvent.Pc && e.canal == c.patchCanal -> e.programa + add
            c.patchModo == MidiConfig.PATCH_CC && e is MidiEvent.Cc && e.canal == c.patchCanal && e.numero == c.patchCc -> e.valor + add
            else -> null
        }
    }
}

/**
 * Transforma mensagens MIDI em ações, pelos botões configurados. Entende os dois jeitos de um
 * footswitch mandar CC: momentâneo (127 ao apertar, 0 ao soltar) e alternado (127 numa pisada,
 * 0 na outra). Um botão com ação de segurar espera soltar (ou 0,6 s) para decidir.
 */
class FootController {
    var botoes: List<BotaoPe> = emptyList()
        set(v) { field = v; estados.clear() }

    /** Índice do botão esperando a próxima pisada para aprender, ou null. */
    var aprendendo: Int? = null
        private set

    /** Chamado quando um botão aprende um disparo (para salvar). */
    var onAprendeu: (() -> Unit)? = null

    private class Estado(var baixo: Boolean = false, var desde: Long = 0, var segurou: Boolean = false)
    private val estados = HashMap<Int, Estado>()

    fun aprender(i: Int?) {
        aprendendo = i?.takeIf { it in botoes.indices }
    }

    /** Uma mensagem de `fonte` no instante `agora` (ms). Devolve as ações a fazer. */
    fun onEvent(fonte: String, e: MidiEvent, agora: Long): List<Acao> {
        val (tipo, canal, numero, valor) = when (e) {
            is MidiEvent.Cc -> Quad(Disparo.CC, e.canal, e.numero, e.valor)
            is MidiEvent.Pc -> Quad(Disparo.PC, e.canal, e.programa, 127)
            is MidiEvent.Note -> Quad(Disparo.NOTE, e.canal, e.nota, e.velocidade)
            else -> return emptyList()
        }
        val d = Disparo(fonte, tipo, canal, numero)
        aprendendo?.let { i ->
            if (valor == 0) return emptyList()  // aprende na pisada, não ao soltar
            botoes = botoes.mapIndexed { k, b ->
                when {
                    k == i -> b.copy(disparo = d)
                    b.disparo == d -> b.copy(disparo = null)
                    else -> b
                }
            }
            aprendendo = null
            if (tipo != Disparo.PC) estados[i] = Estado(true, agora)  // o 0 de soltar não dispara
            onAprendeu?.invoke()
            return emptyList()
        }
        val out = ArrayList<Acao>(1)
        botoes.forEachIndexed { i, b ->
            if (b.disparo != d) return@forEachIndexed
            if (tipo == Disparo.PC) { out += b.apertar; return@forEachIndexed }
            val s = estados.getOrPut(i) { Estado() }
            if (valor > 0) {
                if (s.baixo && agora - s.desde < SOLTAR_MS) return@forEachIndexed  // repetição da mesma pisada
                s.baixo = true
                s.desde = agora
                s.segurou = false
                if (b.segurar == null) out += b.apertar
            } else {
                val soltou = s.baixo && (s.segurou || agora - s.desde < SOLTAR_MS)
                val tinhaSegurar = b.segurar != null
                val segurou = s.segurou
                s.baixo = false
                if (!soltou) out += b.apertar                   // modo alternado: o 0 é outra pisada
                else if (tinhaSegurar && !segurou) out += b.apertar  // pisada curta num botão com segurar
            }
        }
        return out.filter { it != Acao.Nada }
    }

    /** Chamar umas 20 vezes por segundo: dispara a ação de segurar. */
    fun poll(agora: Long): List<Acao> {
        val out = ArrayList<Acao>(1)
        botoes.forEachIndexed { i, b ->
            val h = b.segurar ?: return@forEachIndexed
            val s = estados[i] ?: return@forEachIndexed
            if (s.baixo && !s.segurou && agora - s.desde >= SEGURAR_MS) {
                s.segurou = true
                out += h
            }
        }
        return out.filter { it != Acao.Nada }
    }

    private data class Quad(val a: String, val b: Int, val c: Int, val d: Int)

    companion object {
        const val SEGURAR_MS = 600L
        /** Um 0 até 1 s depois do 127 é soltar o botão; depois disso, é outra pisada (modo alternado). */
        const val SOLTAR_MS = 1000L
    }
}
