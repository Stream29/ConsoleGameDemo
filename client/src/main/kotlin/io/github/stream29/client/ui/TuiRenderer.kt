package io.github.stream29.client.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.jakewharton.mosaic.NonInteractivePolicy
import com.jakewharton.mosaic.layout.KeyEvent
import com.jakewharton.mosaic.layout.height
import com.jakewharton.mosaic.layout.onKeyEvent
import com.jakewharton.mosaic.layout.padding
import com.jakewharton.mosaic.modifier.Modifier
import com.jakewharton.mosaic.runMosaicBlocking
import com.jakewharton.mosaic.runMosaicMain
import com.jakewharton.mosaic.ui.Column
import com.jakewharton.mosaic.ui.Spacer
import com.jakewharton.mosaic.ui.Text
import io.github.stream29.client.GameApi
import io.github.stream29.shared.model.GameConfig
import io.github.stream29.shared.model.MapSnapshot
import io.github.stream29.shared.protocol.ActionResponse
import io.github.stream29.shared.protocol.JoinResponse
import kotlinx.coroutines.launch
import kotlin.system.exitProcess

fun startTui(api: GameApi, playerName: String, seed: String?) = runMosaicBlocking(NonInteractivePolicy.AssumeAndIgnore) {
    var uiState by remember { mutableStateOf(TuiState(status = "连接中...")) }
    var input by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        try {
            val joined = api.join(playerName, seed)
            uiState = joined.toState("联机成功")
        } catch (e: Exception) {
            uiState = uiState.copy(status = "加入失败: ${e.message}")
        }
    }

    Column(
        modifier = Modifier
            .padding(1)
            .onKeyEvent { event ->
                when (event) {
                    KeyEvent("Enter") -> {
                        val trimmed = input.trim()
                        if (trimmed.equals("quit", true) || trimmed.equals("exit", true)) {
                            exitProcess(0)
                        }
                        if (trimmed.isNotEmpty()) {
                            scope.launch { sendCommand(api, trimmed, uiState) { uiState = it } }
                            input = ""
                        }
                        true
                    }

                    KeyEvent("Backspace") -> {
                        if (input.isNotEmpty()) input = input.dropLast(1)
                        true
                    }

                    else -> {
                        if (isPrintable(event)) {
                            input += event.key
                            true
                        } else {
                            false
                        }
                    }
                }
            }
    ) {
        Header(uiState)
        Spacer(Modifier.height(1))
        MapView(uiState.map)
        Spacer(Modifier.height(1))
        LogView(uiState)
        Spacer(Modifier.height(1))
        Text("输入: > $input")
        uiState.status?.let { Text("状态: $it") }
    }
}

private suspend fun sendCommand(api: GameApi, raw: String, state: TuiState, setState: (TuiState) -> Unit) {
    val token = state.token ?: return
    val parts = raw.split(" ", limit = 2)
    val command = parts[0]
    val argument = parts.getOrNull(1)
    try {
        val res = api.action(token, command, argument)
        setState(res.toState(state))
    } catch (e: Exception) {
        setState(state.copy(status = "请求失败: ${e.message}"))
    }
}

private fun JoinResponse.toState(status: String) = TuiState(
    token = token,
    player = player,
    map = map,
    tileInfo = tileInfo,
    log = log,
    status = status
)

private fun ActionResponse.toState(prev: TuiState): TuiState {
    val mergedLog = (prev.log + listOf(message) + log).takeLast(10)
    return prev.copy(
        player = player,
        map = map,
        tileInfo = tileInfo,
        log = mergedLog,
        status = "回合 ${player.turn}"
    )
}

@Composable
private fun Header(state: TuiState) {
    val p = state.player
    if (p == null) {
        Text("玩家加载中...")
    } else {
        Text("玩家: ${p.name} | 体力 ${p.hp}/${GameConfig.maxHp} | 金属 ${p.scrap} | 食物 ${p.food}")
    }
}

@Composable
private fun MapView(map: MapSnapshot?) {
    if (map == null) {
        Text("地图生成中...")
        return
    }
    Text("地图 ${map.width}x${map.height}")
    map.rows.forEach { Text(it) }
    Text("图例: ${map.legend.entries.joinToString { "${it.key}:${it.value}" }}")
}

@Composable
private fun LogView(state: TuiState) {
    if (state.log.isEmpty()) {
        Text("日志: (空)")
        return
    }
    Text("日志:")
    state.log.takeLast(8).forEach { Text("• $it") }
    if (state.tileInfo.isNotBlank()) Text("地块: ${state.tileInfo}")
}

private fun isPrintable(event: KeyEvent): Boolean {
    val c = event.key.singleOrNull() ?: return false
    return !c.isISOControl()
}
