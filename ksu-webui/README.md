# ShortcutBlocker 白名单 WebUI — KernelSU 模块

给 **ShortcutBlocker** LSPosed 模块配套的 KernelSU 模块 / WebUI：在 KernelSU 管理器里勾选
「前台时屏蔽系统快捷键」的应用。保存后，ShortcutBlocker hook 会在约 **1 秒内**读取新配置并生效。

模块 id：`shortcut_blocker_ui` · 版本：`v1.0.0` (versionCode 10000)

## 安装

1. 确认设备已安装 KernelSU（管理器里能看到模块页），并且已安装、启用了 ShortcutBlocker LSPosed 模块（作用域 `system`）。
2. 把 `shortcut_blocker_ksu.zip` 传到设备。
3. **KernelSU 管理器 → 模块 → 从本地安装** → 选择 `shortcut_blocker_ksu.zip` → 安装。
4. **重启**设备（`service.sh` / `post-fs-data.sh` 会在开机时创建配置目录和空 `config.txt`）。
5. **KernelSU 管理器 → 模块 → ShortcutBlocker 白名单 WebUI → 打开 WebUI**。
6. 勾选需要的应用（可搜索、全选、清空），点底部 **保存**，看到 toast「**已保存**」即成功。
7. 保存后 LSPosed 的 ShortcutBlocker hook 约 **1 秒内**读到新配置，**无需重启**。

也可以从 KernelSU 管理器的模块卡片点 WebUI 图标进入。

## 页面怎么用

- **顶部**：说明文字和「当前生效」数量（= `config.txt` 中有效包名个数）。
- **搜索框**：按显示名或包名过滤。
- **显示系统应用**：默认只列用户安装的第三方应用（`pm list packages -3`）；勾上后显示全部应用（`pm list packages`）。
- **全选**：选中当前筛选出的全部应用；**清空**：清空所有已选；**刷新**：重新读配置和应用列表。
- 每个应用一行：图标（`ksu://icon/<包名>`，失败回退首字母方块）、显示名、包名（若有则为版本号）。每个复选框带 `data-pkg="<包名>"`。
- **保存**：通过 `ksu.exec` 执行写配置命令；成功后原生 `ksu.toast('已保存')`，并刷新「当前生效」数量。
- 没有检测到 KernelSU WebUI 的 JS 接口（`window.ksu` / `ksu.exec`）时，自动显示**手动模式** textarea：
  每行填一个包名 → 生成 / 复制 root shell 保存命令。这个回退只在浏览器等非 KernelSU WebUI 环境出现。

## WebUI 用的 KernelSU JS API

KernelSU WebUI 的 WebView 会注入全局对象 `ksu`（即 `window.ksu` 存在时可用）。本页使用了和同工作区
`oldrom_analysis/pad_3.03.25_extracted/webroot/assets/apis-BSTwkNU5.js` 中 `Gd()` / `Zd()` / `ksu://icon` **同款的调用方式**：

### 1) 执行 shell：`ksu.exec(command, optionsJson, callbackName)`（回调式）

```js
let seq = 0;
function ksuExec(command, options = {}) {
  return new Promise((resolve) => {
    const name = `exec_callback_${Date.now()}_${seq++}`;
    window[name] = (errno, stdout, stderr) => {
      delete window[name];
      resolve({ errno, stdout, stderr });
    };
    ksu.exec(command, JSON.stringify(options), name);  // 第 3 个参数是 window 回调函数名
  });
}

const { errno, stdout } = await ksuExec('pm list packages -3');
```

- KernelSU 以 **root** 身份执行命令，完成后调用 `window[name](errno, stdout, stderr)`。
- 读配置：`await ksuExec('cat /data/adb/shortcut_blocker/config.txt')`
- 取应用列表：`await ksuExec('pm list packages')` / `await ksuExec('pm list packages -3')`（输出形如 `package:com.foo`）
- 页内 `ksuExec()` 额外做了 30 秒超时和 `delete window[name]` 清理，防止回调泄漏。

### 2) 显示名 / 版本：`ksu.getPackagesInfo(JSON.stringify(packageNames))`

```js
const infos = JSON.parse(ksu.getPackagesInfo(JSON.stringify(packageNames)));
// [{ packageName, appLabel, versionName, versionCode, ... }, ...]
```

- 包名来自上面的 `pm list packages`；`appLabel` 作为显示名，`versionName` 显示在包名后面。
- 失败或不可用时回退为只显示包名，不影响列表。
- 也尝试了新版 `ksu.pm().getPackagesInfo(...)`。

### 3) 图标：`<img src="ksu://icon/<包名>">`

KernelSU WebUI 的内置 scheme（和官方模块页面一样）；加载失败时回退首字母色块。

### 4) toast：`ksu.toast('已保存')`

保存成功后调用（同时页面自身也有 toast 文本）。

### 5) 没有 JS API 时的回退

如果 `typeof window.ksu === 'undefined'` 或没有 `ksu.exec`：页面自动切到「手动模式」textarea，手填包名（每行一个、
`^[a-zA-Z0-9._]+$` 校验），点「生成保存命令」/「复制命令」拿到要贴到 root shell 的完整命令。

## 配置文件

- 规范主路径：`/data/adb/shortcut_blocker/config.txt`
  - UTF-8 文本（无 BOM），每行一个生效包名；空文件 = 不屏蔽任何应用。
  - 空行和 `#` 开头的行会被忽略；其他不符合 `^[A-Za-z0-9._]+$` 的行会被忽略。
- 兼容镜像（`/data/adb` 是 `0700 root:root`，`system_server` 里的 LSPosed hook 进不去，故保存时同步写）：
  - `/data/system/shortcut_blocker_config.txt`（优先，`chmod 644`, `chown system:system`）
  - `/data/local/tmp/shortcut_blocker_config.txt`（`chmod 644`, `chown system:system`）
- ShortcutBlocker hook 会按顺序尝试：`/data/adb/shortcut_blocker/config.txt` →
  `/data/system/shortcut_blocker_config.txt` → `/data/local/tmp/shortcut_blocker_config.txt`，约每 1 秒按 mtime 重载。
- `service.sh` / `post-fs-data.sh` 开机时只**创建**空 `config.txt`（`[ ! -e ]` 判断，**绝不覆盖已有内容**），并把主配置同步到两个镜像。
- 每次 WebUI 保存都会重新写主文件并 `cp` 到两个镜像（不是只在 service.sh 做）。

### 保存命令模板（`buildSaveCommand()` 生成）

```sh
set -e
mkdir -p '/data/adb/shortcut_blocker'
printf '%s\n' 'com.tencent.mm' 'com.example.game' > '/data/adb/shortcut_blocker/config.txt'
chmod 644 '/data/adb/shortcut_blocker/config.txt'
cp -f '/data/adb/shortcut_blocker/config.txt' '/data/system/shortcut_blocker_config.txt' 2>/dev/null || true
chmod 644 '/data/system/shortcut_blocker_config.txt' 2>/dev/null || true
chown system:system '/data/system/shortcut_blocker_config.txt' 2>/dev/null || true
cp -f '/data/adb/shortcut_blocker/config.txt' '/data/local/tmp/shortcut_blocker_config.txt' 2>/dev/null || true
chmod 644 '/data/local/tmp/shortcut_blocker_config.txt' 2>/dev/null || true
chown system:system '/data/local/tmp/shortcut_blocker_config.txt' 2>/dev/null || true
echo __SHORTCUT_BLOCKER_SAVED__
```

- **注入安全**：写入的每个包名都先过 `^[A-Za-z0-9._]+$` 校验，不合法直接取消保存；
  拼进命令时再用单引号包裹（`shQuote()` 负责转义单引号）。`$()`、`;`、换行等都无法注入。
- 保存后会 `cat` 回读 `config.txt` 并与勾选集合比较，不一致会报错提示。

## 文件结构

| 文件 | 说明 |
| --- | --- |
| `module.prop` | KernelSU 模块信息（id=shortcut_blocker_ui） |
| `service.sh` | late_start 服务：创建目录/空配置（不覆盖已有内容）+ 同步镜像 |
| `post-fs-data.sh` | 同一套幂等逻辑，开机更早执行一次 |
| `customize.sh` | 安装时给脚本 chmod 755 |
| `uninstall.sh` | 卸载时删除两个镜像（主配置保留为用户数据） |
| `webroot/index.html` | 单文件 WebUI（内联 CSS/JS，无外部依赖，深色） |
| `shortcut_blocker_ksu.zip` | 可刷入的模块 zip（zip 根就是 module.prop） |
| `build_zip.py` | 重新生成 zip 的脚本 |
| `README.md` | 本说明 |

## 验证 / 排障

```sh
# 读主配置（root）
adb shell su -c 'cat /data/adb/shortcut_blocker/config.txt'
# 看镜像是否同步
adb shell su -c 'cat /data/system/shortcut_blocker_config.txt'
# 看目录权限
adb shell su -c 'ls -ld /data/adb/shortcut_blocker /data/system/shortcut_blocker_config.txt'
```

- 在浏览器里直接打开 `index.html` 会看到「手动模式」提示 —— 这是预期回退；请从 **KernelSU 管理器 → 模块 → 打开 WebUI** 进入。
- 保存失败：看页面顶部红字（errno / stderr）。
- 若刚安装完就打开了 WebUI，刷新一下即可；`service.sh` 在开机时已创建目录。
- 确认 LSPosed 里 ShortcutBlocker 已启用、作用域包含 system。
- 保存后不需要重启；hook 约 1 秒内重新读取。
