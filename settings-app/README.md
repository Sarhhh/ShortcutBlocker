# ShortcutBlocker 设置 App (WebView)

`com.example.shortcutblocker.settings` — 独立 APK，完全复用原 KernelSU WebUI 的 index.html（assets/index.html，深色卡片式界面），不再需要 KernelSU WebUI 模块。

- WebView + `addJavascriptInterface(..., "ksu")` 模拟 KernelSU 的 window.ksu：exec(command, options, cbName)（走 su）、getPackagesInfo(namesJson)、toast、isDesktopVisible/setDesktopVisible。
- 原 WebUI 的界面/功能完整保留：搜索、显示系统应用、全选/清空/刷新、应用图标、点击保存；另外在工具栏同款式加了「不在桌面显示（隐藏桌面图标）」复选框（禁用 .Launcher activity-alias）。
- 保存：su 写 /data/adb/shortcut_blocker/config.txt，并镜像 /data/system/ /data/local/tmp（644 system:system，供 system_server 读）。
- 首次打开需允许「获取已安装的应用信息」；首次保存需 KernelSU 允许超级用户（只用于写 config）。
