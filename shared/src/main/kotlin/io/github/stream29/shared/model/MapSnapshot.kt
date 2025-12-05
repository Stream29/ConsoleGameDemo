package io.github.stream29.shared.model

import kotlinx.serialization.Serializable

@Serializable
data class MapSnapshot(
    val width: Int,
    val height: Int,
    val rows: List<String>,
    val legend: Map<String, String>
)
