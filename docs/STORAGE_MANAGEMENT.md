# Tools3000-Android 本地存储占用统计与安全清理说明

## 背景

- 接收到的图片落盘在 `Pictures/Tools3000/`，其他文件落盘在 `Download/Tools3000/`（API < 29 为应用外置目录同名子目录）；
- 应用内更新下载的安装包缓存在 `cache/updates/`，下载过程临时文件为 `cache/dl_*.tmp`；
- 此前互传页「移除」「清空」仅删除数据库记录，未提供磁盘占用统计与本地文件清理能力。

## 安全边界

1. **绝不误删用户原有文件**：`direction == "send"` 的发送记录禁止删除本地源文件；
2. **目录白名单过滤**：仅扫描与清理 `Pictures/Tools3000`、`Download/Tools3000` 及本应用私有缓存目录（`cache/updates` 与 `cache/dl_*.tmp`），Android 10+ 走 `MediaStore` + `RELATIVE_PATH` 二次校验；
3. **异常安全**：单条删除捕获 `SecurityException` 与 I/O 异常，不影响其余条目统计与清理；
4. **明确文案区分**：互传页「清空」改为「清空记录」，避免误导用户以为已清理磁盘文件。

## 改动文件清单

- `docs/STORAGE_MANAGEMENT.md`
- `app/src/main/java/com/tools3000/android/data/StorageManager.kt`
- `app/src/main/java/com/tools3000/android/data/db/Daos.kt`
- `app/src/main/java/com/tools3000/android/data/AppRepository.kt`
- `app/src/main/java/com/tools3000/android/feature/settings/SettingsScreen.kt`
- `app/src/main/java/com/tools3000/android/feature/transfer/TransferScreen.kt`
- `app/src/main/java/com/tools3000/android/ToolsAppShell.kt`
- `app/src/test/java/com/tools3000/android/data/StorageCleanupPolicyTest.kt`

## 验证方式

- `./gradlew testDebugUnitTest assembleDebug` 全部通过；
- 检查 `git status -sb` 与 `git diff --stat`。
