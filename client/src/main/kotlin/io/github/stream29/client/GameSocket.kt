package io.github.stream29.client

import io.github.stream29.shared.protocol.ClientEvent
import io.github.stream29.shared.protocol.ServerEvent
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.http.URLBuilder
import io.ktor.http.URLProtocol
import io.ktor.client.request.url
import io.ktor.http.path
import io.ktor.serialization.kotlinx.KotlinxWebsocketSerializationConverter
import io.ktor.serialization.kotlinx.json.json
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.Closeable
import kotlinx.coroutines.runBlocking

class GameSocket(private val baseUrl: String) : Closeable {
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = HttpClient(CIO) {
        install(ContentNegotiation) { json(json) }
        install(WebSockets) {
            contentConverter = KotlinxWebsocketSerializationConverter(json)
        }
    }
    private var session: WebSocketSession? = null

    suspend fun connect(
        name: String,
        seed: String?,
        onEvent: (ServerEvent) -> Unit
    ) {
        val wsUrl = URLBuilder(baseUrl).apply {
            path("/ws")
            protocol = if (protocol == URLProtocol.HTTPS) URLProtocol.WSS else URLProtocol.WS
        }.buildString()
        session = client.webSocketSession { url(wsUrl) }
        session?.let { sess ->
            scope.launch {
                try {
                    sess.send(Frame.Text(json.encodeToString(ClientEvent.serializer(), ClientEvent.Join(name, seed))))
                    for (msg in sess.incoming) {
                        if (msg is Frame.Close) break
                        val text = (msg as? Frame.Text)?.readText() ?: continue
                        runCatching { json.decodeFromString(ServerEvent.serializer(), text) }
                            .onSuccess { onEvent(it) }
                            .onFailure { onEvent(ServerEvent.Error("解析失败: ${it.message}")) }
                    }
                } catch (e: Exception) {
                    onEvent(ServerEvent.Error("连接断开: ${e.message}"))
                }
            }
        }
    }

    suspend fun sendAction(command: String, argument: String?) {
        session?.send(Frame.Text(json.encodeToString(ClientEvent.serializer(), ClientEvent.Action(command, argument))))
    }

    suspend fun ping() {
        session?.send(Frame.Text(json.encodeToString(ClientEvent.serializer(), ClientEvent.Ping)))
    }

    override fun close() {
        scope.cancel()
        runBlocking { session?.close(CloseReason(CloseReason.Codes.NORMAL, "bye")) }
        client.close()
    }
}
