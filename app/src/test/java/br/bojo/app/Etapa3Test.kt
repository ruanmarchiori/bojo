package br.bojo.app

import br.bojo.app.pedals.PedalCatalog
import br.bojo.app.pedals.Unidade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Confere o Kotlin com o C++: as chaves, faixas e padrões dos knobs do PedalCatalog têm de ser
 * iguais às tabelas ParamInfo dos pedais em C++. Se alguém mudar um lado e esquecer o outro,
 * o APK não sai.
 */
class Etapa3Test {
    private data class Param(val key: String, val min: Float, val max: Float, val def: Float)

    /** Lê as tabelas kParams e o tipo de cada pedal em app/src/main/cpp/pedals/. */
    private fun cppPedals(): Map<String, List<Param>> {
        val dir = listOf(File("src/main/cpp/pedals"), File("app/src/main/cpp/pedals")).first { it.isDirectory }
        val out = HashMap<String, List<Param>>()
        val num = "(-?[0-9.]+)f?"
        val row = Regex("""\{"(\w+)",\s*$num,\s*$num,\s*$num\}""")
        for (f in dir.listFiles { x -> x.name.endsWith(".h") }!!) {
            for (chunk in f.readText().split(Regex("""\nclass """)).drop(1)) {
                val table = Regex("""kParams\[[^\]]*\]\s*=\s*\{(.*?)\n\s*\};""", RegexOption.DOT_MATCHES_ALL)
                    .find(chunk)?.groupValues?.get(1) ?: continue
                val type = Regex("""FdnPedal\("(\w+)"""").find(chunk)?.groupValues?.get(1)
                    ?: Regex("""type\(\) const override \{ return "(\w+)"""").find(chunk)?.groupValues?.get(1)
                    ?: continue
                out[type] = row.findAll(table).map { m ->
                    val (k, a, b, c) = m.destructured
                    Param(k, a.toFloat(), b.toFloat(), c.toFloat())
                }.toList()
            }
        }
        return out
    }

    @Test
    fun `knobs do Kotlin iguais aos do C++ em todo pedal`() {
        val cpp = cppPedals()
        assertEquals(PedalCatalog.all.map { it.type }.toSet(), cpp.keys)
        for (spec in PedalCatalog.all) {
            val c = cpp[spec.type]!!
            assertEquals("chaves de ${spec.type}", c.map { it.key }.toSet(), spec.knobs.map { it.key }.toSet())
            for (k in spec.knobs) {
                val p = c.first { it.key == k.key }
                assertEquals("${spec.type}.${k.key} min", p.min, k.min, 1e-5f)
                assertEquals("${spec.type}.${k.key} max", p.max, k.max, 1e-5f)
                assertEquals("${spec.type}.${k.key} padrão", p.def, k.default, 1e-5f)
            }
        }
    }

    @Test
    fun `knobs de escolha andam em degraus e mostram o nome da opcao`() {
        val shift1 = PedalCatalog.shimmer.knob("shift1")!!
        assertEquals(Unidade.CHOICE, shift1.unit)
        assertEquals(3, shift1.choices.size)
        assertEquals(1f, shift1.valueAt(0.4f))
        assertEquals(2f, shift1.valueAt(0.9f))
        assertEquals("+7", shift1.format(1f))
        assertEquals("−12", shift1.format(2.3f))
        val mode = PedalCatalog.shimmer.knob("mode")!!
        assertEquals("Cascata", mode.format(0f))
        assertEquals("Simples", mode.format(1f))
        for (spec in PedalCatalog.all) for (k in spec.knobs.filter { it.unit == Unidade.CHOICE }) {
            assertEquals("${spec.type}.${k.key}: uma opção por valor", (k.max - k.min).toInt() + 1, k.choices.size)
        }
    }

    @Test
    fun `IR Reverb sem Freeze e com arquivo, frequencias em Hz e kHz`() {
        val ir = PedalCatalog.ir
        assertEquals(false, ir.hasFreeze)
        assertEquals("ir", ir.fileKey)
        assertEquals("12,0 kHz", ir.knob("highcut")!!.format(12000f))
        assertEquals("100 Hz", ir.knob("lowcut")!!.format(100f))
        assertTrue(PedalCatalog.all.filter { it.type != "ir" }.all { it.hasFreeze && it.fileKey == null })
    }

    @Test
    fun `nome de IR importado fica seguro`() {
        assertEquals("igreja.wav", safeWavName("igreja.wav"))
        assertEquals("sala.wav", safeWavName("../../sala"))
        assertEquals("a_b.wav", safeWavName("a*b.WAV".replace("WAV", "wav")))
        assertEquals("Catedral Sé.wav", safeWavName("Catedral Sé.wav"))
        assertEquals("ir.wav", safeWavName("..."))
        assertNotNull(safeWavName("x".repeat(300)).takeIf { it.length <= 84 })
    }
}
