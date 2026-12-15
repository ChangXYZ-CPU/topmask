package io.github.changxyz_cpu.topmask;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

/** 设置界面：纯代码构建，零 layout 资源。多窗口 + 左中右三洞 + 三个预设。 */
public final class MainActivity extends Activity {
    private Config cfg;
    private boolean uiBuilding = true;
    private Button master;              // 一整条开关
    private final Button[] presetBtns = new Button[3];

    /** 服务侧改变开关状态（三击关闭 / 点通知开启）时回同步界面。 */
    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (OverlayService.ACT_STATE.equals(i.getAction())) {
                cfg = Config.get(MainActivity.this);
                applyMaster(cfg.enabled);
            }
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        cfg = Config.get(this);
        ScrollView sv = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, pad);
        sv.addView(root, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(sv);

        title(root, "上隐");

        // 权限（只留按钮，去掉会滞后的状态文字）
        button(root, "检查/开启悬浮窗权限").setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { requestOverlay(); }
        });

        // 总开关：一整条，开/关两色
        master = new Button(this);
        master.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));
        master.setTextSize(16);
        master.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean on = !cfg.enabled;
                cfg.enabled = on; cfg.save(MainActivity.this);
                applyMaster(on);
                if (on) startOverlay(); else update();
                toast(on ? "已开启" : "已关闭");
            }
        });
        root.addView(master);
        applyMaster(cfg.enabled);

        // 三个预设：短按应用，长按保存当前参数
        section(root, "预设（短按应用，长按保存当前参数）");
        LinearLayout presets = new LinearLayout(this);
        presets.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(presets, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            Button pb = new Button(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.setMargins(dp(6), 0, 0, 0);
            pb.setLayoutParams(lp);
            pb.setTextSize(13);
            pb.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (!cfg.presets[idx].has) { toast("预设" + (idx + 1) + "为空，请先长按保存"); return; }
                    cfg.applyPreset(idx); cfg.save(MainActivity.this); update();
                    toast("已应用预设" + (idx + 1));
                    recreate();
                }
            });
            pb.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) {
                    cfg.capturePreset(idx, MainActivity.this);
                    refreshPresetLabels();
                    toast("当前参数已存入预设" + (idx + 1));
                    return true;
                }
            });
            presetBtns[i] = pb;
            presets.addView(pb);
        }
        refreshPresetLabels();

        // 颜色 / 透明度
        section(root, "上隐颜色 / 透明度");
        final Button colorBtn = button(root, "上隐颜色（当前 #" + hex(cfg.color) + "）");
        colorBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pickColor(colorBtn); }
        });
        final TextView[] aLbl = new TextView[1];
        aLbl[0] = seek(root, "不透明度", cfg.alpha, 0, 255, new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean u) {
                if (uiBuilding) return;
                cfg.alpha = v; cfg.save(MainActivity.this);
                aLbl[0].setText("不透明度: " + v + " （255=纯色，0=全透）"); update();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        aLbl[0].setText("不透明度: " + cfg.alpha + " （255=纯色，0=全透）");

        // 上隐高度
        section(root, "上隐高度");
        final TextView[] hLbl = new TextView[1];
        hLbl[0] = seek(root, "上隐高度", cfg.height, 0, 600, new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean u) {
                if (uiBuilding) return;
                cfg.height = v; cfg.save(MainActivity.this);
                hLbl[0].setText("上隐高度: " + v + " px"); update();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        hLbl[0].setText("上隐高度: " + cfg.height + " px");

        // 三个独立留空洞
        holeUi(root, "留空 ① 左（贴左）", cfg.L, 0);
        holeUi(root, "留空 ② 中（居中）", cfg.C, 2);
        holeUi(root, "留空 ③ 右（贴右）", cfg.R, 1);

        section(root, "说明");
        TextView tip = new TextView(this);
        tip.setText("• 双击上隐：显隐切换\n"
                + "• 三击上隐：关闭上隐");
        tip.setTextColor(0xFF777777); tip.setTextSize(12);
        root.addView(tip);

        uiBuilding = false;
        if (cfg.enabled && canOverlay()) startOverlay();
    }

    @Override protected void onStart() {
        super.onStart();
        IntentFilter f = new IntentFilter(OverlayService.ACT_STATE);
        try { registerReceiver(stateReceiver, f); } catch (Throwable ignored) {}
    }

    @Override protected void onStop() {
        try { unregisterReceiver(stateReceiver); } catch (Throwable ignored) {}
        super.onStop();
    }

    @Override protected void onResume() {
        super.onResume();
        cfg = Config.get(this);
        if (master != null) applyMaster(cfg.enabled);
        refreshPresetLabels();
    }

    private void applyMaster(boolean on) {
        master.setText(on ? "上隐已开启，点此关闭" : "上隐已关闭，点此开启");
        master.setBackgroundColor(on ? 0xFFC62828 : 0xFF607D8B); // 开=红，关=灰蓝
    }

    private void refreshPresetLabels() {
        for (int i = 0; i < 3; i++) {
            if (presetBtns[i] != null) {
                presetBtns[i].setText("预设" + (i + 1) + "\n" + (cfg.presets[i].has ? "已存" : "空"));
            }
        }
    }

    /** anchor: 0=左(距左) 1=右(距右) 2=中(居中，无水平滑块) */
    private void holeUi(LinearLayout root, String name, final Config.Hole hole, int anchor) {
        section(root, name);
        CheckBox on = check(root, "启用此留空", hole.on);
        on.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton v, boolean b) {
                if (uiBuilding) return;
                hole.on = b; cfg.save(MainActivity.this); update();
            }
        });
        if (anchor == 0) {
            holeSeek(root, hole, "距最左", hole.x, 1000, new HoleSet() {
                @Override public void set(Config.Hole h, int v) { h.x = v; }
            });
        } else if (anchor == 1) {
            holeSeek(root, hole, "距最右", hole.x, 1000, new HoleSet() {
                @Override public void set(Config.Hole h, int v) { h.x = v; }
            });
        } else if (anchor == 2) {
            // 中洞：相对屏幕中心的水平偏移，0=居中，负=左移，正=右移
            holeSeek(root, hole, "中心偏移", hole.x, -100, 100, new HoleSet() {
                @Override public void set(Config.Hole h, int v) { h.x = v; }
            });
        }
        holeSeek(root, hole, "距顶部", hole.y, 300, new HoleSet() {
            @Override public void set(Config.Hole h, int v) { h.y = v; }
        });
        holeSeek(root, hole, "宽度", hole.w, 600, new HoleSet() {
            @Override public void set(Config.Hole h, int v) { h.w = v; }
        });
        holeSeek(root, hole, "高度", hole.h, 300, new HoleSet() {
            @Override public void set(Config.Hole h, int v) { h.h = v; }
        });
    }

    private interface HoleSet { void set(Config.Hole h, int v); }

    private void holeSeek(LinearLayout root, final Config.Hole hole, String label, int val, int max, final HoleSet setter) {
        holeSeek(root, hole, label, val, 0, max, setter);
    }

    private void holeSeek(LinearLayout root, final Config.Hole hole, String label, int val,
                          final int min, int max, final HoleSet setter) {
        final TextView[] lbl = new TextView[1];
        lbl[0] = seek(root, label, val, min, max, new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean u) {
                if (uiBuilding) return;
                int real = v + min;   // SeekBar progress 从 0 起，还原真实值（中心偏移 min=-100）
                setter.set(hole, real); cfg.save(MainActivity.this);
                lbl[0].setText(label + ": " + real + " px"); update();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        lbl[0].setText(label + ": " + val + " px");
    }

    private void pickColor(final Button colorBtn) {
        final EditText in = new EditText(this);
        // 默认带上 # 前缀：Color.parseColor() 要求 '#' 开头的 #RRGGBB，
        // 裸 RRGGBB 会被当成颜色名解析而抛异常。
        in.setText("#" + hex(cfg.color));
        new android.app.AlertDialog.Builder(this)
                .setTitle("上隐颜色 #RRGGBB")
                .setView(in)
                .setPositiveButton("确定", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        try {
                            String raw = in.getText().toString().trim();
                            if (!raw.isEmpty() && raw.charAt(0) != '#') raw = "#" + raw;
                            cfg.color = Color.parseColor(raw);
                            cfg.save(MainActivity.this);
                            colorBtn.setText("上隐颜色（当前 #" + hex(cfg.color) + "）");
                            update();
                        } catch (Exception e) { toast("颜色格式错误"); }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private static String hex(int argb) { return String.format("%06X", argb & 0x00FFFFFF); }

    private void update() { send(OverlayService.ACT_UPDATE); }
    private void send(String action) {
        Intent i = new Intent(action);
        i.setPackage(getPackageName());
        try { sendBroadcast(i); } catch (Throwable ignored) {}
    }
    private void startOverlay() {
        if (!canOverlay()) { requestOverlay(); return; }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 9);
        }
        Intent i = new Intent(this, OverlayService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i);
        else startService(i);
    }
    private boolean canOverlay() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this);
    }
    private void requestOverlay() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        }
    }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    // ---- UI 辅助 ----
    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    /** 滑块行之间的间距，在原先紧贴的基础上补白，使相邻滑块距离约为原来的 1.5 倍。 */
    private static final int SEEK_GAP_DP = 10;

    private void title(LinearLayout r, String s) {
        TextView t = new TextView(this); t.setText(s); t.setTextSize(19); t.setTextColor(0xFF222222);
        t.setPadding(0, 0, 0, dp(6)); r.addView(t);
    }
    private void section(LinearLayout r, String s) {
        TextView t = new TextView(this); t.setText("— " + s + " —"); t.setTextSize(13); t.setTextColor(0xFF3F51B5);
        t.setPadding(0, dp(14), 0, dp(6)); r.addView(t);
    }
    private Button button(LinearLayout r, String s) {
        Button b = new Button(this); b.setText(s); r.addView(b); return b;
    }
    private CheckBox check(LinearLayout r, String s, boolean on) {
        CheckBox c = new CheckBox(this); c.setText(s); c.setChecked(on); r.addView(c); return c;
    }
    private TextView seek(LinearLayout r, String label, int val, int min, int max, SeekBar.OnSeekBarChangeListener l) {
        TextView t = new TextView(this); t.setTextColor(0xFF444444);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(SEEK_GAP_DP); r.addView(t, tlp);
        SeekBar s = new SeekBar(this); s.setMax(max - min); s.setProgress(val - min);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r.addView(s, slp);
        s.setOnSeekBarChangeListener(l); return t;
    }
}
