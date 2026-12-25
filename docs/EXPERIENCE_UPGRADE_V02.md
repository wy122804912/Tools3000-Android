# Tools3000-Android 体验升级设计说明（纯 Android 端）

## 范围说明

本次仅修改 `Tools3000-Android` 仓库，**不改动桌面端 `Tools3000` 源码**，不新增第三方 Gradle 依赖，不修改 `versionCode` / `versionName`。

涵盖 4 项纯 Android 端体验升级：
1. **互传页图片体验升级**：异步缩略图（内存 LRU 缓存）、全屏双指缩放预览、一键复制图片到 Android 剪贴板。
2. **多电脑目标快捷切换**：持久化首选 `activeDeviceId`、顶部状态胶囊多设备快捷切换弹窗、设置页「当前目标」标识与切换、移除当前设备自动断连并回退。
3. **剪贴板智能卡片 + 回前台轻提示 + 通知栏打开链接**：本地识别 URL / JSON / JWT / 时间戳 / 颜色 / 验证码并提供一键动作；窗口获焦时轻提示系统剪贴板新内容；电脑推送包含 HTTP(S) 链接的通知新增「打开」按钮。
4. **Android 系统划词菜单（`ACTION_PROCESS_TEXT`）**：提供「发到 Tools3000」（透明极速秒发）与「Tools3000 解析」（智能路由至 JSON / JWT / 时间戳 / 编解码工具）。

## 关键设计

### 1. 多电脑目标选择
- `SettingsDataStore` 新增 `activeDeviceId` 持久化字段。
- `SyncProtocol.kt` 提供纯函数 `selectTargetDevice(devices, activeDeviceId)`：过滤掉 `protectedSecret` 为空的占位记录，优先命中 `activeDeviceId`，不存在时回退首个有效设备，空列表返回 `null`。
- `SyncEngine.pairWithQr` 配对成功后自动将该设备设为当前目标并断开旧连接重连。
- `SyncEngine.selectActiveDevice` / `handleDeviceRemoved` 负责平滑断开旧 WebSocket 并切换到新目标或清空首选目标。
- 顶部状态胶囊在有效已配对设备数 `>= 2` 时显示 `${deviceName} · ${channel}`，点击弹出切换弹窗；单台设备保持原跳转行为。

### 2. 互传图片缩略图、全屏预览与复制
- `AndroidClipboardHelper.copyImage` 在 `Dispatchers.IO` 将源图片（兼容 `content://` 与 `file://`）拷贝到 `cacheDir/shared/clip_copy_*.ext`（清理旧的 `clip_copy_*` 临时文件），通过 `FileProvider`（`shared_cache`）生成受保护 URI 写入系统剪贴板。
- `StorageManager` 将 `cacheDir/shared/clip_copy_*` 纳入 `tempCacheBytes` 统计与 `clearAppCaches()` 清理。
- `TransferImageComponents.kt` 使用 `LruCache<String, ImageBitmap>(40)` 缓存缩略图；API 28+ 采用 `ImageDecoder`（强制 `ALLOCATOR_SOFTWARE` 防硬件位图崩溃），API 26-27 回退 `BitmapFactory` 采样解码。
- 全屏预览弹窗支持双指缩放（`1f..4f`）、平移、双击重置，以及「复制图片 / 分享 / 送去 OCR」快捷动作。

### 3. 剪贴板智能识别与安全边界
- `ClipboardSmartDetector` 纯 Kotlin 实现（无 Android 框架依赖），按以下优先级识别：
  1. **颜色**：HEX 色值 -> 展示 `RGB(r, g, b)`。
  2. **JWT**：3 段 `.` 分隔且 `CodecEngine.decodeJwt` 成功 -> 展示过期/有效状态。
  3. **JSON**：`{...}` / `[...]` 且 `JsonEngine.format` 成功 -> 展示对象/数组提示。
  4. **时间戳**：10 位/13 位数字且位于 `2000-01-01` ~ `2100-01-01` -> 展示格式化本地时间。
  5. **URL**：仅匹配 `http://` / `https://`（剥离末尾中文标点/括号/引号），严格拒绝 `javascript:`、`file:`、`intent:` 等非 HTTP(S) 协议。
  6. **验证码**：纯 4~8 位数字，或含 `验证码` / `校验码` / `动态码` / `verification code` / `otp` 等关键词并提取相邻 4~8 位数字。
- 回前台剪贴板检测在 `MainActivity.onWindowFocusChanged(hasFocus = true)` 触发，比对最新历史条目 hash 与已提示/忽略 hash，并避开 `echoGuard` 回环窗口。
- 通知栏收到含 HTTP(S) 链接的推送时额外提供「打开」Action，使用独立 `requestCode` 避免与「复制」冲突。

### 4. 系统划词菜单
- `ProcessTextSendActivity`（`label="发到 Tools3000"`）：透明无历史记录 Activity，读取 `EXTRA_PROCESS_TEXT`，若同步已开启且已配对则确保 `SyncForegroundService` 启动，推送后 Toast 提示并立即销毁。
- `MainActivity` 通过 `activity-alias` `.ProcessTextInspectAlias`（`label="Tools3000 解析"`）接收 `ACTION_PROCESS_TEXT`，按 `ClipboardSmartDetector.detect` 自动路由至 JSON / JWT / 时间戳 / 编解码工具。

## 修改文件清单

- 新增：`docs/EXPERIENCE_UPGRADE_V02.md`
- 新增：`app/src/main/java/com/tools3000/android/feature/transfer/TransferImageComponents.kt`
- 新增：`app/src/main/java/com/tools3000/android/feature/clipboard/ClipboardSmartDetector.kt`
- 新增：`app/src/main/java/com/tools3000/android/service/ProcessTextSendActivity.kt`
- 新增：`app/src/test/java/com/tools3000/android/feature/clipboard/ClipboardSmartDetectorTest.kt`
- 新增：`app/src/test/java/com/tools3000/android/sync/TargetDeviceSelectionTest.kt`
- 修改：`app/src/main/java/com/tools3000/android/data/prefs/SettingsDataStore.kt`
- 修改：`app/src/main/java/com/tools3000/android/sync/SyncProtocol.kt`
- 修改：`app/src/main/java/com/tools3000/android/sync/SyncEngine.kt`
- 修改：`app/src/main/java/com/tools3000/android/data/AndroidClipboardHelper.kt`
- 修改：`app/src/main/java/com/tools3000/android/data/StorageManager.kt`
- 修改：`app/src/main/java/com/tools3000/android/feature/transfer/TransferScreen.kt`
- 修改：`app/src/main/java/com/tools3000/android/feature/devtools/CodecToolScreen.kt`
- 修改：`app/src/main/java/com/tools3000/android/feature/devtools/TimestampToolScreen.kt`
- 修改：`app/src/main/java/com/tools3000/android/feature/clipboard/ClipboardScreen.kt`
- 修改：`app/src/main/java/com/tools3000/android/feature/settings/SettingsScreen.kt`
- 修改：`app/src/main/java/com/tools3000/android/service/SyncForegroundService.kt`
- 修改：`app/src/main/java/com/tools3000/android/MainActivity.kt`
- 修改：`app/src/main/java/com/tools3000/android/ToolsAppShell.kt`
- 修改：`app/src/main/AndroidManifest.xml`

## 验证方式

1. `./gradlew testDebugUnitTest`
2. `./gradlew assembleDebug`
3. `git status -sb` 与 `git diff --check`（核对仅改动 Android 仓库，无空白错误，无 Unicode Emoji）
