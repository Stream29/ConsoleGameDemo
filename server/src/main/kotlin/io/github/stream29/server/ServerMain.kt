package io.github.stream29.server

import io.github.stream29.server.ai.NarrativeService
import io.github.stream29.server.game.GameEngine
import io.github.stream29.server.http.gameModule
import io.github.stream29.server.http.websocketModule
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty

private const val DEFAULT_SEED = "SOL-PRIME"

fun main(args: Array<String>) {
    val port = args.getOrNull(0)?.toIntOrNull() ?: 8080
    val seed = args.getOrNull(1) ?: DEFAULT_SEED
    val narrator = NarrativeService.fromEnv()
    val engine = GameEngine(seed, narrator)
    Runtime.getRuntime().addShutdownHook(Thread { narrator.close() })
    println("启动服务器，端口 $port，seed=$seed")
    embeddedServer(Netty, port = port) {
        gameModule(engine)
        websocketModule(engine)
    }.start(wait = true)
}
