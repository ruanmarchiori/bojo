package br.bojo.app

import br.bojo.app.editor.ApkInfo
import br.bojo.app.editor.checarApk
import br.bojo.app.editor.pareceApk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Atualizar o app pelo editor no PC (conferência do APK) e a escala da tela no celular. */
class AtualizacaoTest {
    private val instalado = ApkInfo("br.bojo.app", 40, setOf("abc"))

    @Test
    fun `APK do Bojo, mesma chave e versao igual ou nova passa`() {
        assertNull(checarApk(ApkInfo("br.bojo.app", 41, setOf("abc")), instalado))
        assertNull(checarApk(ApkInfo("br.bojo.app", 40, setOf("abc")), instalado))
    }

    @Test
    fun `arquivo que nao abre como APK e recusado`() {
        assertNotNull(checarApk(null, instalado))
    }

    @Test
    fun `APK de outro app e recusado`() {
        assertTrue(checarApk(ApkInfo("com.outro", 50, setOf("abc")), instalado)!!.contains("não é do Bojo"))
    }

    @Test
    fun `APK com outra chave e recusado antes de apagar os presets`() {
        assertTrue(checarApk(ApkInfo("br.bojo.app", 50, setOf("xyz")), instalado)!!.contains("outra chave"))
    }

    @Test
    fun `sem assinatura legivel deixa o Android conferir`() {
        assertNull(checarApk(ApkInfo("br.bojo.app", 50, emptySet()), instalado))
    }

    @Test
    fun `versao mais antiga e recusada`() {
        assertTrue(checarApk(ApkInfo("br.bojo.app", 39, setOf("abc")), instalado)!!.contains("mais antiga"))
    }

    @Test
    fun `so aceita arquivo que comeca como zip`() {
        assertTrue(pareceApk(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0)))
        assertFalse(pareceApk("RIFF....WAVE".toByteArray()))
        assertFalse(pareceApk(ByteArray(2)))
    }

    @Test
    fun `tablet fica no tamanho original`() {
        assertEquals(1f, escalaDaTela(1280f, 752f), 0f)
        assertEquals(1f, escalaDaTela(1097f, 640f), 0f)
    }

    @Test
    fun `celular deitado encolhe para caber o desenho do tablet`() {
        val f = escalaDaTela(873f, 393f)
        assertTrue(f in 0.65f..0.75f)
        assertTrue(393f / f >= 530f)
    }

    @Test
    fun `celular muito pequeno nao encolhe demais`() {
        assertEquals(0.6f, escalaDaTela(560f, 300f), 0f)
    }
}
