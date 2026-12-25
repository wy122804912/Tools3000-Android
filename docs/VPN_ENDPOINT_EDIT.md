# Tools3000-Android 已配对设备编辑地址说明（v0.1.0-m3.2）

## 背景

在桌面端本身没有 OpenVPN 网卡、而是通过网关（如 `192.168.5.1 / 10.10.0.52`）做 TCP `18300` 端口转发的场景中：

- 扫码配对后 `vpnHost` 为空；
- 设置页「手动添加」仅能创建无配对密钥的记录（`待扫码配对`），`SyncEngine` 不会使用；
- 已配对设备卡片缺少直接编辑 `lanHost` / `vpnHost` / 端口的入口。

## 改动内容

1. `app/src/main/java/com/tools3000/android/sync/EndpointResolver.kt`：新增 `parseHostAndPort`，支持纯 IP、`IP:端口` 以及带 `http://` 等前缀的地址解析。
2. `app/src/main/java/com/tools3000/android/data/db/Daos.kt` & `AppRepository.kt`：新增 `updateEndpoints` / `updateDeviceEndpoints`，仅更新地址与端口并保留原有配对密钥。
3. `app/src/main/java/com/tools3000/android/sync/SyncEngine.kt`：重新扫码配对同 `deviceId` 时，若新二维码未含 VPN 地址则保留已有的 `vpnHost`。
4. `app/src/main/java/com/tools3000/android/feature/settings/SettingsScreen.kt` & `ToolsAppShell.kt`：在已配对设备卡片新增「编辑地址」按钮与弹窗，保存后立即触发手动重连；显示地址时避免 `IP:端口:端口` 重复拼接。
5. `app/build.gradle.kts`：升版至 `0.1.0-m3.2`（`versionCode = 6`）。
6. `app/src/test/java/com/tools3000/android/sync/EndpointResolverTest.kt`：补充 `parseHostAndPort` 单元测试。

## 验证与发布

- `./gradlew testDebugUnitTest assembleDebug` 全部通过；
- 提交并推送至 `origin/main`，发布 GitHub Release `v0.1.0-m3.2`（附 APK 与 `SHA256SUMS.txt`）。
