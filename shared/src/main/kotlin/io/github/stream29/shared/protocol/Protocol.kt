package io.github.stream29.shared.protocol

import io.github.stream29.shared.model.BriefPlayer
import io.github.stream29.shared.model.MapSnapshot
import io.github.stream29.shared.model.PlayerState
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class JoinRequest(val name: String, val seed: String? = null)

@Serializable
data class JoinResponse(
    val token: String,
    val player: PlayerState,
    val map: MapSnapshot,
    val tileInfo: String,
    val log: List<String> = emptyList()
)

@Serializable
data class ActionRequest(val command: String, val argument: String? = null)

@Serializable
data class ActionResponse(
    val message: String,
    val log: List<String>,
    val player: PlayerState,
    val nearbyPlayers: List<BriefPlayer>,
    val map: MapSnapshot,
    val tileInfo: String
)

@Serializable
data class StateResponse(
    val player: PlayerState,
    val nearbyPlayers: List<BriefPlayer>,
    val map: MapSnapshot,
    val tileInfo: String
)

@Serializable
data class ErrorResponse(val error: String)

@Serializable
sealed class ClientEvent {
    @Serializable
    @SerialName("join")
    data class Join(val name: String, val seed: String? = null) : ClientEvent()

    @Serializable
    @SerialName("action")
    data class Action(val command: String, val argument: String? = null) : ClientEvent()

    @Serializable
    @SerialName("ping")
    object Ping : ClientEvent()
}

@Serializable
sealed class ServerEvent {
    @Serializable
    @SerialName("joined")
    data class Joined(val payload: JoinResponse) : ServerEvent()

    @Serializable
    @SerialName("action")
    data class ActionResult(val payload: ActionResponse) : ServerEvent()

    @Serializable
    @SerialName("state")
    data class State(val payload: StateResponse) : ServerEvent()

    @Serializable
    @SerialName("error")
    data class Error(val message: String) : ServerEvent()

    @Serializable
    @SerialName("info")
    data class Info(val message: String) : ServerEvent()
}
