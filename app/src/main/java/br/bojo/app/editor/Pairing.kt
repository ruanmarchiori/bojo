package br.bojo.app.editor

import java.security.SecureRandom

/**
 * Pareamento do editor no PC: um código de 4 dígitos mostrado no tablet. Quem acerta recebe um
 * token (o navegador guarda e reconecta sozinho). Cinco erros seguidos bloqueiam por 30 s.
 */
class Pairing(private val clock: () -> Long = System::currentTimeMillis) {
    private val random = SecureRandom()
    private val tokens = HashSet<String>()
    private var wrong = 0
    private var lockedUntil = 0L

    var code: String = newCode()
        private set

    /** Código novo: quem já estava pareado precisa digitar de novo. */
    @Synchronized
    fun renew() {
        code = newCode()
        tokens.clear()
        wrong = 0
        lockedUntil = 0
    }

    /** O token, se o código está certo (e não está bloqueado); senão null. */
    @Synchronized
    fun tryCode(c: String): String? {
        val now = clock()
        if (now < lockedUntil) return null
        if (c != code) {
            if (++wrong >= 5) { lockedUntil = now + 30_000; wrong = 0 }
            return null
        }
        wrong = 0
        val bytes = ByteArray(24).also { random.nextBytes(it) }
        val t = bytes.joinToString("") { "%02x".format(it) }
        tokens += t
        return t
    }

    @Synchronized
    fun valid(token: String): Boolean = token in tokens

    private fun newCode() = "%04d".format(random.nextInt(10_000))
}

/** Verdadeiro para endereços da rede local (Wi-Fi de casa ou da igreja, roteador do celular). */
fun isLocalAddress(a: String): Boolean {
    val s = a.trim().lowercase().removePrefix("/")
    if (s.isEmpty()) return false
    if (s == "localhost") return true
    if (s.startsWith("::ffff:")) return isLocalAddress(s.removePrefix("::ffff:"))
    if (':' in s) return s == "::1" || s.startsWith("fe80:") || s.startsWith("fc") || s.startsWith("fd")
    val p = s.split('.').map { it.toIntOrNull() ?: return false }
    if (p.size != 4 || p.any { it !in 0..255 }) return false
    return p[0] == 10 || p[0] == 127 || (p[0] == 192 && p[1] == 168) ||
        (p[0] == 172 && p[1] in 16..31) || (p[0] == 169 && p[1] == 254)
}
