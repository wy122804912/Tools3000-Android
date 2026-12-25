# Tools3000-Android 息屏断线修复说明（方案 B：极致零功耗）

## 问题现象与日志证据

在 `Tools3000-run/data/logs/tools3000.log` 中观察到 `vivo V2520A`（`android-608ca20f849c4cc8`）存在频繁断线重连现象：

- 多段连接在活跃消息结束约 38~41 秒后即断开（如 `14:44:26` -> `14:45:05`、`15:08:25` -> `15:09:06`）；
- 存在 7ms 级别的断开后立即重连（`14:42:42.593` 断开 -> `14:42:42.600` 重连）。

## 已确认根因

1. **APP 启动时未拉起前台服务**：`ToolsAppShell.kt` 的 `LaunchedEffect` 仅调用 `syncEngine.start()`，未调用 `SyncForegroundService.start(context)`。已配对设备重开或升级 APP 后缺少前台服务保护。
2. **OkHttp 短周期 `pingInterval(20s)` 误杀**：`SyncEngine.kt` 依赖 OkHttp 20 秒 Ping，息屏 CPU 休眠导致 Pong 延迟超过 20 秒即被 OkHttp 主动超时切断。
3. **重连与状态机缺陷**：
   - `AndroidManifest.xml` 使用 `foregroundServiceType="dataSync"`（Android 15 存在 6 小时时长上限且未覆写 `onTimeout`）；
   - `WebSocketListener.onClosed` 未触发重连；`NetworkCallback.onAvailable` / `onLost` 无条件 `closeActiveSocket()` 拆掉正常连接；
   - 离线重连循环没有上限，离开局域网后会持续每 10 秒轮询 UDP + HTTP；
   - 未监听 `ACTION_SCREEN_ON` / `ACTION_USER_PRESENT` / `ACTION_SCREEN_OFF`，`MainActivity.onResume()` 也未执行探活或立即重连。

## 最终方案：方案 B（极致零功耗 · 息屏允许断线，亮屏秒连补推）

- **零锁零闹钟**：移除 `WAKE_LOCK`、`WifiLock` 和息屏 `AlarmManager` 定时唤醒，避免息屏期间额外耗电。
- **息屏停止轮询**：收到 `ACTION_SCREEN_OFF` 时暂停心跳协程、探活任务与自动重连循环，不主动拆断已连通连接（短息屏在 PC 端 90s 超时前仍可自然接收推送，超时断开后不再后台重连）。
- **亮屏秒连补推**：收到 `ACTION_SCREEN_ON` / `ACTION_USER_PRESENT`、切回 `MainActivity.onResume()` 或亮屏态网络变化时，立即执行 `probeOrReconnect()`（已断线则 0 延迟重连并自动 `pullDelta` + `flushOutbox` + `uploadPendingTransfers`；看似在线则发应用层加密 `ping`，4.5 秒无回复强制重建连接）。
- **有限退避上限**：自动重连最多重试 6 次（1.5s / 3s / 5s / 8s / 10s / 15s），达到上限后停止后台空转，等待下次亮屏、网络切换或手动点击「立即重连」。

## 本次改动清单（仅 Android 端）

1. `docs/SCREEN_OFF_KEEPALIVE_FIX.md`：记录问题证据、根因与最终方案 B 说明。
2. `app/src/main/AndroidManifest.xml`：使用 `FOREGROUND_SERVICE_SPECIAL_USE` 与 `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`，不申请 `WAKE_LOCK`，将 `SyncForegroundService` 声明改为 `specialUse`。
3. `app/src/main/java/com/tools3000/android/sync/SyncEngine.kt`：移除 OkHttp `pingInterval(20s)`，新增 `screenInteractive` 控制、`onScreenOff()`/`onScreenOn()`、`ensureConnected()`、`probeOrReconnect()` 与有限退避上限；修复 `onClosed`、`onFailure`、`start()`/`stop()` 与 `NetworkCallback`；`triggerReconnect(manual = true)` 支持手动重连不受息屏标记限制。
4. `app/src/main/java/com/tools3000/android/service/SyncForegroundService.kt`：适配 `specialUse` 与 `onTimeout`，精简为仅监听 `ACTION_SCREEN_ON` / `ACTION_USER_PRESENT` / `ACTION_SCREEN_OFF`，零 `WifiLock`、零 `WakeLock`、零 `AlarmManager`。
5. `app/src/main/java/com/tools3000/android/ToolsAppShell.kt`：启动时在确认已配对且持久化开关开启时拉起 `SyncForegroundService`；手动重连按钮传 `manual = true`。
6. `app/src/main/java/com/tools3000/android/MainActivity.kt`：`onResume()` 按持久化配置确保前台服务运行并调用 `onScreenOn()`。
7. `app/src/main/java/com/tools3000/android/feature/settings/SettingsScreen.kt`：新增电池优化白名单状态展示与快捷入口，说明文案对齐方案 B。
8. `app/src/test/java/com/tools3000/android/sync/HeartbeatPolicyTest.kt`：覆盖心跳超时判定、`shouldAutoReconnect` 与 `nextReconnectDelayMs` 有限退避上限。

## 验收标准

- `./gradlew testDebugUnitTest assembleDebug` 全部通过；
- APP 启动/重开且已配对时自动拉起前台同步服务与通知栏常驻；
- 无 `WAKE_LOCK`、`WifiLock`、`AlarmManager` 息屏唤醒，息屏期间停止后台重连轮询与心跳发包；
- 亮屏/解锁或切回前台时立即探活并恢复连接、自动补齐剪贴板。

## 后续可选增强（本次不改 PC 端）

- PC 端 `src/clipboard/LanSync.cpp` 后续可补充断开时的 `WSAGetLastError()` / close code 日志，以及同一 `deviceId` 重连时主动清理旧僵尸连接。
