package io.github.stream29.client

import io.github.stream29.client.ui.startTui

private const val DEFAULT_URL = "http://localhost:8080"

fun main(args: Array<String>) {
    val url = args.getOrNull(0) ?: DEFAULT_URL
    val name = args.getOrNull(1) ?: "旅人"
    val seed = args.getOrNull(2)
    GameSocket(url).use { socket ->
        startTui(socket, name, seed)
    }
}
