package io.github.stream29.shared.model

import kotlinx.serialization.Serializable

@Serializable
data class PlayerState(
    val name: String,
    val hp: Int,
    val scrap: Int,
    val food: Int,
    val position: Point,
    val alive: Boolean,
    val turn: Int
)

@Serializable
data class BriefPlayer(
    val name: String,
    val hp: Int,
    val position: Point
)
