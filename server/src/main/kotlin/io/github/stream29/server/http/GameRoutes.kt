package io.github.stream29.server.http

import io.github.stream29.server.game.GameEngine
import io.github.stream29.server.game.Unauthorized
import io.github.stream29.shared.protocol.ActionRequest
import io.github.stream29.shared.protocol.ErrorResponse
import io.github.stream29.shared.protocol.JoinRequest
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.serialization.json.Json

fun Application.gameModule(engine: GameEngine) {
    install(ContentNegotiation) { json(Json { prettyPrint = false }) }
    routing {
        post("/join") {
            val req = runCatching { call.receive<JoinRequest>() }.getOrNull()
            if (req == null) {
                return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("需要昵称 name"))
            }
            val res = engine.join(req.name)
            call.respond(res)
        }

        get("/state") {
            val token = call.parameters["token"] ?: return@get call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("缺少 token")
            )
            try {
                call.respond(engine.state(token))
            } catch (_: Unauthorized) {
                call.respond(HttpStatusCode.Unauthorized, ErrorResponse("无效 token"))
            }
        }

        post("/action") {
            val token = call.parameters["token"] ?: return@post call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("缺少 token")
            )
            val req = runCatching { call.receive<ActionRequest>() }.getOrNull()
                ?: return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("缺少指令"))
            try {
                call.respond(engine.action(token, req))
            } catch (_: Unauthorized) {
                call.respond(HttpStatusCode.Unauthorized, ErrorResponse("无效 token"))
            }
        }
    }
}
