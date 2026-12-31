package br.bojo.app

/** Nome de arquivo seguro para a pasta de IRs: sem pastas, sem caracteres estranhos, terminando em .wav. */
internal fun safeWavName(raw: String): String {
    val base = raw.substringAfterLast('/').substringAfterLast('\\')
        .replace(Regex("[^\\p{L}\\p{N} ._()-]"), "_").trim().trimStart('.')
        .ifEmpty { "ir" }
        .take(80)
    return if (base.endsWith(".wav", ignoreCase = true)) base else "$base.wav"
}

/** Arquivo começa como WAV (RIFF....WAVE). */
fun isWav(head: ByteArray): Boolean =
    head.size >= 12 && String(head, 0, 4, Charsets.US_ASCII) == "RIFF" && String(head, 8, 4, Charsets.US_ASCII) == "WAVE"

/**
 * Guarda um IR vindo do editor no PC na pasta de IRs. Devolve o nome usado.
 * Recusa o que não é WAV e o que passa de 50 MB; nunca deixa arquivo pela metade.
 */
fun saveWav(dir: java.io.File, rawName: String, bytes: ByteArray): String {
    require(bytes.size <= 50 * 1024 * 1024) { "o arquivo passa de 50 MB" }
    require(isWav(bytes)) { "o arquivo não é um WAV" }
    val name = safeWavName(rawName)
    dir.mkdirs()
    val tmp = java.io.File(dir, "$name.tmp")
    tmp.writeBytes(bytes)
    val dest = java.io.File(dir, name)
    dest.delete()
    check(tmp.renameTo(dest)) { "não foi possível guardar o arquivo" }
    return name
}
