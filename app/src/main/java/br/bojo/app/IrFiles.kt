package br.bojo.app

/** Nome de arquivo seguro para a pasta de IRs: sem pastas, sem caracteres estranhos, terminando em .wav. */
internal fun safeWavName(raw: String): String {
    val base = raw.substringAfterLast('/').substringAfterLast('\\')
        .replace(Regex("[^\\p{L}\\p{N} ._()-]"), "_").trim().trimStart('.')
        .ifEmpty { "ir" }
        .take(80)
    return if (base.endsWith(".wav", ignoreCase = true)) base else "$base.wav"
}
