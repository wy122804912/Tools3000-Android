# Tools3000-Android MVP 架构与协议设计

> 版本：v0.1 Draft
> 状态：设计基线（M1 已落地，M2 桌面端联动待实施）
> 关联桌面端：`D:\project\Tools3000`（本阶段**不修改**桌面端任何源码）

---

## 一、项目定位与边界

### 1.1 定位
`Tools3000-Android` 是桌面端 Tools3000 的 **Android 原生伴侣与轻工具箱**，使用 **Kotlin + Jetpack Compose** 独立仓库开发，与桌面端解耦演进。

### 1.2 使用前提与网络边界
- 面向**个人自用**，目标设备为单台或多台已配对的 Windows Tools3000 电脑。
- **公司 / 家庭局域网优先**（如 `192.168.3.*`），**外出时自动回落至 OpenVPN 内网地址**；**零第三方云服务依赖**，不引入 Tailscale 或公网中继服务器。
- 局域网自动发现要求手机与电脑位于同一二层子网；若存在跨子网或公司 Wi-Fi AP 隔离，自动回退到已保存的局域网 IP 或 OpenVPN 固定地址。

### 1.3 MVP 范围（5 大核心能力）
1. 剪贴板实时同步
2. 文件 / 图片互传
3. 扫码 / 二维码
4. JSON / 编解码 / 时间戳
5. 拍照 OCR 发电脑

### 1.4 明确不在 MVP 范围内的项
- 全局热键、窗口管理、鼠标手势、Hosts / 环境变量编辑、NTFS 文件检索、大文件文本 Diff、复杂宽表编辑。
- 公网多租户云账号体系、密码库同步、密码生成器结果同步。

---

## 二、视觉与交互规范（1:1 贴合 Tools3000）

所有颜色与排版令牌直接对齐桌面端已核验源码：
- 颜色与材质：`Tools3000/src/ui_gpui/gpui_host/src/theme_bridge.rs`
- 排版规范：`Tools3000/src/ui_gpui/gpui_host/src/typography.rs`

### 2.1 三套表面主题

| 主题 | 适用模式 | 页面底色 | 次级容器 | 卡片背景 | 悬浮/按压 | 细描边 | 主文字 | 次文字 | 辅文字 |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **纯净瓷纸 (Studio Alabaster)** | 浅色（默认） | `#F2F3F5` | `#FAFAFA` | `#FFFFFF` | `#F4F4F5` | `#D8DCE6` | `#18181B` | `#52525B` | `#71717A` |
| **曜石工坊 (Obsidian Atelier)** | 深色（默认） | `#0E1014` | `#13151B` | `#1A1D25` | `#222631` | `#363D4E` / `#2B303E` | `#F4F4F6` | `#A8ACB8` | `#787D8C` |
| **护眼暖纸 (Warm Editorial)** | 浅色 | `#EFECE4` | `#F6F3EC` | `#FFFDF9` | `#F0EBE1` | `#DDD5C8` | `#2F281F` | `#5C5347` | `#847A6D` |
| **护眼暖纸 (Warm Editorial)** | 深色 | `#171410` | `#1F1B16` | `#28231D` | `#322C24` | `#3F372D` | `#F5F0E8` | `#BDB3A6` | `#8F8579` |

> 说明：桌面端 `theme_bridge.rs` 中还包含 Windows 11 DWM 专用的云母/亚克力材质；Android 端无对应 DWM 合成器，因此直接落地上述 3 套高对比实体表面主题，并在顶部胶囊与底部栏使用轻微半透模糊/描边模拟一致层次感。

### 2.2 六款宝石强调色（浅色 / 深色）

| 名称 | 标识 | 浅色主色 | 深色主色 |
| :--- | :--- | :--- | :--- |
| 宝石蓝（默认） | `blue` | `#2563EB` | `#3B82F6` |
| 冰川青 | `cyan` | `#0891B2` | `#06B6D4` |
| 紫罗兰 | `violet` | `#7C3AED` | `#8B5CF6` |
| 翡翠绿 | `mint` | `#059669` | `#10B981` |
| 琥珀金 | `amber` | `#D97706` | `#F59E0B` |
| 珊瑚红 | `coral` | `#E11D48` | `#F43F5E` |

### 2.3 排版、数字与图标红线
- **零 Emoji 红线**：界面状态徽章、提示标签、导航、正文和空态中严禁使用 Unicode 彩色 Emoji，统一使用 **Lucide 风格矢量图标**。
- **字重底线**：常规 UI 文本字重 `>= 500 Medium`（正文 `500`，标题与强调 `600 SemiBold` / `700 Bold`），避免细体在移动端与高分屏上发虚。
- **字号阶梯**（对齐桌面端 5 档阶梯并在移动端按 `sp` 适配）：辅文 `12sp`、正文 `13~14sp`、卡片标题 `15sp`、页面与弹窗标题 `17sp`、大标题与关键数值 `20sp`；行高均不低于 `1.4x`。
- **等宽对齐数字**：时间戳、IP 地址、端口号、传输速度、文件大小、版本号统一开启 OpenType `tnum`（`fontFeatureSettings = "tnum"`）。
- **代码胶囊**：JSON 片段、编解码结果、哈希值、Token 与设备指纹使用等宽字体（`monospace`）+ 细描边圆角胶囊/卡片容器展示。

### 2.4 导航与信息架构
- **顶部全局栏**：当前页面标题 + **全局连接状态胶囊**（单行紧凑显示：`局域网直连` / `OpenVPN` / `离线队列 (N)` / `未配对`，点击可查看设备详情与手动重连/切路）。
- **底部 4 Tab 导航**：
  1. `剪贴板`：实时历史列表、搜索、筛选（全部/文本/颜色/置顶）、一键复制、备注、推送新文本。
  2. `互传`：发送文件/图片、接收历史、传输队列与进度条。
  3. `工具箱`：JSON / 编解码 / 时间戳 / 二维码生成与扫码 / 拍照 OCR 快捷入口卡片。
  4. `设备与设置`：已配对电脑、候选地址池、主题材质、6 款强调色、自动复制策略、保存目录与隐私规则。
- **悬浮快捷操作（FAB）**：提供高频直达入口（`扫码` / `拍照 OCR`），避免跨多层 Tab 操作。

---

## 三、局域网 + OpenVPN 双通道与互相发现协议（Protocol v1）

### 3.1 设计原则
- **按身份认设备，不按 IP 认设备**：配对后以 `deviceId` + 公钥指纹作为唯一身份，电脑在公司 DHCP 切换 `192.168.3.x` IP 或切到 OpenVPN 网段后无需重新配对。
- **局域网优先，OpenVPN 自动回落**：同一 Wi-Fi 下不经过 VPN 或外网，保证最低延迟与最大传输速率。
- **幂等增量与防回环**：所有同步条目具有全局唯一 ID、来源设备 ID、逻辑版本 `rev` 与 `contentHash`。

### 3.2 局域网互相发现（双保险）
1. **主力：mDNS（DNS-SD）**
   - 桌面端 Tools3000 广播服务类型：`_tools3000._tcp.local`
   - TXT 记录仅包含脱敏元数据：`v=1`、`deviceId=<uuid>`、`name=<pc-name>`、`port=<tcp-port>`、`fp=<pubkey-sha256-prefix>`（**严禁广播任何密钥或配对码**）。
   - Android 端使用系统原生 `NsdManager` 监听该服务类型，发现后立即更新对应已配对电脑的局域网候选地址。
2. **兜底：UDP 子网广播**
   - 当部分路由器或 Windows 防火墙拦截 mDNS 多播（`224.0.0.251:5353`）时，手机向当前子网广播地址（如 `192.168.3.255`）发送轻量探测包：
     ```json
     {"t":"discover","v":1,"deviceId":"<target-or-*>","nonce":"<hex>"}
     ```
   - 桌面端收到后单播回复自身 `deviceId`、设备名、服务端口、公钥指纹与 `nonce`。

### 3.3 多地址候选池与自动切路
手机端为每台已配对电脑维护有序候选地址池：
1. **最新 mDNS / UDP 发现的局域网地址**（如 `192.168.3.52:18300`，探测超时 `300~500ms`）
2. **上次成功连接过的局域网地址**（防止广播被拦截时丢失直连能力）
3. **用户配置/配对记录的 OpenVPN 固定地址**（如 `10.8.0.10:18300` 或内网固定 IP，探测超时 `1500ms`）

触发重探的时机：
- 监听 `ConnectivityManager.NetworkCallback`（Wi-Fi ↔ 5G、VPN 连接/断开、IP 变更）
- WebSocket 心跳超时或断开
- 用户点击顶部连接状态胶囊手动重连

### 3.4 配对与安全
1. **扫码配对**：桌面端设置页展示一次性配对二维码（有效期建议 2 分钟，一次性消费）：
   ```json
   {
     "v": 1,
     "deviceId": "pc-uuid",
     "name": "WORK-PC",
     "hosts": ["192.168.3.52", "10.8.0.10"],
     "port": 18300,
     "pairCode": "8-char-random",
     "pubKey": "<base64-x25519-pub>",
     "fp": "<sha256-prefix>"
   }
   ```
2. **密钥协商与存储**：
   - 手机扫码后向桌面端 `/api/v1/pair` 提交自身 `deviceId`、设备名、`pairCode` 与 X25519 公钥。
   - 双方完成 **X25519** 密钥协商并通过 HKDF-SHA256 派生会话主密钥。
   - Android 端使用 **Android Keystore** 保护存储设备私钥与派生密钥；桌面端使用 DPAPI / 现有受保护存储机制落盘。
3. **加密传输**：
   - 应用层报文采用 **AES-256-GCM**（随机 96-bit nonce + AAD 绑定协议版本、方向与消息序号）做端到端加密，并附带设备身份校验与防重放序号。
   - 若后续扩展至 HTTPS/WSS 自签证书，可结合二维码中的公钥指纹执行证书钉扎（Pinning）。
4. **主机防火墙与权限边界**：
   - Windows 防火墙仅放行私有网络（`Private`）及 OpenVPN 虚拟网卡网段，严禁默认对公共网络开放端口。
   - 同步服务默认关闭，需用户在桌面端显式开启。

### 3.5 通信信道设计

| 信道 | 路径 | 用途 | 说明 |
| :--- | :--- | :--- | :--- |
| **WebSocket** | `/ws/v1` | 双向实时事件推送 | 剪贴板新增/置顶/备注/删除、文件可下载通知、ACK、30s 心跳 |
| **HTTP GET** | `/api/v1/health` | 轻量探测 | 校验 `deviceId`、协议版本与通道延迟 |
| **HTTP POST** | `/api/v1/pair` | 首次扫码配对 | 校验一次性 `pairCode` 并完成公钥交换 |
| **HTTP GET** | `/api/v1/sync/delta?sinceRev=<n>` | 断线增量补齐 | 断网重连后拉取缺失的变更记录 |
| **HTTP POST** | `/api/v1/files` | 文件/图片流式上传 | 分块或流式上传，带 `SHA-256`、`fileName`、`mimeType`、`size` |
| **HTTP GET** | `/api/v1/files/{id}` | 文件/图片流式下载 | 支持断点续传与哈希校验 |

WebSocket 业务事件示例（解密后载荷）：
```json
{
  "type": "clipboard.upsert",
  "msgId": "msg-uuid",
  "originDeviceId": "pc-uuid",
  "rev": 1024,
  "sentAtMs": 1766640000000,
  "payload": {
    "id": "item-uuid",
    "kind": "text",
    "text": "hello tools3000",
    "contentHash": "<sha256>",
    "pinned": false,
    "note": "",
    "deleted": false
  }
}
```

### 3.6 防回环与离线队列
1. **防回环忽略窗口**：
   - 任一端将远端推来的文本写入本地系统剪贴板前，先将该条目的 `contentHash` 写入本地内存忽略表（TTL `3s`）。
   - 系统剪贴板监听回调触发时，若命中忽略表则直接丢弃，不重新向对端回发，彻底杜绝 `手机 -> 电脑 -> 手机` 无限循环。
2. **离线 `outbox` 队列**：
   - 手机在无局域网且未连 OpenVPN 时点击“发送到电脑”（包括分享菜单、快捷磁贴、OCR 结果），内容先写入 Room 的 `outbox` 表，顶部状态胶囊显示 `离线队列 (N)`。
   - 一旦重连成功，按 `createdAtMs` 顺序幂等补推（服务端按 `msgId` / `contentHash` 去重），收到 ACK 后出队。

### 3.7 隐私红线（与 Tools3000 严格一致）
- **绝不进入同步通道**：密码库记录、密码生成器结果、本地敏感文件路径列表。
- 桌面端复用剪贴板 Rust 内核的密码过滤回调（`t3k_clip_set_password_filter` / `t3k_clip_password_hidden`），受保护条目在源头即被排除。

---

## 四、5 大 MVP 功能详细设计

### 4.1 剪贴板实时同步
- **列表与管理**：支持关键词搜索（正文 + 备注）、类型筛选（全部 / 文本 / 颜色 / 置顶）、置顶切换、备注编辑、按 `contentHash` 去重。
- **电脑 -> 手机**：
  - `ForegroundService` 维持低功耗 WebSocket 长连接与 30s 心跳，挂静音常驻通知。
  - 收到电脑新复制条目时更新通知摘要，并提供 **「复制」Action 按钮**（点击直接写入手机系统剪贴板，无需打开 App 主界面）。
  - 提供“自动展示通知 / 仅静默入历史”设置开关。
- **手机 -> 电脑**（规避 Android 10+ 后台禁读剪贴板限制）：
  - **下拉快捷磁贴（`TileService`）**：点击后拉起全透明无动画极速 Activity，前台瞬间读取剪贴板、推送（或入离线队列）并自动 `finish()`，约 0.2s 完成。
  - **系统分享菜单（`ACTION_SEND`）**：在任意 App 选中文本/链接直接分享至「发送到 Tools3000 电脑」。
  - **App 内手动发送**：输入框发送，或打开 App 时一键读取当前系统剪贴板并推送。

### 4.2 文件 / 图片互传
- **发送入口**：`互传` 页多选文件/图片（`ActivityResultContracts.OpenMultipleDocuments` / `PickMultipleVisualMedia`）及系统分享菜单 `ACTION_SEND` / `ACTION_SEND_MULTIPLE`。
- **传输策略**：走 HTTP 流式上传/下载，避免大文件阻塞 WebSocket 实时通道；支持实时进度百分比、取消与失败重试；传输完成双向校验 SHA-256。
- **接收处理**：
  - Android 端保存到用户指定目录（默认 `Download/Tools3000` 或 `Pictures/Tools3000`），提供一键打开与分享；图片支持一键复制或预览。
  - 桌面端保存到配置目录并在通知/互传记录中展示。
- **安全边界**：默认单文件上限可配置（如 500 MB），文件名做路径穿越清洗（禁止 `..` 与绝对路径）。

### 4.3 扫码 / 二维码
- **扫码（CameraX + ML Kit Barcode Scanning）**：
  - 自动识别类型并分发动作：
    - `Tools3000 配对二维码` -> 弹出设备确认卡，一键完成配对；
    - `URL` -> 打开浏览器 / 复制 / 一键发电脑；
    - `Wi-Fi` -> 展示 SSID 与密码，支持复制；
    - `纯文本` -> 展示、复制、直接推送到电脑剪贴板或送入 JSON/编解码工具。
  - 支持从相册图片识别二维码。
- **二维码生成（ZXing Core）**：
  - 支持手动输入文本或一键读取当前剪贴板/历史条目生成二维码。
  - 支持保存至相册、系统分享，以及亮底高对比展示（深色模式下二维码卡片仍保持白底静区以确保扫码成功率）。

### 4.4 JSON / 编解码 / 时间戳
全部在手机本地离线运算，支持一键复制与一键发电脑剪贴板：
- **JSON**：
  - 格式化（2 / 4 空格缩进）、压缩、转义/去转义。
  - 语法校验并高亮/定位错误行列。
  - 轻量节点树折叠展开浏览（支持复制单个键值）。
- **编解码**：
  - Base64（标准 / URL-Safe）编解码。
  - URL 编解码。
  - JWT 解码（分段解析 Header / Payload，自动格式化 `iat` / `nbf` / `exp` 并标识是否过期）。
  - Unicode (`\uXXXX`) 编解码。
  - 哈希计算：MD5、SHA-1、SHA-256。
- **时间戳**：
  - 实时显示当前 Unix 秒级与毫秒级时间戳（开启 `tnum`，一键复制）。
  - 时间戳 ↔ 本地时间 / UTC 时间互转（自动识别 10 位秒级 / 13 位毫秒级）。
  - 快捷偏移预设（今天 0 点、±1 小时、±1 天、±7 天）。

### 4.5 拍照 OCR 发电脑
- **采集入口**：CameraX 拍照（支持对焦、闪光灯）与相册选图，可选简单裁剪框聚焦目标文字区域。
- **识别引擎**：Google ML Kit 中文离线文本识别（`com.google.mlkit:text-recognition-chinese`），支持中英混排、离线可用。
- **结果处理**：
  - 识别文本放入可编辑文本框，支持全选/手动修改/拼接多段识别结果。
  - 提供两个主操作按钮：**「复制」** 与 **「发到电脑剪贴板」**；后者在离线时自动进入 `outbox` 队列，也可直接送入 JSON/编解码工具继续处理。

---

## 五、桌面端 Tools3000 最小增量改动蓝图（暂未实施）

本轮设计阶段**不改动** `D:\project\Tools3000` 内任何文件。后续进入 M2 实施时，遵循最小修改原则：

1. **直接复用现有剪贴板 Rust FFI**（已核验存在于 `src/clipboard/ClipboardRustFfi.h`）：
   - `t3k_clip_drive_index()`：读取本地条目索引与逻辑版本
   - `t3k_clip_drive_export(uint64_t id)`：导出单条非受保护内容
   - `t3k_clip_drive_deleted()`：读取删除墓碑列表
   - `t3k_clip_drive_apply(entry_json, device, deleted, sync_pin)`：写入远端变更并保留来源设备标识
   - 继续沿用 `t3k_clip_set_password_filter` / `t3k_clip_password_hidden`，确保敏感密码绝不外发。
2. **新增独立 `lan_sync` 模块**（不侵入现有 `DriveSync` 逻辑）：
   - 默认开关**关闭**，按需启用。
   - 负责：TCP HTTP/WS 服务（默认端口 `18300`，可配置）、mDNS 广播与 UDP 探测应答、扫码配对与密钥管理、防回环忽略表、文件接收目录与清理策略。
3. **最小 UI 增量**：
   - 仅在桌面端设置页「同步与备份」分区新增一个折叠卡片（开关、端口、接收目录、配对二维码、已配对手机列表与解绑按钮），并同步补齐所需词条。

---

## 六、Android 工程技术栈与目录结构

### 6.1 技术栈选型
- **语言与 UI**：Kotlin + Jetpack Compose + Material 3（完全覆盖自定义 Tools3000 ColorScheme & Typography）
- **异步与状态**：Kotlin Coroutines + Flow + ViewModel
- **本地存储**：Room（剪贴板历史、互传记录、离线 `outbox`、已配对设备元信息）+ Preferences DataStore（主题、强调色、同步偏好）
- **密钥保护**：Android Keystore + EncryptedSharedPreferences / Tink（按实际依赖版本选型）
- **网络与同步**：OkHttp（HTTP 流式上传下载 + WebSocket 长连接）+ Android `NsdManager`（mDNS）+ `DatagramSocket`（UDP 探测）
- **相机、扫码与 OCR**：CameraX + ML Kit Barcode Scanning + ML Kit Text Recognition Chinese + ZXing Core（二维码生成）
- **图标**：Lucide 矢量图标（VectorDrawable / ImageVector），严禁 Emoji

### 6.2 分包结构

```text
app/src/main/java/com/tools3000/android/
├── Tools3000App.kt                 # Application 初始化与依赖装配
├── MainActivity.kt                 # 主界面宿主、底部 4 Tab 路由与 Share Intent 入口
├── theme/
│   ├── Tools3000Palette.kt         # 瓷纸 / 曜石 / 暖纸 + 6 款宝石强调色令牌
│   ├── Tools3000Typography.kt      # 字号/字重/tnum/monospace 排版令牌
│   └── Tools3000Theme.kt           # Compose Theme 与状态栏/导航栏适配
├── data/
│   ├── db/                         # Room Database / DAO / Entity (Clip, Transfer, Outbox, Device)
│   ├── prefs/                      # DataStore 偏好设置
│   └── crypto/                     # Android Keystore 密钥管理与 AES-256-GCM 封装
├── sync/
│   ├── SyncProtocol.kt             # Protocol v1 报文定义与序列化
│   ├── DiscoveryManager.kt         # mDNS (NsdManager) + UDP 子网广播发现
│   ├── EndpointResolver.kt         # 候选地址池、探测优先级与 NetworkCallback 切换
│   ├── SyncClient.kt               # OkHttp WebSocket + HTTP 流式文件传输
│   ├── EchoGuard.kt                # 写入系统剪贴板防回环忽略表
│   └── SyncRepository.kt           # 对外统一同步门面、增量合并与 outbox 补推
├── service/
│   ├── SyncForegroundService.kt    # 静音常驻通知、WS 保活与「复制」Action
│   ├── QuickSendTileService.kt     # 下拉快捷磁贴入口
│   └── QuickSendActivity.kt        # 透明极速 Activity（读取剪贴板即发即退）
└── feature/
    ├── clipboard/                  # 剪贴板列表、搜索、置顶、备注与详情页
    ├── transfer/                   # 文件/图片选择、传输进度、历史列表
    ├── qr/                         # 扫码识别（配对/通用）与二维码生成
    ├── devtools/                   # JSON / 编解码 / 时间戳工具页
    ├── ocr/                        # 拍照/选图 OCR 与一键发电脑
    └── settings/                   # 设备配对管理、主题材质、强调色、同步策略
```

---

## 七、分阶段实施里程碑与验证清单

### M1：Android 工程脚手架 + 离线核心工具
- 搭建 Gradle / Kotlin / Compose 工程结构，完成 Tools3000 3 套表面主题 + 6 款强调色 + 排版令牌与 Lucide 图标集。
- 落地底部 4 Tab 壳层与顶部连接状态胶囊占位。
- 完成全部可离线独立验证的工具：
  - JSON 格式化 / 压缩 / 校验 / 折叠树
  - Base64 / URL / JWT / Unicode / MD5 / SHA-256
  - 时间戳实时显示与双向转换
  - 二维码生成与 CameraX 扫码识别
  - CameraX 拍照 / 相册选图离线中英文 OCR
- **验证点**：单元测覆盖 JSON/编解码/JWT/时间戳转换；真机安装验证深浅色/暖纸与 6 色热切换、零 Emoji、离线可用。

### M2：桌面端同步网关 + 配对发现 + 剪贴板双向实时同步
- 在桌面端 `Tools3000` 增量落地 `lan_sync` 模块（复用 `ClipboardRustFfi.h`，默认关闭）。
- 完成扫码配对、X25519 密钥协商、AES-256-GCM 加解密、mDNS + UDP 发现与候选地址池自动切路。
- 完成剪贴板实时双向推送、防回环忽略表、Room `outbox` 离线补推、常驻通知一键复制与下拉快捷磁贴。
- **验证点**：
  - 同局域网（如 `192.168.3.*`）延迟、DHCP 模拟换 IP 无需重新配对；
  - 断开局域网切 OpenVPN 自动重连并补推离线队列；
  - 双向复制无回环死循环；
  - 桌面端受保护密码条目不出现在手机端。

### M3：文件 / 图片互传 + 系统分享集成 + 打包验收
- 完成 HTTP 流式文件/图片双向传输、进度条、取消重试、SHA-256 校验与保存目录管理。
- 接入系统 `ACTION_SEND` / `ACTION_SEND_MULTIPLE`（文本/链接/图片/文件直发电脑）以及拍照 OCR 结果直发电脑剪贴板。
- 完成真机联调（公司 Wi-Fi ↔ 5G + OpenVPN 切换）、弱网断连恢复与 Release/Debug APK 打包。
