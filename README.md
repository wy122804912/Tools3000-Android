# Tools3000-Android

Tools3000 桌面效率套件的 Android 原生伴侣与轻工具箱，采用 **Kotlin + Jetpack Compose** 原生技术栈开发，独立仓库维护，与桌面端 `Tools3000` 解耦。

## 定位与场景

- 面向个人自用（Android 端）
- 优先使用局域网直连（如公司 `192.168.3.*`），外出时自动切回 OpenVPN 内网地址
- 默认零第三方云服务依赖，局域网与 VPN 通道均采用设备配对与端到端加密
- 视觉规范 1:1 对齐 Tools3000（Studio Alabaster 瓷白 / Obsidian Atelier 曜石 / Warm Editorial 护眼暖纸 + 6 款宝石强调色 + 零 Emoji 矢量图标）

## MVP 核心功能

1. **剪贴板实时同步**：双向同步、搜索/置顶/备注/去重、静音常驻通知一键复制、下拉快捷磁贴即发即退、系统分享菜单接收
2. **文件 / 图片互传**：多选与分享菜单直发、流式传输与进度展示、SHA-256 校验、自动保存
3. **扫码 / 二维码**：配对二维码绑定电脑、通用扫码（URL / Wi-Fi / 文本一键发电脑）、文本与剪贴板生成二维码
4. **JSON / 编解码 / 时间戳**：JSON 格式化/压缩/校验/折叠浏览、Base64/URL/JWT/Unicode/MD5/SHA-256、时间戳实时显示与互转
5. **拍照 OCR 发电脑**：CameraX 拍照或相册选图、本地离线中英文 OCR、结果编辑后一键复制或推送到电脑剪贴板

## 目录规划

```text
Tools3000-Android/
├── docs/
│   └── MVP_DESIGN.md               # 架构、视觉令牌、同步协议与里程碑设计
└── app/
    └── src/main/java/com/tools3000/android/
        ├── theme/                  # Tools3000 表面材质、色板与排版令牌
        ├── sync/                   # mDNS/UDP 发现、多路探测、WS/HTTP 通信与加密
        ├── data/                   # Room 数据库、离线 outbox 队列、DataStore 设置
        ├── service/                # ForegroundService、TileService、透明速发 Activity
        └── feature/
            ├── clipboard/          # 剪贴板同步与详情
            ├── transfer/           # 文件/图片互传
            ├── qr/                 # 扫码与二维码生成
            ├── devtools/           # JSON / 编解码 / 时间戳
            └── ocr/                # 拍照 OCR 与发电脑
```

## 设计文档

完整设计、颜色令牌、协议报文与分阶段里程碑见：[docs/MVP_DESIGN.md](docs/MVP_DESIGN.md)
