package io.github.stream29.server.game

import io.github.stream29.server.ai.NarrativeService
import io.github.stream29.shared.model.Biome
import io.github.stream29.shared.model.BriefPlayer
import io.github.stream29.shared.model.GameConfig
import io.github.stream29.shared.model.MapSnapshot
import io.github.stream29.shared.model.PlayerState
import io.github.stream29.shared.model.Point
import io.github.stream29.shared.model.Tile
import io.github.stream29.shared.protocol.ActionRequest
import io.github.stream29.shared.protocol.ActionResponse
import io.github.stream29.shared.protocol.JoinResponse
import io.github.stream29.shared.protocol.StateResponse
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

class Unauthorized : IllegalStateException("Unauthorized")

class GameEngine(
    private val seed: String,
    private val narrator: NarrativeService,
    private val size: Int = GameConfig.worldSize
) {
    private val tiles: List<Tile> = generateWorld(seed, size)
    private val tokenToPlayer = mutableMapOf<String, PlayerState>()
    private val mutex = Mutex()
    private var turnCounter = 0

    suspend fun join(name: String): JoinResponse = mutex.withLock {
        val token = UUID.randomUUID().toString()
        val start = Point(size / 2, size / 2)
        val player = PlayerState(
            name = name.ifBlank { "wanderer-${token.take(4)}" },
            hp = GameConfig.maxHp,
            scrap = 1,
            food = 1,
            position = start,
            alive = true,
            turn = turnCounter
        )
        tokenToPlayer[token] = player
        val log = buildList {
            add("世界 seed=$seed 尺寸 ${size}x$size。")
            narrator.flavor("玩家 ${player.name} 在坐标 (${start.x},${start.y}) 登陆废土星球。")
                ?.let { add("旁白: $it") }
        }
        JoinResponse(
            token = token,
            player = player,
            map = renderMap(token),
            tileInfo = describeTile(tileAt(start)),
            log = log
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
        val rng = Random(seed.hashCode() + player.position.hashCode() + player.turn + normalized.hashCode())
        val outcome = when (normalized) {
            "look" -> look(player)
            "move" -> move(player, request.argument, rng)
            "gather" -> gather(player, rng)
            "rest" -> rest(player)
            "raid" -> raid(player, rng)
            "help" -> Outcome(player, helpText(), emptyList(), null)
            else -> Outcome(player, "未知指令 \"$normalized\"，试试: look, move <n|s|e|w>, gather, rest, raid, help", emptyList(), null)
        }

        val persisted = outcome.player.copy(turn = ++turnCounter)
        tokenToPlayer[token] = persisted
        val flavor = outcome.flavorPrompt?.let { narrator.flavor(it) }
        val logLines = buildList {
            addAll(outcome.log)
            flavor?.let { add("旁白: $it") }
        }

        ActionResponse(
            message = outcome.message,
            log = logLines,
            player = persisted,
            nearbyPlayers = nearbyPlayers(token),
            map = renderMap(token),
            tileInfo = describeTile(tileAt(persisted.position))
        )
    }

    private fun look(player: PlayerState): Outcome {
        val tile = tileAt(player.position)
        val info = describeTile(tile)
        val prompt = "用中文一句话描述 ${tile.biome} 地貌和潜在危险。威胁 ${tile.threat}。"
        return Outcome(player, info, emptyList(), prompt)
    }

    private fun move(player: PlayerState, argument: String?, rng: Random): Outcome {
        val dir = argument?.trim()?.lowercase()
        val delta = when (dir) {
            "n", "north" -> Point(0, -1)
            "s", "south" -> Point(0, 1)
            "w", "west" -> Point(-1, 0)
            "e", "east" -> Point(1, 0)
            else -> return Outcome(player, "移动需要方向: move n/s/e/w", emptyList(), null)
        }
        val next = wrap(player.position, delta)
        val tile = tileAt(next)
        val hazard = hazardDamage(tile, rng)
        val hp = max(player.hp - hazard, 0)
        val alive = hp > 0
        val msg = buildString {
            append("移动到 (${next.x},${next.y}) 的 ${biomeName(tile.biome)}。")
            if (hazard > 0) append(" 途中遭遇危险，受到 $hazard 伤害。")
            if (!alive) append(" 你昏厥倒地，休息指令可缓慢恢复。")
        }
        val prompt = "玩家移动到 ${tile.biome}，威胁 ${tile.threat}，血量变为 $hp。生成一句旁白。"
        return Outcome(player.copy(position = next, hp = hp, alive = alive), msg, emptyList(), prompt)
    }

    private fun gather(player: PlayerState, rng: Random): Outcome {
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
        val prompt = "玩家在 ${tile.biome} 采集资源，获得金属 ${loot.first} 食物 ${loot.second}，血量 $hp。"
        val log = listOf("当前资源: 金属 ${updated.scrap}, 食物 ${updated.food}.")
        return Outcome(updated, msg, log, prompt)
    }

    private fun rest(player: PlayerState): Outcome {
        val hpGain = if (player.food > 0) 6 else 2
        val foodSpend = if (player.food > 0) 1 else 0
        val nextHp = min(GameConfig.maxHp, player.hp + hpGain)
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
        val prompt = "玩家休息恢复 $hpGain 点体力，当前血量 $nextHp，食物消耗 $foodSpend。"
        val log = listOf("体力 ${updated.hp}/${GameConfig.maxHp}，食物 ${updated.food}")
        return Outcome(updated, msg, log, prompt)
    }

    private fun raid(player: PlayerState, rng: Random): Outcome {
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
        val prompt = "玩家在 ${tile.biome} 遭遇威胁检定 $roll 对抗 $difficulty，结果 ${if (success) "成功" else "失败"}，血量 $hp。"
        val log = listOf("威胁检定: 投掷 $roll vs 难度 $difficulty")
        return Outcome(updated, msg, log, prompt)
    }

    private fun wrap(position: Point, delta: Point): Point = Point(
        x = (position.x + delta.x).mod(size),
        y = (position.y + delta.y).mod(size)
    )

    private fun nearbyPlayers(selfToken: String): List<BriefPlayer> {
        val self = tokenToPlayer[selfToken] ?: return emptyList()
        return tokenToPlayer
            .filter { it.key != selfToken && it.value.position == self.position }
            .values
            .map { BriefPlayer(it.name, it.hp, it.position) }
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
                    val tile = tileAt(point)
                    val baseSymbol = when (tile.biome) {
                        Biome.PLAINS -> "."
                        Biome.FOREST -> "+"
                        Biome.RUINS -> "#"
                        Biome.WRECK -> "Ω"
                        Biome.CRATER -> "^"
                    }
                    val someone = playersByPos[point]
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

    private data class Outcome(
        val player: PlayerState,
        val message: String,
        val log: List<String>,
        val flavorPrompt: String?
    )

    private fun helpText(): String =
        "指令: look(观察), move <n|s|e|w>(移动), gather(采集), rest(休息), raid(打劫/遭遇), help"
}
