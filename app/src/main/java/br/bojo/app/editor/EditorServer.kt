package br.bojo.app.editor

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.origin
import io.ktor.server.request.receive
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.seconds

/**
 * Servidor do editor no PC: a página (GET /), as mudanças ao vivo (WebSocket /ws) e o envio de
 * IRs (POST /ir) e do APK novo (POST /apk). Só responde a endereços da rede local. Tudo que mexe no pedalboard roda em
 * `main` (a thread da tela).
 */
class EditorServer(
    private val host: EditorHost,
    private val html: () -> String,
    private val stateText: () -> String,
    private val saveIr: (name: String, bytes: ByteArray) -> String,
    private val main: CoroutineDispatcher = Dispatchers.Main,
    /** APK novo do app, mandado pelo editor: confere e pede a instalação no tablet. Devolve o aviso para o PC. */
    private val receiveApk: (ByteArray) -> String = { error("Atualizar pelo editor não está disponível.") },
) {
    val pairing = Pairing()
    private val state = MutableStateFlow("")
    private val _clients = MutableStateFlow(0)
    /** Editores pareados agora. */
    val clients: StateFlow<Int> = _clients.asStateFlow()
    private var server: EmbeddedServer<*, *>? = null

    /** Porta em uso, ou 0 se desligado. */
    var port = 0
        private set

    /** Liga na primeira porta livre de 8080 a 8089. Falso se nenhuma deu. */
    fun start(): Boolean {
        if (server != null) return true
        for (p in 8080..8089) {
            val s = runCatching {
                embeddedServer(CIO, port = p, host = "0.0.0.0") { module(this) }.also { it.start(wait = false) }
            }.getOrNull() ?: continue
            server = s
            port = p
            return true
        }
        return false
    }

    fun stop() {
        runCatching { server?.stop(200, 1000) }
        server = null
        port = 0
        _clients.value = 0
    }

    /** O estado do tablet mudou: manda para todos os editores (chamar na thread da tela). */
    fun publish() {
        state.value = stateText()
    }

    fun module(app: Application) = with(app) {
        install(WebSockets) { pingPeriod = 15.seconds }
        // Fora da rede local: recusa tudo.
        intercept(ApplicationCallPipeline.Plugins) {
            if (!isLocalAddress(call.request.origin.remoteAddress)) {
                call.respondText("Só na rede local.", status = HttpStatusCode.Forbidden)
                finish()
            }
        }
        routing {
            get("/") { call.respondText(html(), ContentType.Text.Html) }
            post("/ir") {
                val token = call.request.headers["X-Bojo-Token"].orEmpty()
                if (!pairing.valid(token)) {
                    call.respondText("Pareie o editor primeiro.", status = HttpStatusCode.Unauthorized)
                    return@post
                }
                val name = call.request.queryParameters["nome"].orEmpty()
                val bytes = call.receive<ByteArray>()
                val r = runCatching { withContext(main) { saveIr(name, bytes) } }
                r.onSuccess { call.respondText(it) }
                    .onFailure { call.respondText(it.message ?: "erro", status = HttpStatusCode.BadRequest) }
            }
            post("/apk") {
                if (!pairing.valid(call.request.headers["X-Bojo-Token"].orEmpty())) {
                    call.respondText("Pareie o editor primeiro.", status = HttpStatusCode.Unauthorized)
                    return@post
                }
                val len = call.request.headers["Content-Length"]?.toLongOrNull() ?: 0L
                if (len > APK_MAX_BYTES) {
                    call.respondText("Arquivo grande demais para ser o APK do Bojo.", status = HttpStatusCode.PayloadTooLarge)
                    return@post
                }
                val bytes = call.receive<ByteArray>()
                val r = runCatching { withContext(main) { receiveApk(bytes) } }
                r.onSuccess { call.respondText(it) }
                    .onFailure { call.respondText(it.message ?: "erro", status = HttpStatusCode.BadRequest) }
            }
            webSocket("/ws") {
                val session = EditorSession(host, pairing)
                var counted = false
                val push = launch {
                    state.collect { txt -> if (session.paired && txt.isNotEmpty()) send(Frame.Text(txt)) }
                }
                try {
                    for (frame in incoming) {
                        val text = (frame as? Frame.Text)?.readText() ?: continue
                        val was = session.paired
                        val reply = withContext(main) { session.handle(text) }
                        if (reply != null) send(Frame.Text(reply))
                        if (!was && session.paired) {
                            if (!counted) { counted = true; _clients.value++ }
                            send(Frame.Text(withContext(main) { stateText() }))
                        }
                    }
                } finally {
                    push.cancel()
                    if (counted) _clients.value--
                }
            }
        }
    }
}
