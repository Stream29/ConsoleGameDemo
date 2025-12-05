package io.github.stream29.client

import io.github.stream29.shared.protocol.ActionRequest
import io.github.stream29.shared.protocol.ActionResponse
import io.github.stream29.shared.protocol.JoinRequest
import io.github.stream29.shared.protocol.JoinResponse
import io.github.stream29.shared.protocol.StateResponse
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import java.io.Closeable

class GameApi(baseUrl: String) : Closeable {
    private val endpoint = baseUrl.trimEnd('/')
    private val json = Json { ignoreUnknownKeys = true }
    private val client = HttpClient(CIO) {
        install(ContentNegotiation) { json(json) }
    }

    suspend fun join(name: String, seed: String?): JoinResponse {
        val res = client.post("$endpoint/join") {
            contentType(ContentType.Application.Json)
            setBody(JoinRequest(name, seed))
        }
        return res.ensureBody()
    }

    suspend fun state(token: String): StateResponse {
        val res = client.get("$endpoint/state") { parameter("token", token) }
        return res.ensureBody()
    }

    suspend fun action(token: String, command: String, argument: String?): ActionResponse {
        val res = client.post("$endpoint/action") {
            contentType(ContentType.Application.Json)
            parameter("token", token)
            setBody(ActionRequest(command, argument))
        }
        return res.ensureBody()
    }

    private suspend inline fun <reified T> HttpResponse.ensureBody(): T {
        if (!status.isSuccess()) throw IllegalStateException("请求失败: ${status.value}")
        return body()
    }

    override fun close() = client.close()
}
