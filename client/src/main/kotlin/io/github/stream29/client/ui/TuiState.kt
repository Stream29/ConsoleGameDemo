package io.github.stream29.client.ui

import io.github.stream29.shared.model.MapSnapshot
import io.github.stream29.shared.model.PlayerState

data class TuiState(
    val token: String? = null,
    val player: PlayerState? = null,
    val map: MapSnapshot? = null,
    val tileInfo: String = "",
    val log: List<String> = emptyList(),
    val status: String? = null
)
