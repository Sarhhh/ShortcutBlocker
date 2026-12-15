# ShortcutBlocker 设置 App

`com.example.shortcutblocker.settings` — 白名单设置界面（独立 APK，不需要 KernelSU WebUI）。

- `src/com/example/shortcutblocker/settings/MainActivity.java`：列表（搜索/显示系统应用）、勾选、保存、`不在桌面显示（隐藏桌面图标）`。
- `AndroidManifest.xml`：MainActivity（无 launcher filter）+ `.Launcher` activity-alias（桌面入口，可被程序禁用）。
- `release/ShortcutBlockerSettings.apk`：已签名的构建产物。

功能：
- `保存` 通过 `su -c` 写 `/data/adb/shortcut_blocker/config.txt`，并同步 `/data/system/shortcut_blocker_config.txt`、`/data/local/tmp/shortcut_blocker_config.txt`（644 system:system，供 system_server 读）。
- 勾选「不在桌面显示（隐藏桌面图标）」= 禁用 `.Launcher` activity-alias（`PackageManager.setComponentEnabledSetting`）；隐藏后可用 `adb shell am start -n com.example.shortcutblocker.settings/.MainActivity` 或 系统设置→应用→ShortcutBlocker 设置→打开 重新进入。
- 首次打开需要允许「获取已安装的应用信息」权限；首次保存会请求 KernelSU 超级用户（仅用于写 config 文件）。

构建：javac 编译 → D8 生成 classes.dex → aapt2 link（`-I framework-res.apk`）→ 加 dex → jarsigner。产物为 `release/ShortcutBlockerSettings.apk`。
