package io.github.stream29.shared.protocol

import io.github.stream29.shared.model.BriefPlayer
import io.github.stream29.shared.model.MapSnapshot
import io.github.stream29.shared.model.PlayerState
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
