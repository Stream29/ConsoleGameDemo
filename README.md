# ConsoleGame

## Stream's words

You need to start the server first. It's simple.

You cannot run the client directly in IDEA because it requires a full PTY support.
Running the shadowed jar is required.

纯文字、多人联机的小型殖民地沙盒原型。技术栈：Kotlin 2.2.20、Ktor 3.3.3（server/client）、Mosaic TUI、可选 Koog AI 旁白。

## 模块
- `shared`: 协议与模型
- `server`: Ktor Netty 服务端（REST `/join` `/state` `/action`）
- `client`: Ktor + Mosaic 终端客户端

## 快速开始
1) 构建  
   ```bash
   ./gradlew build
   ```

2) 启动服务器（端口/seed 可选）  
   ```bash
   ./gradlew :server:run --args="8080 MY-SEED"
   ```
   环境变量 `OPENAI_API_KEY` 存在时，Koog 会生成一句中文旁白；缺省则静默。

3) 启动客户端（服务器地址、昵称、seed 可选，WebSocket 交互）  
   ```bash
   ./gradlew :client:run --args="http://localhost:8080 昵称 MY-SEED"
   ```

## 打包可执行 Jar（Shadow）
- 服务器：`./gradlew :server:shadowJar` 生成 `server/build/libs/server-all.jar`  
  运行：`java -jar server/build/libs/server-all.jar 8080 MY-SEED`
- 客户端：`./gradlew :client:shadowJar` 生成 `client/build/libs/client-all.jar`  
  运行：`java -jar client/build/libs/client-all.jar http://localhost:8080 昵称 MY-SEED`

## 客户端指令（通过 WebSocket）
- `look` 观察当前地块
- `move n|s|e|w` 环绕移动
- `gather` 采集资源（有风险）
- `rest` 休息回血（吃掉 1 口粮否则微弱恢复）
- `raid` 小型遭遇战
- `help` 查看帮助
- `quit` / `exit` 退出客户端

界面显示：玩家状态、ASCII 地图（P=自己，p=其他玩家）、日志与地块描述。客户端仅负责渲染与发送指令，全部游戏逻辑在服务端，服务端通过 WebSocket 推送最新状态/结果。
