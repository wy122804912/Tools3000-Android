# 密码库「密码分类」与「文件导入密码」双端统一规范

> 本文档先在 `Tools3000-Android` 落地实施。待桌面端 `Tools3000` 完成当前上游 `v1.7.22 / v1.7.23` 合并与编译后，按本规范补齐桌面端实现。

## 1. 分类字段设计（`category`）

- **字段名与默认值**：`category: String = ""`（空串表示「未分类」）。
- **向后兼容**：
  - 旧版 `passwords.vault`、旧版备份 JSON 及缺失 `category` 的条目，反序列化自动按 `""` 处理。
  - 桌面端 `LanSyncVaultBackup.cpp` 已以 Windows DPAPI 原样加密保存与回传备份 JSON，无需修改即可完整保留 `category`、`pinned`、`hidden`。
- **校验边界**：
  - 首尾空白自动 `trim()`；
  - UTF-8 字节长度 ≤ `64`；
  - 禁止包含 `\t`、`\r`、`\n`、`\u0000`；
  - 禁止包含对应条目的密码明文（`!category.contains(secret)`），防止把密码误填进分类。
- **预置快捷分类**：`工作`、`生活`、`金融`、`社交`、`服务器`、`游戏`（用户可自由输入任意自定义分类）。

## 2. 双端通用文件导入规范

- **安全上限**：
  - 单文件大小上限：`4 MiB`（`4 * 1024 * 1024` 字节）；
  - 单次最大解析/导入条目数：`5000` 条；
  - 跳过原因与报错信息**严禁包含任何密码明文**。
- **支持格式（自动识别，自动剥离 UTF-8 BOM）**：
  1. **Tools3000 JSON**：根对象含 `entries` 数组，字段别名：`description`/`name`/`title`/`label`、`secret`/`password`/`pass`、`category`/`folder`/`group`/`tag`、`pinned`、`hidden`。
  2. **Bitwarden JSON**：根对象含 `items` 数组，自动解析 `folders` 的 `id -> name` 映射；提取 `login.password` 非空的条目，描述拼接 `name` 与 `login.username`，`pinned` 取 `favorite`。
  3. **通用 JSON 数组**：根为 `[...]`，按上述字段别名提取。
  4. **Chrome / Edge CSV**（含 `url` 与 `password` 表头）：`name` 为空时自动回退取 `url` 域名，存在 `username` 时拼为 `标题 (用户名)`；若含 `folder`/`category` 则一并导入。
  5. **Bitwarden CSV**（含 `login_password` 表头）：`folder` → 分类，`favorite` → 置顶，`name`（+`login_username`）→ 描述，`login_password` → 密码。
  6. **通用带表头 CSV**（大小写无关，识别密码列 `password`/`secret`/`pass`/`密码`/`口令`）：支持中英文列名映射（`分类`/`分组`、`描述`/`标题`/`名称`、`用户名`/`账号`、`置顶`、`隐藏`）。
  7. **无表头简单 CSV**：2 列按 `(描述, 密码)`，3 列按 `(分类, 描述, 密码)`。
- **去重与落盘规则**：
  - 按 `(description, matchTag)`（与密码内容 HMAC-SHA256 指纹绑定）去重，已存在条目计入 `duplicateCount` 不重复写入；
  - 对无分类条目可选应用用户指定的「默认分类」；
  - 零新增时不写盘、不递增 `revision`；有新增时一次性原子写盘并递增 `revision`；
  - 导入预览仅展示格式、数量、异常脱敏原因及前 5 条的**描述与分类**，绝不展示密码明文；
  - 导入成功后提示用户删除原明文文件。

## 3. 桌面端后续对接要点

桌面端 `Tools3000` 合并与编译完成后，复用本规范对齐：
- `PasswordVault.h/.cpp` 的 `Entry` 与 `passwords.dpapi` 索引新增可选 `category`（缺省 `""`）、`pinned`、`hidden`；
- 复用同一套 JSON / RFC 4180 CSV 列名与安全上限（4 MiB / 5000 条）实现 `PasswordImportParser`；
- `PasswordDialog` 新增分类筛选与文件导入入口（使用进程外文件选择器避免触犯 `Rule-H1-InprocShellLoader` 门禁）。

## 4. 本次手机端修改文件清单

- 新增：`docs/PASSWORD_VAULT_CATEGORY_IMPORT.md`
- 新增：`app/src/main/java/com/tools3000/android/feature/vault/PasswordImportParser.kt`
- 新增：`app/src/test/java/com/tools3000/android/feature/vault/PasswordImportParserTest.kt`
- 修改：`app/src/main/java/com/tools3000/android/feature/vault/PasswordVaultModels.kt`
- 修改：`app/src/main/java/com/tools3000/android/feature/vault/PasswordVaultStore.kt`
- 修改：`app/src/main/java/com/tools3000/android/feature/vault/PasswordVaultScreen.kt`
- 修改：`app/src/test/java/com/tools3000/android/feature/vault/PasswordVaultStoreTest.kt`
