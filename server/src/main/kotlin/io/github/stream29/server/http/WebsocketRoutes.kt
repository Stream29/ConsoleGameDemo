package io.github.stream29.server.http

import io.github.stream29.server.game.GameEngine
import io.github.stream29.server.game.Unauthorized
import io.github.stream29.shared.protocol.ClientEvent
import io.github.stream29.shared.protocol.ServerEvent
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.channels.consumeEach
import kotlinx.serialization.json.Json

fun Application.websocketModule(engine: GameEngine) {
    val json = Json { ignoreUnknownKeys = true }
    install(WebSockets)
    routing {
        webSocket("/ws") {
            var token: String? = null
            suspend fun sendEvent(event: ServerEvent) {
                val text = json.encodeToString(ServerEvent.serializer(), event)
                send(Frame.Text(text))
            }

            sendEvent(ServerEvent.Info("已连接，发送 join 开始游戏"))

            try {
                incoming.consumeEach { frame ->
                    val text = (frame as? Frame.Text)?.readText() ?: return@consumeEach
                    val event = runCatching { json.decodeFromString(ClientEvent.serializer(), text) }.getOrNull()
                        ?: return@consumeEach sendEvent(ServerEvent.Error("无法解析消息"))
                    when (event) {
                        is ClientEvent.Join -> {
                            val res = engine.join(event.name)
                            token = res.token
                            sendEvent(ServerEvent.Joined(res))
                        }

                        is ClientEvent.Action -> {
                            val tk = token ?: return@consumeEach sendEvent(ServerEvent.Error("尚未加入，先发送 join"))
                            try {
                                val res = engine.action(tk, event.toActionRequest())
                                sendEvent(ServerEvent.ActionResult(res))
                            } catch (_: Unauthorized) {
                                sendEvent(ServerEvent.Error("会话失效，请重新加入"))
                            }
                        }

                        ClientEvent.Ping -> sendEvent(ServerEvent.Info("pong"))
                    }
                }
            } catch (e: Exception) {
                sendEvent(ServerEvent.Error("会话异常: ${e.message}"))
            }
        }
    }
}

private fun ClientEvent.Action.toActionRequest() =
    io.github.stream29.shared.protocol.ActionRequest(command, argument)
