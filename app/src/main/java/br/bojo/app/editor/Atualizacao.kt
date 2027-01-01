package br.bojo.app.editor

/** O que importa de um APK para atualizar por cima: pacote, versão e as chaves (SHA-256 do certificado). */
data class ApkInfo(val pkg: String, val versionCode: Long, val signers: Set<String>)

/** Maior APK aceito pelo editor. */
const val APK_MAX_BYTES = 150L * 1024 * 1024

/** Um APK é um zip: começa com "PK\u0003\u0004". */
fun pareceApk(head: ByteArray): Boolean =
    head.size >= 4 && head[0] == 0x50.toByte() && head[1] == 0x4B.toByte() && head[2] == 0x03.toByte() && head[3] == 0x04.toByte()

/**
 * Confere o APK novo antes de abrir o instalador do Android. Devolve o motivo da recusa, ou null se pode.
 * Chave diferente o Android só instalaria apagando o app (e os presets); por isso recusa aqui com uma
 * mensagem clara. Se a assinatura do arquivo não puder ser lida, o próprio Android confere na instalação.
 */
fun checarApk(novo: ApkInfo?, instalado: ApkInfo): String? = when {
    novo == null -> "Esse arquivo não é um APK que o Android consiga abrir."
    novo.pkg != instalado.pkg -> "Esse APK não é do Bojo."
    novo.signers.isNotEmpty() && instalado.signers.isNotEmpty() && novo.signers != instalado.signers ->
        "Esse APK foi assinado com outra chave: o Android só instalaria apagando o app e os presets."
    novo.versionCode < instalado.versionCode ->
        "Esse APK é de uma versão mais antiga (${novo.versionCode}) que a instalada (${instalado.versionCode})."
    else -> null
}
