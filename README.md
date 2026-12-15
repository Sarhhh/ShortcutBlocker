# ShortcutBlocker

**只在指定 App 处于前台时屏蔽系统级快捷键**（Win/Meta 键、Alt+Tab 等）——为 Moonlight 等远程串流场景设计。  
适配 **HyperOS 4 / Android 17 / 小米平板 8 Pro (piano)**；LSPosed 模块 + KernelSU WebUI 配置页。

## 组成

| 目录 | 说明 |
|---|---|
| `lsposed/` | ShortcutBlocker LSPosed 模块源码（`com.example.shortcutblocker`，scope `system`） |
| `ksu-webui/` | KernelSU 模块 + WebUI 页面（模块 id `shortcut_blocker_ui`） |
| `release/ShortcutBlocker.apk` | 已签名、可安装的 LSPosed 模块 APK |
| `release/shortcut_blocker_ksu.zip` | 可刷入的 KernelSU 模块 zip（内含 webroot） |
| `docs/hook_design.md` | HyperOS4 快捷键拦截链路的完整静态分析（类/方法/签名/返回值语义） |
| `lsposed/REPORT.md` | 实现、安装、验证报告 |

## 用法

1. 安装 `release/ShortcutBlocker.apk`：LSPosed 启用，**作用域勾「系统框架 / system」**，重启。
2. KernelSU 管理器 → 模块 → 从本地安装 → `release/shortcut_blocker_ksu.zip` → 重启。
3. KernelSU 管理器 → 模块 → **ShortcutBlocker 白名单 WebUI → 打开 WebUI** → 勾选应用 → 保存（约 1 秒生效，无需重启）。
4. 白名单应用在前台时：按 Win/Meta 或 Alt+Tab 不再触发系统 Dock / 最近任务，按键直接传给 App；切到非白名单应用则原样。

配置：`/data/adb/shortcut_blocker/config.txt`（每行一个包名，`#` 注释）。  
因 `/data/adb` 是 0700 root:root（system_server 读不到），KSU 模块会把它镜像到 `/data/system/shortcut_blocker_config.txt` 供 hook 读取。

## 实现概要（HyperOS4）

- 主 hook：`com.android.server.input.KeyGestureController.interceptKeyBeforeDispatching(IBinder, KeyEvent, int): long` → 白名单前台时 `setResult(0L)`（NOT_CONSUMED，放行）。
- 配套：`KeyGestureController.interceptKeyBeforeQueueing` → `false`；`MiuiPhoneWindowManager.interceptKeyBeforeQueueing` → `1`（ACTION_PASS_TO_USER）。
- 保底：`BaseMiuiPhoneWindowManager.interceptKeyBeforeDispatching` → `false`；`PhoneWindowManager.interceptKeyBeforeDispatching` → `false`；`BaseMiuiPhoneWindowManager.handleMetaKey` → `null`。
- 前台包名：`ActivityTaskManager.getService().getFocusedRootTaskInfo().topActivity.getPackageName()`（带 200ms 短缓存）。
- 非白名单：所有 hook 直接返回，不改变任何返回值，原系统行为完全不变。
- 详见 `docs/hook_design.md`。

## 构建

`lsposed/build.ps1` 是 PowerShell 构建脚本（javac → D8 → aapt2 → jarsigner），其中引用的 Android Studio / gradle 缓存工具路径需按本机环境调整。  
`ksu-webui/build_zip.py` 用于生成 WebUI 的 KernelSU 模块 zip。

## 参考

- [CwithW/MiuiPadMeta](https://github.com/CwithW/MiuiPadMeta) — 早期 MIUI/Android12 的 Meta 键与 Alt-Tab hook 思路
- [sothx/mipad-magic-window](https://github.com/sothx/mipad-magic-window) — KernelSU WebUI 的 JS API 参考

## 状态

仅在本人设备（OS4.0.6.0.XPYCNXM, piano）实机验证：白名单前台 `input keyevent 117`（Meta）、`input keycombination 57 61`（Alt+Tab）已确认下发给 App；非白名单行为不变。其余系统快捷键依赖同一判定。
