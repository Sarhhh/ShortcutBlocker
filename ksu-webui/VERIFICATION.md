# VERIFICATION — ShortcutBlocker 白名单 WebUI

## 静态检查

- `webroot/index.html` 内联 JS：`node --check` 通过（script 19711 chars）。
- `service.sh` / `post-fs-data.sh` / `customize.sh` / `uninstall.sh`：`bash -n` 通过。
- 所有文本文件：UTF-8 无 BOM，LF 换行（CR count = 0）。
- `shortcut_blocker_ksu.zip`：`zipfile.testzip()` = None；条目全部位于 zip 根（无外层目录）：
  `module.prop` 0644, `customize.sh` 0755, `service.sh` 0755, `post-fs-data.sh` 0755,
  `uninstall.sh` 0755, `webroot/index.html` 0644, `README.md` 0644。

## 只读设备确认

- `adb -s <device> shell pm list packages -3 | wc -l` → 39；`pm list packages | wc -l` → 366；
  行格式 `package:com.tencent.mm`。
- `ls -ld /data/adb` → `drwx------ 11 root root` (700, root:root)；
  `ls -ld /data/system` → `drwxrwxr-x system system` (775)；
  `ls -ld /data/local/tmp` → `drwxrwx--x shell shell` (771)。
- 因此保存时同时写 `/data/system/shortcut_blocker_config.txt` 与
  `/data/local/tmp/shortcut_blocker_config.txt` 作 system_server 可读镜像（chmod 644 / chown system:system）。

## 浏览器 mock 冒烟（Chrome headless，mock `window.ksu`）

初始 mock config 两行：`com.tencent.mm` + `com.example.game`。页面打开后：
- `activeCount` = 2，`selectedCount` = 2，`appList` 渲染 5 个第三方 app（共 9 个 app 数据），
  `listSummary` = `显示 5 / 9 个应用 · 仅第三方应用`。
- 搜索「淘宝」→ 1 个 item；点「全选」→ selected 3。
- 点「保存」→ notice `已保存：3 个应用生效，LSPosed ShortcutBlocker 约 1 秒内读取。`；
  `ksu.toast` 收到 `["已全选当前列表 1 个","已保存"]`；mock config 变为 3 行。
- 点「清空」→ selected 0；保存 → active 0，config 变为空。
- 无 `window.ksu` 时：notice 显示「未检测到 KernelSU WebUI 接口（ksu.exec 不可用）—— 已切换为手动模式…」，
  `manualPanel` 显示、`listSummary` = 手动模式，搜索/全选等禁用。

截图：`_evidence/preview_landscape.png`（1366x768，mock 数据）。
