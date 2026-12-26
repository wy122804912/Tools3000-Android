# 手机密码库「置顶」与「隐藏不常用密码」说明

## 1. 数据模型与兼容性

- `VaultEntryMeta`、`VaultBackupEntry` 与本地加密索引 `StoredEntry` 均新增两个带默认值的布尔字段：
  - `pinned: Boolean = false`（置顶常用密码）
  - `hidden: Boolean = false`（隐藏不常用密码）
- 向后兼容：旧版 `passwords.vault` 或旧版备份 JSON 缺失 `pinned`/`hidden` 字段时，反序列化自动按 `false` 处理。
- 桌面端零改动：`Tools3000` 桌面端 `LanSyncVaultBackup.cpp` 以 Windows DPAPI 原样加密保存与回传手机备份 JSON，无需变更即可完整保留 `pinned`、`hidden` 字段。

## 2. 互斥与排序规则

- **状态互斥**：
  - 将已隐藏条目设为置顶时，自动取消其 `hidden` 状态（恢复为常用置顶）。
  - 将已置顶条目设为隐藏时，自动取消其 `pinned` 状态。
- **统一排序**：`hidden` 升序（常用在前、已隐藏在后）→ `pinned` 降序（置顶在前）→ `updatedAtMs` 降序（最近更新在前）。
- **防泄露保护不变**：隐藏的密码条目依然保留在 `PasswordVaultStore.isProtectedText` 剪贴板防泄露过滤器中，锁定态与常用态均禁止其进入剪贴板历史或同步通道。

## 3. UI 交互

- 搜索框下方提供横向胶囊筛选：`常用 (N)`（默认）、`置顶 (N)`、`已隐藏 (N)`。
- 在「常用」或「置顶」视图中搜索时，若存在匹配搜索词的已隐藏条目，列表底部显示可点击提示卡，支持一键切换至「已隐藏」视图。
- 卡片操作按钮区分明文显隐与条目归档：
  - `查看` / `收起`（控制明文展开与收起）
  - `置顶` / `取消置顶`（需验证手机通行证，1 小时免验有效期内免弹窗）
  - `隐藏条目` / `恢复常用`（需验证手机通行证；隐藏后若该条目已展开明文会立即从内存中收起）

## 4. 修改文件清单

- 新增：`docs/PASSWORD_VAULT_PIN_HIDE.md`
- 修改：`app/src/main/java/com/tools3000/android/feature/vault/PasswordVaultModels.kt`
- 修改：`app/src/main/java/com/tools3000/android/feature/vault/PasswordVaultStore.kt`
- 修改：`app/src/main/java/com/tools3000/android/feature/vault/PasswordVaultScreen.kt`
- 修改：`app/src/test/java/com/tools3000/android/feature/vault/PasswordVaultStoreTest.kt`
