package br.bojo.app

/** Tamanho que o desenho do tablet precisa para caber inteiro (rack, pedais, cadeia e barra). */
private const val ALTURA_DESENHO = 560f
private const val LARGURA_DESENHO = 1180f

/**
 * Quanto encolher a tela. No tablet (600 dp de altura ou mais) fica 1: nada muda. Num celular deitado,
 * encolhe tudo por igual para o desenho do tablet caber, sem passar de 0,6 (knobs ainda dão para girar).
 */
fun escalaDaTela(larguraDp: Float, alturaDp: Float): Float {
    if (alturaDp >= 600f) return 1f
    return minOf(1f, alturaDp / ALTURA_DESENHO, larguraDp / LARGURA_DESENHO).coerceAtLeast(0.6f)
}
