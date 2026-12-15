# ShortcutBlocker — LSPosed 模块实现报告

日期：2026-12-16（Asia/Shanghai）
工作目录：`shortcut_blocker_module`

## 交付物

| 文件 | 说明 |
|---|---|
| `ShortcutBlocker.apk` | 可安装的已签名 APK（11509 bytes，SHA-256 `A7C7903CCAACC5B6CAA8E1976B9E1A9EA642D5078411256D604F8C5EBA23B5FD`），包名 `com.example.shortcutblocker`，versionCode 1 / versionName 1.0，minSdk 26 / targetSdk 28 |
| `src/com/example/shortcutblocker/MainHook.java` | 模块源码（legacy Xposed API，无 Gradle） |
| `build.ps1` | 完整构建脚本：javac → D8 → aapt2 compile/link → 打包 dex/assets → jarsigner |
| `build/` | 编译中间产物（stubs/classes/dex/app_unsigned.apk/shortcutblocker.keystore） |
| `logs/` | 重启后抓取的 LSPosed 日志（`lspd_modules_after_reboot.log` / `lspd_verbose_after_reboot.log`） |

## 实现概要

- 入口：`com.example.shortcutblocker.MainHook implements IXposedHookLoadPackage`。
  只处理 system_server（LSPosed 传回的 `lp.packageName` 是 `android`/processName `android`；LSPosed DB 的 scope 名是 `system`，已按 system 插入）。
- 白名单：按顺序尝试读（UTF-8，每行一个包名，trim、去 BOM、空行和 `#` 开头行忽略）：
  1. `/data/adb/shortcut_blocker/config.txt`（规范主路径）
  2. `/data/system/shortcut_blocker_config.txt`（系统镜像，**实际命中**）
  3. `/data/local/tmp/shortcut_blocker_config.txt`
  读取结果缓存 1000ms（`SystemClock.elapsedRealtime`），内容变化时打 `whitelist loaded source=... count=...` 日志。
  **原因**：设备 /data/adb 是 `drwx------ root:root (700)`，system_server (uid 1000) 无法遍历；由 KSU WebUI 的 service.sh/保存逻辑同步一份 644/system:system 的 `/data/system` 镜像，hook 读它（见 logs：`whitelist loaded source=/data/system/shortcut_blocker_config.txt`）。若所有路径都读不到 → 空表 → fail-safe 不屏蔽。
- 前台包名：`ActivityTaskManager.getService().getFocusedRootTaskInfo().topActivity.getPackageName()`（反射，已实测 `via=ActivityTaskManager.getFocusedRootTaskInfo`）；另有 ActivityManager 的 getFocusedRootTaskInfo / getRunningTasks(1)、ActivityTaskManager.getTasks(1) 等 fallback；取不到返回 null → 不屏蔽（fail-safe）。短缓存 200ms。
- 快捷键事件判定 `isShortcutEvent`：keyCode 117/118（KEYCODE_META_LEFT/RIGHT）、`isMetaPressed()`、`isAltPressed()`、`isCtrlPressed()`。
- 所有 hook 都包 try/catch + `XposedBridge.log`，日志统一前缀 `ShortcutBlocker`。

### 实际 hook 的 6 个方法（before hook，仅 whitelisted 时才 setResult）

| # | 类.方法（描述符） | whitelisted 时 setResult |
|---|---|---|
| 1 | `com.android.server.input.KeyGestureController.interceptKeyBeforeDispatching(IBinder, KeyEvent, int) : long` | `0L`（KEY_INTERCEPT_RESULT_NOT_CONSUMED）— dispatch 总闸，最关键 |
| 2 | `com.android.server.input.KeyGestureController.interceptKeyBeforeQueueing(KeyEvent, int) : boolean` | `false` |
| 3 | `com.android.server.policy.MiuiPhoneWindowManager.interceptKeyBeforeQueueing(KeyEvent, int) : int` | `1`（WindowManagerPolicy.ACTION_PASS_TO_USER） |
| 4 | `com.android.server.policy.BaseMiuiPhoneWindowManager.interceptKeyBeforeDispatching(IBinder, KeyEvent) : boolean` | `false` |
| 5 | `com.android.server.policy.PhoneWindowManager.interceptKeyBeforeDispatching(IBinder, KeyEvent) : boolean` | `false` |
| 6 | `com.android.server.policy.BaseMiuiPhoneWindowManager.handleMetaKey(KeyEvent) : void` | `null` |

（前 3 个来自 hook_design.md 的主方案，后 3 个为保底/补充；只对 isShortcutEvent 且前台白名单命中才改结果，否则原样不动。）

## 安装 / 启用状态（device adb）

- `adb push .../ShortcutBlocker.apk /data/local/tmp/ShortcutBlocker.apk` → `su -c pm install -r` → **Success**
- `pm path com.example.shortcutblocker` → `/data/app/~~d7CrqeS9zTj8_PLFOm3IQw==/com.example.shortcutblocker-TZOjgWr_5irxCszdWpOKKg==/base.apk`
- LSPosed DB `/data/adb/lspd/config/modules_config.db`（lspctl stop → 拉取 → sqlite3 插入 → push 回 chown root 600 → 删 wal/shm → reboot）：
  - `modules`: `com.example.shortcutblocker` → 上面的 apk_path
  - `modules_state`: `(com.example.shortcutblocker, user_id=0, enabled=1, scope_request_blocked=0)`
  - `scope`: `(com.example.shortcutblocker, 'system', 0)`
  - HyperCeiler 原 row 未动（仍 1 个→共 2 个模块）。
- 已 reboot；重启后 LSPosed 日志确认加载（`23:59:14`）：
  - `ShortcutBlocker: handleLoadPackage pkg=android process=android ...`
  - `ShortcutBlocker: hooked BaseMiuiPhoneWindowManager.interceptKeyBeforeDispatching`
  - `ShortcutBlocker: hooked BaseMiuiPhoneWindowManager.handleMetaKey`
  - `ShortcutBlocker: hooked PhoneWindowManager.interceptKeyBeforeDispatching`
  - `ShortcutBlocker: hooked MiuiPhoneWindowManager.interceptKeyBeforeQueueing`
  - `ShortcutBlocker: hooked KeyGestureController.interceptKeyBeforeDispatching`
  - `ShortcutBlocker: hooked KeyGestureController.interceptKeyBeforeQueueing`
  - `ShortcutBlocker: hook install finished`

## 验证结果（日志片段）

当前 whitelist：`com.limelight.qiin`（当时 `dumpsys activity activities` 的 topResumedActivity 就是 `com.limelight.qiin/com.limelight.Game`）。

1) 白名单前台 + `adb shell input keyevent 117`（KEYCODE_META_LEFT）：
```
ShortcutBlocker: whitelist loaded source=/data/system/shortcut_blocker_config.txt count=1 set=[com.limelight.qiin]
ShortcutBlocker: HIT KeyGestureController.interceptKeyBeforeQueueing keyCode=117 action=0 ... whitelisted=true
ShortcutBlocker: whitelisted -> setResult(false) KeyGestureController.interceptKeyBeforeQueueing
ShortcutBlocker: HIT MiuiPhoneWindowManager.interceptKeyBeforeQueueing keyCode=117 action=0 ... whitelisted=true
ShortcutBlocker: whitelisted -> setResult(1) MiuiPhoneWindowManager.interceptKeyBeforeQueueing
ShortcutBlocker: HIT KeyGestureController.interceptKeyBeforeDispatching keyCode=117 action=0 ... whitelisted=true
ShortcutBlocker: whitelisted -> setResult(0L) KeyGestureController.interceptKeyBeforeDispatching
```
   logcat 同时显示 `MIUIInput: ViewRootImpl windowName 'com.limelight.qiin/com.limelight.Game' ... KeyEvent { action=ACTION_DOWN, keyCode=KEYCODE_META_LEFT ... }` → 事件确实下发给 App（Moonlight 远程 Windows 弹出开始菜单，截图可见）。没有走系统快捷菜单。
2) 白名单前台 + `adb shell input keycombination 57 61`（Alt+Tab）：
   同样的 setResult 序列（keyCode=61/57），logcat `ViewRootImpl ... KEYCODE_TAB ... metaState=META_ALT_ON|META_ALT_LEFT_ON` → 交给 App；未出现 `KeyboardShortcutKeyController: onShortcutKeyReceive KEY_TAB SHOW_RECENT_APPS`（系统最近任务没有被触发）。
3) 非白名单（把 config 改成 `com.example.nobody`）：日志显示同一条链 `whitelisted=false`，**没有任何 `whitelisted -> setResult`**；原本的完整链继续走 `BaseMiuiPhoneWindowManager.interceptKeyBeforeDispatching` → `PhoneWindowManager.interceptKeyBeforeDispatching`；非白名单 Alt+Tab 时 logcat 有 `KeyboardShortcutKeyController: onShortcutKeyReceive KEY_TAB SHOW_RECENT_APPS` 并打开最近任务 → 原行为不变。测完已把三份 config 恢复为 `com.limelight.qiin`。
4) 另：白名单前台时 `MiuiPhoneWindowManager.interceptKeyBeforeQueueing` 提前返回 1，`handleMetaKey` 不再被调用（queue 层的 Meta Dock 副作用也挡掉了）。

## 未解决点 / 注意事项

- `/data/adb` 700 root:root 使 system_server 读不到主路径；必须依赖 WebUI/KSU 模块把同内容镜像到 `/data/system/shortcut_blocker_config.txt`（644 system:system）。目前该镜像存在且生效。若只写主路径没有镜像 → 读不到 → 白名单为空 → 不屏蔽（fail-safe，符合要求但功能不生效）。
- `isShortcutEvent` 把任意带 Ctrl/Alt/Meta 修饰键的事件都算 shortcut（比 Win/Meta、Alt+Tab 更宽），白名单前台时这些键都不进系统 shortcut 处理、直接给 App。若需只留 Win/Meta+Alt+Tab 可收窄该函数。
- 6 个 hook 都依赖 HyperOS 4 的本机实现（Android 17 的 `KeyGestureController` 新链路、boolean 返回）；换 ROM/版本方法签名可能不存在（此时对应 hook 只打 ERROR 日志，不影响开机）。
- 已验证 Meta 键与 Alt+Tab 两类；其它“等”的快捷键（Win+D/Win+Tab、Ctrl 组合等）未逐一实测，只靠同一判定的覆盖。
