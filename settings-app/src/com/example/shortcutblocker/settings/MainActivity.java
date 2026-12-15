package com.example.shortcutblocker.settings;

import android.app.Activity;
import android.content.ComponentName;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

public class MainActivity extends Activity {
    private static final String CFG = "/data/adb/shortcut_blocker/config.txt";
    private static final String MIRROR = "/data/system/shortcut_blocker_config.txt";
    private static final String TMP = "/data/local/tmp/shortcut_blocker_config.txt";
    private static final Pattern PKG = Pattern.compile("^[A-Za-z0-9._]+$");

    private final Set<String> selected = new HashSet<String>();
    private final List<AppEntry> allApps = new ArrayList<AppEntry>();
    private LinearLayout listLayout;
    private EditText search;
    private CheckBox showSystem;
    private CheckBox hideIcon;
    private TextView countView;
    private SharedPreferences sp;

    static class AppEntry {
        String pkg;
        String label;
        boolean system;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        sp = getSharedPreferences("shortcutblocker_settings", MODE_PRIVATE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), dp(10), dp(12), dp(8));
        root.setBackgroundColor(Color.rgb(245, 245, 245));

        TextView title = new TextView(this);
        title.setText("ShortcutBlocker 白名单");
        title.setTextSize(22);
        title.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(title);

        countView = new TextView(this);
        countView.setTextSize(13);
        countView.setTextColor(Color.rgb(90, 90, 90));
        root.addView(countView);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setPadding(0, dp(4), 0, dp(4));
        search = new EditText(this);
        search.setHint("搜索应用名/包名");
        search.setSingleLine(true);
        top.addView(search, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        root.addView(top);

        LinearLayout checks = new LinearLayout(this);
        checks.setOrientation(LinearLayout.HORIZONTAL);
        showSystem = new CheckBox(this);
        showSystem.setText("显示系统应用");
        checks.addView(showSystem);
        hideIcon = new CheckBox(this);
        hideIcon.setText("不在桌面显示（隐藏桌面图标）");
        checks.addView(hideIcon);
        root.addView(checks);

        Button save = new Button(this);
        save.setText("保存");
        save.setAllCaps(false);
        root.addView(save);

        ScrollView sv = new ScrollView(this);
        listLayout = new LinearLayout(this);
        listLayout.setOrientation(LinearLayout.VERTICAL);
        sv.addView(listLayout);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        setContentView(root);

        hideIcon.setChecked(!isLauncherEnabled());
        hideIcon.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { setLauncherVisible(!hideIcon.isChecked()); }
        });

        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable s) { render(); }
        });
        showSystem.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { render(); }
        });
        save.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { saveConfig(); }
        });

        loadConfigThenApps();
    }

    private int dp(int v) { return (int) (getResources().getDisplayMetrics().density * v + 0.5f); }

    private String runSu(String cmd) {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String l;
            while ((l = r.readLine()) != null) sb.append(l).append('\n');
            BufferedReader e = new BufferedReader(new InputStreamReader(p.getErrorStream(), "UTF-8"));
            while (e.readLine() != null) { }
            p.waitFor();
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    private void loadConfigThenApps() {
        new Thread(new Runnable() {
            public void run() {
                String out = runSu("cat " + CFG + " 2>/dev/null; echo ---; cat " + MIRROR + " 2>/dev/null; echo ---; cat " + TMP + " 2>/dev/null");
                final Set<String> loaded = new HashSet<String>();
                for (String line : out.split("\\n")) {
                    String s = line.trim();
                    if (s.length() > 0 && !s.equals("---") && PKG.matcher(s).matches()) loaded.add(s);
                }
                final List<AppEntry> apps = loadApps();
                runOnUiThread(new Runnable() {
                    public void run() {
                        selected.clear();
                        selected.addAll(loaded);
                        allApps.clear();
                        allApps.addAll(apps);
                        render();
                    }
                });
            }
        }).start();
    }

    private List<AppEntry> loadApps() {
        List<AppEntry> list = new ArrayList<AppEntry>();
        try {
            PackageManager pm = getPackageManager();
            List<ApplicationInfo> infos = pm.getInstalledApplications(0);
            for (ApplicationInfo ai : infos) {
                AppEntry e = new AppEntry();
                e.pkg = ai.packageName;
                e.label = String.valueOf(ai.loadLabel(pm));
                e.system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                list.add(e);
            }
            Collections.sort(list, new Comparator<AppEntry>() {
                public int compare(AppEntry a, AppEntry b) {
                    int c = a.label.compareToIgnoreCase(b.label);
                    return c != 0 ? c : a.pkg.compareTo(b.pkg);
                }
            });
        } catch (Throwable t) { }
        return list;
    }

    private void render() {
        if (listLayout == null) return;
        listLayout.removeAllViews();
        String q = search.getText().toString().trim().toLowerCase();
        boolean sys = showSystem.isChecked();
        int shown = 0;
        for (final AppEntry e : allApps) {
            if (!sys && e.system) continue;
            if (q.length() > 0 && !e.label.toLowerCase().contains(q) && !e.pkg.toLowerCase().contains(q)) continue;
            CheckBox cb = new CheckBox(this);
            cb.setText(e.label + "\n" + e.pkg);
            cb.setChecked(selected.contains(e.pkg));
            cb.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                    if (checked) selected.add(e.pkg); else selected.remove(e.pkg);
                    updateCount();
                }
            });
            listLayout.addView(cb, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            shown++;
        }
        if (shown == 0) {
            TextView tv = new TextView(this);
            tv.setText("（无匹配应用）");
            listLayout.addView(tv);
        }
        updateCount();
    }

    private void updateCount() {
        countView.setText("当前已选 " + selected.size() + " 个应用（仅当这些应用在前台时屏蔽系统快捷键）");
    }

    private void saveConfig() {
        StringBuilder cmd = new StringBuilder();
        cmd.append("mkdir -p /data/adb/shortcut_blocker; : > ").append(CFG);
        for (String p : selected) {
            if (!PKG.matcher(p).matches()) continue;
            cmd.append("; echo '").append(p).append("' >> ").append(CFG);
        }
        cmd.append("; cp -f ").append(CFG).append(" ").append(MIRROR);
        cmd.append("; chmod 644 ").append(MIRROR).append("; chown system:system ").append(MIRROR).append("; restorecon ").append(MIRROR);
        cmd.append("; cp -f ").append(CFG).append(" ").append(TMP).append("; chmod 644 ").append(TMP).append("; chown system:system ").append(TMP);
        cmd.append("; chmod 644 ").append(CFG).append("; echo OK");
        String out = runSu(cmd.toString());
        if (out.contains("OK")) Toast.makeText(this, "已保存：" + selected.size() + " 个应用生效", Toast.LENGTH_SHORT).show();
        else Toast.makeText(this, "保存失败：请确认 KernelSU 已给本应用 root 权限", Toast.LENGTH_LONG).show();
    }

    private boolean isLauncherEnabled() {
        int state = getPackageManager().getComponentEnabledSetting(new ComponentName(getPackageName(), getPackageName() + ".Launcher"));
        return state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
    }

    private void setLauncherVisible(boolean visible) {
        getPackageManager().setComponentEnabledSetting(
                new ComponentName(getPackageName(), getPackageName() + ".Launcher"),
                visible ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP);
        sp.edit().putBoolean("launcher_visible", visible).apply();
        Toast.makeText(this, visible ? "桌面图标已显示" : "已隐藏桌面图标（可从系统设置→应用→ShortcutBlocker 设置→打开）", Toast.LENGTH_LONG).show();
    }
}
