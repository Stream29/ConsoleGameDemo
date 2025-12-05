package io.github.stream29.app

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.*
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation as ServerContentNegotiation
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random
import java.util.UUID

private const val DEFAULT_SEED = "SOL-PRIME"
private const val WORLD_SIZE = 5
private const val MAX_HP = 20

@Serializable
data class Point(val x: Int, val y: Int)

@Serializable
enum class Biome {
    PLAINS, RUINS, CRATER, FOREST, WRECK
}

@Serializable
data class Tile(val x: Int, val y: Int, val biome: Biome, val threat: Int)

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
data class BriefPlayer(val name: String, val hp: Int, val position: Point)

@Serializable
data class MapSnapshot(
    val width: Int,
    val height: Int,
    val rows: List<String>,
    val legend: Map<String, String>
)

@Serializable
data class JoinRequest(val name: String, val seed: String? = null)

@Serializable
data class JoinResponse(
    val token: String,
    val player: PlayerState,
    val map: MapSnapshot,
    val tileInfo: String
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

class GameEngine(seed: String, private val size: Int = WORLD_SIZE) {
    private val tiles: List<Tile>
    private val tokenToPlayer = mutableMapOf<String, PlayerState>()
    private val mutex = Mutex()
    private val baseSeed = seed
    private var turnCounter = 0

    init {
        tiles = generateWorld(seed, size)
    }

    private fun generateWorld(seed: String, size: Int): List<Tile> {
        val rng = Random(seed.hashCode())
        return buildList {
            repeat(size * size) { idx ->
                val x = idx % size
                val y = idx / size
                val roll = rng.nextInt(100)
                val biome = when {
                    roll < 25 -> Biome.PLAINS
                    roll < 50 -> Biome.FOREST
                    roll < 70 -> Biome.RUINS
                    roll < 90 -> Biome.WRECK
                    else -> Biome.CRATER
                }
                val threat = (1 + rng.nextInt(3)) + if (biome == Biome.CRATER) 1 else 0
                add(Tile(x, y, biome, threat))
            }
        }
    }

    private fun tileAt(point: Point): Tile = tiles.first { it.x == point.x && it.y == point.y }

    suspend fun join(name: String): JoinResponse = mutex.withLock {
        val token = UUID.randomUUID().toString()
        val start = Point(size / 2, size / 2)
        val player = PlayerState(
            name = name.ifBlank { "wanderer-${token.take(4)}" },
            hp = MAX_HP,
            scrap = 1,
            food = 1,
            position = start,
            alive = true,
            turn = turnCounter
        )
        tokenToPlayer[token] = player
        JoinResponse(
            token = token,
            player = player,
            map = renderMap(token),
            tileInfo = describeTile(tileAt(start))
        )
    }

    suspend fun state(token: String): StateResponse = mutex.withLock {
        val player = tokenToPlayer[token] ?: throw Unauthorized()
        StateResponse(
            player = player,
            nearbyPlayers = nearbyPlayers(token),
            map = renderMap(token),
            tileInfo = describeTile(tileAt(player.position))
        )
    }

    suspend fun action(token: String, request: ActionRequest): ActionResponse = mutex.withLock {
        val player = tokenToPlayer[token] ?: throw Unauthorized()
        val normalized = request.command.lowercase().trim()
        val rngSeed = baseSeed.hashCode() + player.position.hashCode() + player.turn + normalized.hashCode()
        val rng = Random(rngSeed)
        val (updated, message, logLines) = when (normalized) {
            "look" -> player toAction describeTile(tileAt(player.position))
            "move" -> move(player, request.argument, rng)
            "gather" -> gather(player, rng)
            "rest" -> rest(player)
            "raid" -> raid(player, rng)
            "help" -> player toAction helpText()
            else -> player toAction "未知指令 \"$normalized\"，试试: look, move <n|s|e|w>, gather, rest, raid, help"
        }

        val persisted = updated.copy(turn = ++turnCounter)
        tokenToPlayer[token] = persisted
        ActionResponse(
            message = message,
            log = logLines,
            player = persisted,
            nearbyPlayers = nearbyPlayers(token),
            map = renderMap(token),
            tileInfo = describeTile(tileAt(persisted.position))
        )
    }

    private fun nearbyPlayers(selfToken: String): List<BriefPlayer> {
        val self = tokenToPlayer[selfToken] ?: return emptyList()
        return tokenToPlayer
            .filter { it.key != selfToken && it.value.position == self.position }
            .values
            .map { BriefPlayer(it.name, it.hp, it.position) }
    }

    private fun helpText(): String =
        "指令: look(观察), move <n|s|e|w>(移动), gather(采集), rest(休息), raid(打劫/遭遇), help"

    private fun move(player: PlayerState, argument: String?, rng: Random): Triple<PlayerState, String, List<String>> {
        val dir = argument?.trim()?.lowercase()
        val delta = when (dir) {
            "n", "north" -> Point(0, -1)
            "s", "south" -> Point(0, 1)
            "w", "west" -> Point(-1, 0)
            "e", "east" -> Point(1, 0)
            else -> return player toAction "移动需要方向: move n/s/e/w"
        }
        val next = Point(
            x = (player.position.x + delta.x).mod(size),
            y = (player.position.y + delta.y).mod(size)
        )
        val tile = tileAt(next)
        val hazard = hazardDamage(tile, rng)
        val hp = max(player.hp - hazard, 0)
        val alive = hp > 0
        val msg = buildString {
            append("移动到 (${next.x},${next.y}) 的 ${biomeName(tile.biome)}。")
            if (hazard > 0) append(" 途中遭遇危险，受到 $hazard 伤害。")
            if (!alive) append(" 你昏厥倒地，休息指令可缓慢恢复。")
        }
        return Triple(player.copy(position = next, hp = hp, alive = alive), msg, emptyList())
    }

    private fun gather(player: PlayerState, rng: Random): Triple<PlayerState, String, List<String>> {
        val tile = tileAt(player.position)
        val loot = when (tile.biome) {
            Biome.PLAINS -> 0 to rng.nextInt(1, 4)
            Biome.FOREST -> 0 to rng.nextInt(2, 5)
            Biome.RUINS -> rng.nextInt(1, 4) to rng.nextInt(0, 2)
            Biome.WRECK -> rng.nextInt(2, 5) to rng.nextInt(0, 2)
            Biome.CRATER -> rng.nextInt(1, 3) to 0
        }
        val hazard = hazardDamage(tile, rng) / 2
        val hp = max(player.hp - hazard, 0)
        val alive = hp > 0
        val updated = player.copy(
            scrap = player.scrap + loot.first,
            food = player.food + loot.second,
            hp = hp,
            alive = alive
        )
        val msg = buildString {
            append("在 ${biomeName(tile.biome)} 采集，获得 金属 +${loot.first} / 食物 +${loot.second}。")
            if (hazard > 0) append(" 有点危险，受到了 $hazard 伤害。")
            if (!alive) append(" 你重伤倒地，需要休息恢复。")
        }
        return Triple(updated, msg, listOf("当前资源: 金属 ${updated.scrap}, 食物 ${updated.food}."))
    }

    private fun rest(player: PlayerState): Triple<PlayerState, String, List<String>> {
        val hpGain = if (player.food > 0) 6 else 2
        val foodSpend = if (player.food > 0) 1 else 0
        val nextHp = min(MAX_HP, player.hp + hpGain)
        val updated = player.copy(
            hp = nextHp,
            food = max(player.food - foodSpend, 0),
            alive = nextHp > 0
        )
        val msg = if (foodSpend > 0) {
            "你吃了一点口粮，恢复 $hpGain 体力。"
        } else {
            "你靠意志休息，微弱恢复 $hpGain 体力。"
        }
        return Triple(updated, msg, listOf("体力 ${updated.hp}/$MAX_HP，食物 ${updated.food}"))
    }

    private fun raid(player: PlayerState, rng: Random): Triple<PlayerState, String, List<String>> {
        val tile = tileAt(player.position)
        val difficulty = tile.threat + rng.nextInt(0, 3)
        val roll = rng.nextInt(2, 9)
        val success = roll >= difficulty
        val damage = if (success) rng.nextInt(0, 3) else rng.nextInt(2, 7)
        val loot = if (success) rng.nextInt(2, 6) else rng.nextInt(0, 2)
        val hp = max(player.hp - damage, 0)
        val alive = hp > 0
        val updated = player.copy(scrap = player.scrap + loot, hp = hp, alive = alive)
        val outcome = if (success) "击退伏击，搜刮到金属 +$loot" else "伏击失败，只捡到零碎 +$loot"
        val msg = "$outcome，损失体力 $damage。"
        return Triple(updated, msg, listOf("威胁检定: 投掷 $roll vs 难度 $difficulty"))
    }

    private fun hazardDamage(tile: Tile, rng: Random): Int {
        val swing = rng.nextInt(0, tile.threat + 1)
        return if (swing <= 1) 0 else swing
    }

    private fun renderMap(selfToken: String): MapSnapshot {
        val playersByPos = tokenToPlayer.values.groupBy { it.position }
        val selfName = tokenToPlayer[selfToken]?.name
        val legend = mapOf(
            "." to "平原/安全",
            "+" to "森林/食物",
            "#" to "废墟/金属",
            "Ω" to "残骸/科技",
            "^" to "陨坑/危险",
            "P" to "你所在的位置",
            "p" to "其他玩家"
        )
        val rows = (0 until size).map { y ->
            buildString {
                (0 until size).forEach { x ->
                    val point = Point(x, y)
                    val someone = playersByPos[point]
                    val tile = tileAt(point)
                    val baseSymbol = when (tile.biome) {
                        Biome.PLAINS -> "."
                        Biome.FOREST -> "+"
                        Biome.RUINS -> "#"
                        Biome.WRECK -> "Ω"
                        Biome.CRATER -> "^"
                    }
                    val symbol = when {
                        someone == null -> baseSymbol
                        someone.any { player -> player.name == selfName } -> "P"
                        else -> "p"
                    }
                    append(symbol)
                }
            }
        }
        return MapSnapshot(width = size, height = size, rows = rows, legend = legend)
    }

    private fun describeTile(tile: Tile): String {
        val mood = when (tile.biome) {
            Biome.PLAINS -> "风很平缓，适合休整。"
            Biome.FOREST -> "植被葱郁，能找到浆果和药草。"
            Biome.RUINS -> "断壁残垣间闪着金属光。"
            Biome.WRECK -> "旧战场的残骸，或许有科技零件。"
            Biome.CRATER -> "陨坑硝烟未散，放射性让人不安。"
        }
        val risk = "威胁等级 ${tile.threat}."
        return "${biomeName(tile.biome)}。$mood $risk"
    }

    private fun biomeName(biome: Biome): String = when (biome) {
        Biome.PLAINS -> "平原"
        Biome.FOREST -> "森林"
        Biome.RUINS -> "废墟"
        Biome.WRECK -> "残骸场"
        Biome.CRATER -> "陨坑"
    }

    private infix fun PlayerState.toAction(message: String): Triple<PlayerState, String, List<String>> =
        Triple(this, message, emptyList())

    class Unauthorized : IllegalStateException("Unauthorized")
}

private fun Application.gameModule(engine: GameEngine) {
    install(ServerContentNegotiation) { json(Json { prettyPrint = false }) }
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
            } catch (e: GameEngine.Unauthorized) {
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
            } catch (e: GameEngine.Unauthorized) {
                call.respond(HttpStatusCode.Unauthorized, ErrorResponse("无效 token"))
            }
        }
    }
}

private fun startServer(port: Int, seed: String) {
    val engine = GameEngine(seed)
    embeddedServer(Netty, port = port) {
        gameModule(engine)
    }.start(wait = true)
}

private suspend fun runClient(baseUrl: String) {
    val json = Json { ignoreUnknownKeys = true }
    val client = HttpClient(CIO) {
        install(ContentNegotiation) { json(json) }
    }
    println("== 文字殖民小游戏 ==")
    print("输入昵称: ")
    val name = readlnOrNull().orEmpty().ifBlank { "旅人" }
    val join = client.post("$baseUrl/join") {
        setBody(JoinRequest(name = name))
    }
    if (join.status.value !in 200..299) {
        println("无法加入游戏: ${join.status}")
        return
    }
    val joined: JoinResponse = join.body()
    var token = joined.token
    println("加入成功，token: $token")
    render(joined.player, joined.map, joined.tileInfo, joined.logLine())

    while (true) {
        print("> ")
        val input = readlnOrNull()?.trim().orEmpty()
        if (input.equals("quit", ignoreCase = true) || input.equals("exit", ignoreCase = true)) break
        if (input.isBlank()) continue
        val parts = input.split(" ", limit = 2)
        val cmd = parts[0]
        val arg = parts.getOrNull(1)
        try {
            val response = client.post("$baseUrl/action") {
                parameter("token", token)
                setBody(ActionRequest(command = cmd, argument = arg))
            }
            if (response.status == HttpStatusCode.Unauthorized) {
                println("认证失败，token 失效。")
                break
            }
            if (response.status.value !in 200..299) {
                println("指令失败: ${response.status}")
                continue
            }
            val body: ActionResponse = response.body()
            render(body.player, body.map, body.tileInfo, listOf(body.message) + body.log)
        } catch (e: Exception) {
            println("请求失败: ${e.message}")
        }
    }
    client.close()
    println("已退出。")
}

private fun JoinResponse.logLine(): List<String> = listOf("世界生成完毕，当前地块: $tileInfo")

private fun render(player: PlayerState, map: MapSnapshot, tileInfo: String, lines: List<String>) {
    println("--- 状态 ---")
    println("玩家 ${player.name} | 体力 ${player.hp}/$MAX_HP | 金属 ${player.scrap} | 食物 ${player.food} | 回合 ${player.turn}")
    println("地块: $tileInfo")
    println("--- 地图 ---")
    map.rows.forEach { println(it) }
    println("图例: ${map.legend.entries.joinToString { "${it.key}:${it.value}" }}")
    lines.forEach { println(it) }
}

fun main(args: Array<String>) = runBlocking {
    when (args.firstOrNull()?.lowercase()) {
        "server" -> {
            val port = args.getOrNull(1)?.toIntOrNull() ?: 8080
            val seed = args.getOrNull(2) ?: DEFAULT_SEED
            println("启动服务器，端口 $port，seed=$seed")
            startServer(port, seed)
        }
        "client" -> {
            val url = args.getOrNull(1) ?: "http://localhost:8080"
            runClient(url)
        }
        else -> {
            println("用法:")
            println("  server [port] [seed]   # 启动服务器")
            println("  client [http://host:port] # 以客户端连接服务器")
        }
    }
}
