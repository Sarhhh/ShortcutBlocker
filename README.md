# ShortcutBlocker

**只在指定 App 处于前台时屏蔽系统级快捷键**（Win/Meta 键、Alt+Tab 等）——为 Moonlight 等远程串流场景设计。  
适配 **HyperOS 4 / Android 17 / 小米平板 8 Pro (piano)**：LSPosed 模块 + 独立设置 App（无需 KernelSU WebUI）。

## 组成

| 目录 | 说明 |
|---|---|
| `lsposed/` | ShortcutBlocker LSPosed 模块源码（`com.example.shortcutblocker`，scope `system`） |
| `settings-app/` | 独立白名单设置 App 源码（`com.example.shortcutblocker.settings`） |
| `release/ShortcutBlocker.apk` | 已签名、可安装的 LSPosed 模块 APK |
| `release/ShortcutBlockerSettings.apk` | 已签名、可安装的白名单设置 APK |
| `docs/hook_design.md` | HyperOS4 快捷键拦截链路静态分析（类/方法/签名/返回值语义） |
| `lsposed/REPORT.md` | 实现、安装、验证报告 |

## 用法

1. 安装 `release/ShortcutBlocker.apk`：LSPosed 启用，**作用域勾「系统框架 / system」**，重启。
2. 安装 `release/ShortcutBlockerSettings.apk`，打开：
   - 首次弹出“获取已安装的应用信息”→ 允许（始终允许）；
   - 首次保存时 KernelSU 弹“超级用户”→ 允许（App 用 `su` 写配置，仅此用途）。
3. 在列表里勾选需要的应用（可搜索、显示系统应用），点 **保存**，约 1 秒生效，无需重启。
4. 顶部勾选 **“不在桌面显示（隐藏桌面图标）”**：隐藏桌面图标（activity-alias 禁用）。
   隐藏后重新打开：系统设置 → 应用 → ShortcutBlocker 设置 → 打开，或 `adb shell am start -n com.example.shortcutblocker.settings/.MainActivity`。
5. 白名单 App 在前台时：Win/Meta、Alt+Tab 不触发系统 Dock / 最近任务，按键直接传给 App；非白名单前台则完全原样。

配置：`/data/adb/shortcut_blocker/config.txt`（每行一个包名）；同时写 `/data/system/shortcut_blocker_config.txt` 和 `/data/local/tmp/shortcut_blocker_config.txt` 镜像（/data/adb 是 0700 root:root，system_server 读不了）。设置 App 保存时直接写镜像，重启后仍有效。

## 实现概要（HyperOS4）

- 主 hook：`com.android.server.input.KeyGestureController.interceptKeyBeforeDispatching(IBinder, KeyEvent, int): long` → 白名单前台时 `setResult(0L)`（NOT_CONSUMED，放行）。
- 配套：`KeyGestureController.interceptKeyBeforeQueueing` → `false`；`MiuiPhoneWindowManager.interceptKeyBeforeQueueing` → `1`（ACTION_PASS_TO_USER）。
- 保底：`BaseMiuiPhoneWindowManager.interceptKeyBeforeDispatching` → `false`；`PhoneWindowManager.interceptKeyBeforeDispatching` → `false`；`BaseMiuiPhoneWindowManager.handleMetaKey` → `null`。
- 前台包名：`ActivityTaskManager.getService().getFocusedRootTaskInfo().topActivity.getPackageName()`（带 200ms 短缓存）。
- 非白名单：所有 hook 直接返回，不改变任何返回值，原系统行为完全不变。
- 详见 `docs/hook_design.md`。

## 构建

- `lsposed/build.ps1`：PowerShell 构建脚本（javac → D8 → aapt2 → jarsigner），引用 `$env:JAVA_HOME`、`$env:ANDROID_JAR`、`$env:R8_JAR`、`$env:AAPT2`（按本机环境设置）。
- `settings-app` 同样用 javac → D8 → aapt2 → jarsigner 手动构建（命令见源码旁说明）。

## 参考

- [CwithW/MiuiPadMeta](https://github.com/CwithW/MiuiPadMeta) — 早期 MIUI/Android12 的 Meta 键与 Alt-Tab hook 思路
- [sothx/mipad-magic-window](https://github.com/sothx/mipad-magic-window) — 早期 KernelSU WebUI JS API 参考（已不需要）

## 状态

仅在本人设备（OS4.0.6.0.XPYCNXM, piano）实机验证：白名单前台 `input keyevent 117`（Meta）、`input keycombination 57 61`（Alt+Tab）已确认下发给 App；非白名单行为不变。其余系统快捷键依赖同一判定。
