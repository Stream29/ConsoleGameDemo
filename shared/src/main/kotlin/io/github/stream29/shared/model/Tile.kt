package io.github.stream29.shared.model

import kotlinx.serialization.Serializable

@Serializable
data class Tile(
    val x: Int,
    val y: Int,
    val biome: Biome,
    val threat: Int
)
