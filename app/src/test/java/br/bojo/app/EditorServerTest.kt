package br.bojo.app

import br.bojo.app.editor.EditorHost
import br.bojo.app.editor.EditorProtocol
import br.bojo.app.editor.EditorServer
import br.bojo.app.preset.PedalState
import br.bojo.app.preset.Preset
import br.bojo.app.state.BojoStore
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** O servidor do editor de verdade (sem rede): página, pareamento, knob pelo WebSocket e IR. */
class EditorServerTest {
    private val store = BojoStore(FakeEngine(), Preset(name = "Culto", pedals = listOf(PedalState("hall-1", "hall"))))
    private val saved = mutableListOf<String>()
    private val apks = mutableListOf<Int>()
    private val host = object : EditorHost {
        override val store = this@EditorServerTest.store
        override fun stepPreset(delta: Int) {}
        override fun openFile(file: String) {}
        override fun saveAs(name: String) {}
        override fun import(p: Preset) {}
        override fun tap() {}
        override fun deleteIr(name: String) {}
    }
    private val server = EditorServer(
        host,
        html = { "<html>Bojo editor</html>" },
        stateText = { EditorProtocol.state(store, emptyList(), emptyList(), "a.json") },
        saveIr = { name, bytes -> saved += "$name ${bytes.size}"; name },
        main = Dispatchers.Unconfined,
        receiveApk = { bytes -> apks += bytes.size; "Confirme no tablet." },
    )

    private fun type(txt: String) = Json.parseToJsonElement(txt).jsonObject["t"]!!.jsonPrimitive.content

    @Test
    fun `pagina, pareamento, knob ao vivo e envio de IR`() = testApplication {
        application { server.module(this) }
        assertTrue(client.get("/").bodyAsText().contains("Bojo"))
        assertEquals(HttpStatusCode.Unauthorized, client.post("/ir?nome=a.wav") { setBody(ByteArray(4)) }.status)

        val ws = createClient { install(WebSockets) }
        var token = ""
        ws.webSocket("/ws") {
            send(Frame.Text("""{"t":"knob","id":"hall-1","key":"mix","v":0.2}"""))
            assertEquals("negado", type((incoming.receive() as Frame.Text).readText()))
            send(Frame.Text("""{"t":"ola","codigo":"${server.pairing.code}"}"""))
            val ok = Json.parseToJsonElement((incoming.receive() as Frame.Text).readText()).jsonObject
            assertEquals("ok", ok["t"]!!.jsonPrimitive.content)
            token = ok["token"]!!.jsonPrimitive.content
            assertEquals("estado", type((incoming.receive() as Frame.Text).readText()))
            assertEquals(1, server.clients.value)
            send(Frame.Text("""{"t":"knob","id":"hall-1","key":"mix","v":0.2}"""))
            send(Frame.Text("""{"t":"exportar"}"""))
            assertEquals("exportar", type((incoming.receive() as Frame.Text).readText()))
        }
        assertEquals(0.2f, store.preset.pedal("hall-1")!!.knobs["mix"]!!, 1e-6f)

        val r = client.post("/ir?nome=sala.wav") { header("X-Bojo-Token", token); setBody(ByteArray(10)) }
        assertEquals(HttpStatusCode.OK, r.status)
        assertEquals(listOf("sala.wav 10"), saved)

        assertEquals(HttpStatusCode.Unauthorized, client.post("/apk") { setBody(ByteArray(8)) }.status)
        assertEquals(emptyList<Int>(), apks)
        val a = client.post("/apk") { header("X-Bojo-Token", token); setBody(ByteArray(8)) }
        assertEquals(HttpStatusCode.OK, a.status)
        assertEquals("Confirme no tablet.", a.bodyAsText())
        assertEquals(listOf(8), apks)
    }
}
