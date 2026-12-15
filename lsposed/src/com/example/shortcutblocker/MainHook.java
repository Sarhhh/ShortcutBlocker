// SPDX-License-Identifier: GPL-3.0-only
// Based on CwithW/MiuiPadMeta (GPL-3.0) — see NOTICE.
package com.example.shortcutblocker;

import android.content.ComponentName;
import android.os.IBinder;
import android.os.SystemClock;
import android.view.KeyEvent;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * ShortcutBlocker - LSPosed module (system_server scope).
 *
 * When the foreground app's package name is listed in the whitelist, system
 * keyboard shortcuts (Win/Meta key, Alt+Tab, ...) are not intercepted by the
 * system and are passed to the app instead.  When the foreground app is not
 * whitelisted the module leaves every result untouched.
 *
 * Whitelist: /data/adb/shortcut_blocker/config.txt (UTF-8, one package per
 * line, blank lines / lines starting with '#' ignored).  Because /data/adb is
 * 0700 root:root, two world-readable mirrors are also consulted:
 *   /data/system/shortcut_blocker_config.txt
 *   /data/local/tmp/shortcut_blocker_config.txt
 */
public class MainHook implements IXposedHookLoadPackage {

    private static final String TAG = "ShortcutBlocker";

    private static final String[] CONFIG_PATHS = new String[]{
            "/data/adb/shortcut_blocker/config.txt",
            "/data/system/shortcut_blocker_config.txt",
            "/data/local/tmp/shortcut_blocker_config.txt"
    };

    private static final long WHITELIST_TTL_MS = 1000L;
    private static final long FG_TTL_MS = 200L;

    private static final Object WL_LOCK = new Object();
    private static volatile Set<String> sWhitelist = Collections.emptySet();
    private static volatile String sWhitelistSource = null;
    private static volatile long sWhitelistLoadedAt = 0L;
    private static volatile String sWhitelistDiag = "";

    private static final Object FG_LOCK = new Object();
    private static volatile String sFgPkg = null;
    private static volatile String sFgVia = null;
    private static volatile long sFgAt = -1L;

    private static final Set<String> sLoggedOnce = Collections.synchronizedSet(new HashSet<String>());

    // ---------------------------------------------------------------------
    // Entry point
    // ---------------------------------------------------------------------

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) throws Throwable {
        try {
            if (lp == null) return;
            boolean system = "system".equals(lp.packageName)
                    || "android".equals(lp.packageName)
                    || "system".equals(lp.processName);
            if (!system) return;

            XposedBridge.log(TAG + ": handleLoadPackage pkg=" + lp.packageName
                    + " process=" + lp.processName + " loader=" + lp.classLoader);

            hookAll(lp.classLoader);
            XposedBridge.log(TAG + ": hook install finished");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": FATAL handleLoadPackage: " + t);
        }
    }

    private static void hookAll(ClassLoader cl) {
        Class<?> base = findClass("com.android.server.policy.BaseMiuiPhoneWindowManager", cl);
        if (base != null) {
            hookInterceptBeforeDispatching(base, "BaseMiuiPhoneWindowManager");
            hookHandleMetaKey(base);
        } else {
            logOnce("noclass.BaseMiuiPhoneWindowManager",
                    "class not found: com.android.server.policy.BaseMiuiPhoneWindowManager");
        }

        Class<?> pwm = findClass("com.android.server.policy.PhoneWindowManager", cl);
        if (pwm != null) {
            hookInterceptBeforeDispatching(pwm, "PhoneWindowManager");
        } else {
            logOnce("noclass.PhoneWindowManager",
                    "class not found: com.android.server.policy.PhoneWindowManager");
        }

        Class<?> miui = findClass("com.android.server.policy.MiuiPhoneWindowManager", cl);
        if (miui != null) {
            hookMiuiPhoneWindowManagerQueueing(miui);
        } else {
            logOnce("noclass.MiuiPhoneWindowManager",
                    "class not found: com.android.server.policy.MiuiPhoneWindowManager");
        }

        Class<?> kgc = findClass("com.android.server.input.KeyGestureController", cl);
        if (kgc != null) {
            hookKeyGestureController(kgc);
            hookKeyGestureControllerQueueing(kgc);
        } else {
            logOnce("noclass.KeyGestureController",
                    "class not found: com.android.server.input.KeyGestureController");
        }
    }

    // ---------------------------------------------------------------------
    // Hooks
    // ---------------------------------------------------------------------

    private static void hookInterceptBeforeDispatching(Class<?> clazz, final String label) {
        try {
            XposedHelpers.findAndHookMethod(clazz, "interceptKeyBeforeDispatching",
                    IBinder.class, KeyEvent.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                if (param == null || param.args == null || param.args.length < 2) return;
                                KeyEvent ev = (KeyEvent) param.args[1];
                                if (!isShortcutEvent(ev)) return;

                                String pkg = getForegroundPackageCached();
                                boolean wl = isWhitelisted(pkg);
                                XposedBridge.log(TAG + ": HIT " + label + ".interceptKeyBeforeDispatching"
                                        + " keyCode=" + ev.getKeyCode()
                                        + " action=" + ev.getAction()
                                        + " meta=" + ev.isMetaPressed()
                                        + " alt=" + ev.isAltPressed()
                                        + " ctrl=" + ev.isCtrlPressed()
                                        + " fg=" + pkg
                                        + " via=" + sFgVia
                                        + " whitelisted=" + wl);
                                if (wl) {
                                    param.setResult(Boolean.FALSE);
                                    XposedBridge.log(TAG + ": whitelisted -> setResult(false) "
                                            + label + ".interceptKeyBeforeDispatching");
                                }
                            } catch (Throwable t) {
                                XposedBridge.log(TAG + ": ERROR in " + label
                                        + ".interceptKeyBeforeDispatching hook: " + t);
                            }
                        }
                    });
            XposedBridge.log(TAG + ": hooked " + label + ".interceptKeyBeforeDispatching");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": ERROR hooking " + label + ".interceptKeyBeforeDispatching: " + t);
        }
    }

    private static void hookHandleMetaKey(Class<?> clazz) {
        try {
            XposedHelpers.findAndHookMethod(clazz, "handleMetaKey",
                    KeyEvent.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                if (param == null || param.args == null || param.args.length < 1) return;
                                KeyEvent ev = (KeyEvent) param.args[0];
                                if (!isShortcutEvent(ev)) return;

                                String pkg = getForegroundPackageCached();
                                boolean wl = isWhitelisted(pkg);
                                XposedBridge.log(TAG + ": HIT BaseMiuiPhoneWindowManager.handleMetaKey"
                                        + " keyCode=" + ev.getKeyCode()
                                        + " action=" + ev.getAction()
                                        + " fg=" + pkg
                                        + " via=" + sFgVia
                                        + " whitelisted=" + wl);
                                if (wl) {
                                    param.setResult(null);
                                    XposedBridge.log(TAG + ": whitelisted -> setResult(null) "
                                            + "BaseMiuiPhoneWindowManager.handleMetaKey");
                                }
                            } catch (Throwable t) {
                                XposedBridge.log(TAG + ": ERROR in handleMetaKey hook: " + t);
                            }
                        }
                    });
            XposedBridge.log(TAG + ": hooked BaseMiuiPhoneWindowManager.handleMetaKey");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": ERROR hooking BaseMiuiPhoneWindowManager.handleMetaKey: " + t);
        }
    }

    private static void hookKeyGestureController(Class<?> clazz) {
        try {
            XposedHelpers.findAndHookMethod(clazz, "interceptKeyBeforeDispatching",
                    IBinder.class, KeyEvent.class, int.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                if (param == null || param.args == null || param.args.length < 2) return;
                                KeyEvent ev = (KeyEvent) param.args[1];
                                if (!isShortcutEvent(ev)) return;

                                String pkg = getForegroundPackageCached();
                                boolean wl = isWhitelisted(pkg);
                                XposedBridge.log(TAG + ": HIT KeyGestureController.interceptKeyBeforeDispatching"
                                        + " keyCode=" + ev.getKeyCode()
                                        + " action=" + ev.getAction()
                                        + " meta=" + ev.isMetaPressed()
                                        + " alt=" + ev.isAltPressed()
                                        + " ctrl=" + ev.isCtrlPressed()
                                        + " fg=" + pkg
                                        + " via=" + sFgVia
                                        + " whitelisted=" + wl);
                                if (wl) {
                                    param.setResult(Long.valueOf(0L));
                                    XposedBridge.log(TAG + ": whitelisted -> setResult(0L) "
                                            + "KeyGestureController.interceptKeyBeforeDispatching");
                                }
                            } catch (Throwable t) {
                                XposedBridge.log(TAG + ": ERROR in KeyGestureController hook: " + t);
                            }
                        }
                    });
            XposedBridge.log(TAG + ": hooked KeyGestureController.interceptKeyBeforeDispatching");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": ERROR hooking KeyGestureController.interceptKeyBeforeDispatching: " + t);
        }
    }

    private static void hookKeyGestureControllerQueueing(Class<?> clazz) {
        try {
            XposedHelpers.findAndHookMethod(clazz, "interceptKeyBeforeQueueing",
                    KeyEvent.class, int.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                if (param == null || param.args == null || param.args.length < 1) return;
                                KeyEvent ev = (KeyEvent) param.args[0];
                                if (!isShortcutEvent(ev)) return;

                                String pkg = getForegroundPackageCached();
                                boolean wl = isWhitelisted(pkg);
                                XposedBridge.log(TAG + ": HIT KeyGestureController.interceptKeyBeforeQueueing"
                                        + " keyCode=" + ev.getKeyCode()
                                        + " action=" + ev.getAction()
                                        + " fg=" + pkg
                                        + " via=" + sFgVia
                                        + " whitelisted=" + wl);
                                if (wl) {
                                    param.setResult(Boolean.FALSE);
                                    XposedBridge.log(TAG + ": whitelisted -> setResult(false) "
                                            + "KeyGestureController.interceptKeyBeforeQueueing");
                                }
                            } catch (Throwable t) {
                                XposedBridge.log(TAG + ": ERROR in KeyGestureController queue hook: " + t);
                            }
                        }
                    });
            XposedBridge.log(TAG + ": hooked KeyGestureController.interceptKeyBeforeQueueing");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": ERROR hooking KeyGestureController.interceptKeyBeforeQueueing: " + t);
        }
    }

    private static void hookMiuiPhoneWindowManagerQueueing(Class<?> clazz) {
        try {
            XposedHelpers.findAndHookMethod(clazz, "interceptKeyBeforeQueueing",
                    KeyEvent.class, int.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                if (param == null || param.args == null || param.args.length < 1) return;
                                KeyEvent ev = (KeyEvent) param.args[0];
                                if (!isShortcutEvent(ev)) return;

                                String pkg = getForegroundPackageCached();
                                boolean wl = isWhitelisted(pkg);
                                XposedBridge.log(TAG + ": HIT MiuiPhoneWindowManager.interceptKeyBeforeQueueing"
                                        + " keyCode=" + ev.getKeyCode()
                                        + " action=" + ev.getAction()
                                        + " fg=" + pkg
                                        + " via=" + sFgVia
                                        + " whitelisted=" + wl);
                                if (wl) {
                                    param.setResult(Integer.valueOf(1)); // WindowManagerPolicy.ACTION_PASS_TO_USER
                                    XposedBridge.log(TAG + ": whitelisted -> setResult(1) "
                                            + "MiuiPhoneWindowManager.interceptKeyBeforeQueueing");
                                }
                            } catch (Throwable t) {
                                XposedBridge.log(TAG + ": ERROR in MiuiPhoneWindowManager queue hook: " + t);
                            }
                        }
                    });
            XposedBridge.log(TAG + ": hooked MiuiPhoneWindowManager.interceptKeyBeforeQueueing");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": ERROR hooking MiuiPhoneWindowManager.interceptKeyBeforeQueueing: " + t);
        }
    }

    // ---------------------------------------------------------------------
    // Key classification
    // ---------------------------------------------------------------------

    private static boolean isShortcutEvent(KeyEvent ev) {
        if (ev == null) return false;
        int code = ev.getKeyCode();
        if (code == 117 || code == 118) return true; // KEYCODE_META_LEFT / KEYCODE_META_RIGHT
        if (ev.isMetaPressed()) return true;         // Win/Meta combinations
        if (ev.isAltPressed()) return true;          // Alt+Tab and other Alt combinations
        if (ev.isCtrlPressed()) return true;         // Ctrl combinations
        return false;
    }

    // ---------------------------------------------------------------------
    // Whitelist (file based, cached 1s)
    // ---------------------------------------------------------------------

    private static boolean isWhitelisted(String pkg) {
        if (pkg == null || pkg.length() == 0) return false;
        return getWhitelist().contains(pkg);
    }

    private static Set<String> getWhitelist() {
        long now = SystemClock.elapsedRealtime();
        if (now - sWhitelistLoadedAt < WHITELIST_TTL_MS && now >= sWhitelistLoadedAt) {
            return sWhitelist;
        }
        synchronized (WL_LOCK) {
            now = SystemClock.elapsedRealtime();
            if (now - sWhitelistLoadedAt < WHITELIST_TTL_MS && now >= sWhitelistLoadedAt) {
                return sWhitelist;
            }
            try {
                reloadWhitelistLocked();
            } catch (Throwable t) {
                XposedBridge.log(TAG + ": ERROR reloading whitelist: " + t);
            } finally {
                sWhitelistLoadedAt = SystemClock.elapsedRealtime();
            }
        }
        return sWhitelist;
    }

    private static void reloadWhitelistLocked() {
        StringBuilder diag = new StringBuilder();
        for (String path : CONFIG_PATHS) {
            File f = new File(path);
            try {
                FileInputStream in = new FileInputStream(f);
                Set<String> set = new HashSet<String>();
                BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                try {
                    String line;
                    boolean first = true;
                    while ((line = br.readLine()) != null) {
                        if (first && line.length() > 0 && line.charAt(0) == '\uFEFF') {
                            line = line.substring(1);
                        }
                        first = false;
                        line = line.trim();
                        if (line.length() == 0 || line.charAt(0) == '#') continue;
                        set.add(line);
                    }
                } finally {
                    try { br.close(); } catch (Throwable ignore) {}
                }

                boolean changed = !path.equals(sWhitelistSource) || !set.equals(sWhitelist);
                sWhitelist = Collections.unmodifiableSet(set);
                sWhitelistSource = path;
                sWhitelistDiag = "";
                if (changed) {
                    XposedBridge.log(TAG + ": whitelist loaded source=" + path
                            + " count=" + set.size() + " set=" + set);
                }
                return;
            } catch (Throwable t) {
                diag.append(' ').append(path).append('=').append(t.getClass().getSimpleName());
            }
        }

        boolean changed = sWhitelistSource != null || !sWhitelist.isEmpty();
        sWhitelist = Collections.emptySet();
        sWhitelistSource = null;
        if (changed) XposedBridge.log(TAG + ": whitelist cleared (no readable config)");
        String d = diag.toString();
        if (!d.equals(sWhitelistDiag)) {
            sWhitelistDiag = d;
            XposedBridge.log(TAG + ": whitelist unavailable:" + d);
        }
    }

    // ---------------------------------------------------------------------
    // Foreground package (fail-safe: returns null if unknown)
    // ---------------------------------------------------------------------

    private static String getForegroundPackageCached() {
        long now = SystemClock.elapsedRealtime();
        if (sFgAt >= 0 && now - sFgAt < FG_TTL_MS) return sFgPkg;
        synchronized (FG_LOCK) {
            now = SystemClock.elapsedRealtime();
            if (sFgAt >= 0 && now - sFgAt < FG_TTL_MS) return sFgPkg;
            String pkg = null;
            String via = null;
            try {
                Object[] r = getForegroundPackage();
                pkg = (String) r[0];
                via = (String) r[1];
            } catch (Throwable t) {
                logOnce("fg.error", "foreground lookup error: " + t);
            }
            sFgPkg = pkg;
            sFgVia = via;
            sFgAt = SystemClock.elapsedRealtime();
            return pkg;
        }
    }

    private static Object[] getForegroundPackage() {
        String p;
        // 1) ActivityTaskManager.getService().getFocusedRootTaskInfo().topActivity
        try {
            Object svc = Class.forName("android.app.ActivityTaskManager")
                    .getMethod("getService").invoke(null);
            if (svc != null) {
                Object info = Class.forName("android.app.IActivityTaskManager")
                        .getMethod("getFocusedRootTaskInfo").invoke(svc);
                p = packageFromTaskInfo(info);
                if (p != null) return new Object[]{p, "ActivityTaskManager.getFocusedRootTaskInfo"};
            }
        } catch (Throwable t) { logOnce("fg.1", "fg try1: " + t); }

        // 2) ActivityManager.getService().getFocusedRootTaskInfo()
        try {
            Object svc = Class.forName("android.app.ActivityManager")
                    .getMethod("getService").invoke(null);
            if (svc != null) {
                Object info = Class.forName("android.app.IActivityManager")
                        .getMethod("getFocusedRootTaskInfo").invoke(svc);
                p = packageFromTaskInfo(info);
                if (p != null) return new Object[]{p, "ActivityManager.getFocusedRootTaskInfo"};
            }
        } catch (Throwable t) { logOnce("fg.2", "fg try2: " + t); }

        // 3) ActivityManager.getService().getRunningTasks(1)
        try {
            Object svc = Class.forName("android.app.ActivityManager")
                    .getMethod("getService").invoke(null);
            if (svc != null) {
                Object list = Class.forName("android.app.IActivityManager")
                        .getMethod("getRunningTasks", int.class).invoke(svc, Integer.valueOf(1));
                p = firstTaskPackage(list);
                if (p != null) return new Object[]{p, "ActivityManager.getRunningTasks"};
            }
        } catch (Throwable t) { logOnce("fg.3", "fg try3: " + t); }

        // 4) ActivityTaskManager.getTasks(1) (static convenience API)
        try {
            Object list = Class.forName("android.app.ActivityTaskManager")
                    .getMethod("getTasks", int.class).invoke(null, Integer.valueOf(1));
            p = firstTaskPackage(list);
            if (p != null) return new Object[]{p, "ActivityTaskManager.getTasks"};
        } catch (Throwable t) { logOnce("fg.4", "fg try4: " + t); }

        // 5) ActivityTaskManager.getService().getTasks(1, false, false, 0)
        try {
            Object svc = Class.forName("android.app.ActivityTaskManager")
                    .getMethod("getService").invoke(null);
            if (svc != null) {
                Object list = Class.forName("android.app.IActivityTaskManager")
                        .getMethod("getTasks", int.class, boolean.class, boolean.class, int.class)
                        .invoke(svc, Integer.valueOf(1), Boolean.FALSE, Boolean.FALSE, Integer.valueOf(0));
                p = firstTaskPackage(list);
                if (p != null) return new Object[]{p, "ActivityTaskManager.getTasks(4)"};
            }
        } catch (Throwable t) { logOnce("fg.5", "fg try5: " + t); }

        return new Object[]{null, null};
    }

    private static String firstTaskPackage(Object listObj) {
        if (listObj instanceof List) {
            List<?> list = (List<?>) listObj;
            if (!list.isEmpty()) return packageFromTaskInfo(list.get(0));
        }
        return null;
    }

    private static String packageFromTaskInfo(Object info) {
        if (info == null) return null;
        try {
            Field f = info.getClass().getField("topActivity");
            Object v = f.get(info);
            if (v instanceof ComponentName) {
                String p = ((ComponentName) v).getPackageName();
                if (p != null && p.length() > 0) return p;
            }
        } catch (Throwable t) { /* ignore, try next field */ }
        try {
            Field f = info.getClass().getField("topActivityInfo");
            Object v = f.get(info);
            if (v != null) {
                Field pn = v.getClass().getField("packageName");
                Object p = pn.get(v);
                if (p instanceof String && ((String) p).length() > 0) return (String) p;
            }
        } catch (Throwable t) { /* ignore */ }
        return null;
    }

    // ---------------------------------------------------------------------
    // Small helpers
    // ---------------------------------------------------------------------

    private static Class<?> findClass(String name, ClassLoader cl) {
        if (cl != null) {
            try {
                Class<?> c = XposedHelpers.findClass(name, cl);
                if (c != null) return c;
            } catch (Throwable ignore) {}
            try { return Class.forName(name, false, cl); } catch (Throwable ignore) {}
        }
        try { return Class.forName(name); } catch (Throwable ignore) {}
        try { return Class.forName(name, false, MainHook.class.getClassLoader()); } catch (Throwable ignore) {}
        return null;
    }

    private static void logOnce(String key, String msg) {
        if (sLoggedOnce.add(key)) XposedBridge.log(TAG + ": " + msg);
    }
}
