# ShortcutBlocker

**只在指定 App 处于前台时屏蔽系统级快捷键**（Win/Meta 键、Alt+Tab 等）——为 Moonlight 等远程串流场景设计。  
适配 **HyperOS 4 / Android 17 / 小米平板 8 Pro (piano)**。**只有一个 APK**：LSPosed hook 和白名单设置界面在同一个 APK 里。

## 组成

| 目录 | 说明 |
|---|---|
| `lsposed/` | 唯一 APK 的源码：LSPosed 模块 `com.example.shortcutblocker` + `SettingsActivity`（WebView 设置界面）+ `assets/index.html` |
| `release/ShortcutBlocker.apk` | 已签名、可安装的同一个 APK（LSPosed 模块 + 设置界面） |
| `docs/hook_design.md` | HyperOS4 快捷键拦截链路静态分析 |
| `lsposed/REPORT.md` | 实现、安装、验证报告 |

## 用法（一个 APK）

1. 安装 `release/ShortcutBlocker.apk`；LSPosed 启用，**作用域勾「系统框架 / system」**，重启。
2. 桌面会出现 **ShortcutBlocker** 图标（`com.example.shortcutblocker/.SettingsLauncher` → `.SettingsActivity`）；点开就是原来的白名单 WebUI 页面。
   - 首次打开允许「获取已安装的应用信息」；首次保存 KernelSU 请求超级用户 → 允许（只用来写 config）。
   - 搜索/显示系统应用/全选/清空/刷新、勾选应用 → 保存，约 1 秒生效，无需重启。
   - 工具栏的 **「不在桌面显示（隐藏桌面图标）」**：勾选即禁用桌面图标（`.SettingsLauncher` activity-alias）。
     隐藏后恢复入口：`adb shell am start -n com.example.shortcutblocker/.SettingsActivity`，或系统设置→应用→ShortcutBlocker→打开。
3. 白名单 App 在前台时 Win/Meta、Alt+Tab 不触发系统 Dock / 最近任务，按键直接给 App；非白名单原样。

配置：`/data/adb/shortcut_blocker/config.txt`（每行一个包名）；保存时同时写 `/data/system/shortcut_blocker_config.txt`、`/data/local/tmp/shortcut_blocker_config.txt` 镜像（/data/adb 是 0700 root:root，system_server 读不了）。

## 实现概要（HyperOS4）

- 主 hook：`com.android.server.input.KeyGestureController.interceptKeyBeforeDispatching(IBinder, KeyEvent, int): long` → 白名单前台时 `setResult(0L)`（NOT_CONSUMED，放行）。
- 配套：`KeyGestureController.interceptKeyBeforeQueueing` → `false`；`MiuiPhoneWindowManager.interceptKeyBeforeQueueing` → `1`（ACTION_PASS_TO_USER）。
- 保底：`BaseMiuiPhoneWindowManager.interceptKeyBeforeDispatching` → `false`；`PhoneWindowManager.interceptKeyBeforeDispatching` → `false`；`BaseMiuiPhoneWindowManager.handleMetaKey` → `null`。
- 前台包名：`ActivityTaskManager.getService().getFocusedRootTaskInfo().topActivity.getPackageName()`（200ms 短缓存）。
- 设置界面：WebView 加载原 KernelSU WebUI 的 index.html，`addJavascriptInterface(..., "ksu")` 模拟 `window.ksu`（exec 走 su、getPackagesInfo、toast、隐藏桌面图标）。
- 详见 `docs/hook_design.md`。

## 参考

- [CwithW/MiuiPadMeta](https://github.com/CwithW/MiuiPadMeta) — 早期 MIUI/Android12 的 Meta 键与 Alt-Tab hook 思路

## 状态

仅在本人设备（OS4.0.6.0.XPYCNXM, piano）实机验证：白名单前台 `input keyevent 117`（Meta）、`input keycombination 57 61`（Alt+Tab）已确认下发给 App；非白名单行为不变。其余系统快捷键依赖同一判定。
