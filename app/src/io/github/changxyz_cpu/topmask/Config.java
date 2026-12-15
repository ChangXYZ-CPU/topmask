package io.github.changxyz_cpu.topmask;

import android.content.Context;
import android.content.SharedPreferences;

/** 挡板配置 + 三个可保存预设：一个挡板 + 左/中/右三个独立留空洞。 */
public final class Config {
    private static final String PREF = "shangyin_cfg";

    static final class Hole {
        boolean on;
        int x;   // 左洞=距最左，右洞=距最右，中洞忽略
        int y;   // 距顶部
        int w;   // 宽
        int h;   // 高
    }

    /** 一组可保存/应用的预设参数（不含总开关）。 */
    static final class Preset {
        boolean has;
        int color = 0xFF000000;
        int alpha = 255;
        int height = 220;
        final Hole L = new Hole();
        final Hole C = new Hole();
        final Hole R = new Hole();
    }

    boolean enabled = false;
    int color = 0xFF000000;   // 默认纯黑
    int alpha = 255;          // 255=纯黑
    int height = 220;         // 挡板高度

    final Hole L = new Hole();
    final Hole C = new Hole();
    final Hole R = new Hole();

    final Preset[] presets = { new Preset(), new Preset(), new Preset() };

    Config() {
        L.on = false; L.x = 0; L.y = 60; L.w = 120; L.h = 100;
        C.on = false; C.x = 0; C.y = 60; C.w = 160; C.h = 100;
        R.on = true;  R.x = 0; R.y = 60; R.w = 140; R.h = 100;
    }

    private static Config instance;

    static Config get(Context c) {
        if (instance == null) instance = load(c.getApplicationContext());
        return instance;
    }

    static Config load(Context c) {
        SharedPreferences s = c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        Config x = new Config();
        x.enabled = s.getBoolean("enabled", x.enabled);
        x.color = s.getInt("color", x.color);
        x.alpha = s.getInt("alpha", x.alpha);
        x.height = s.getInt("height", x.height);
        loadHole(s, "l", x.L);
        loadHole(s, "c", x.C);
        loadHole(s, "r", x.R);
        for (int i = 0; i < 3; i++) {
            String q = "p" + i + "_";
            Preset p = x.presets[i];
            p.has = s.getBoolean(q + "has", false);
            p.color = s.getInt(q + "color", p.color);
            p.alpha = s.getInt(q + "alpha", p.alpha);
            p.height = s.getInt(q + "height", p.height);
            loadHole(s, q + "l", p.L);
            loadHole(s, q + "c", p.C);
            loadHole(s, q + "r", p.R);
        }
        return x;
    }

    private static void loadHole(SharedPreferences s, String p, Hole h) {
        h.on = s.getBoolean(p + "On", h.on);
        h.x = s.getInt(p + "X", h.x);
        h.y = s.getInt(p + "Y", h.y);
        h.w = s.getInt(p + "W", h.w);
        h.h = s.getInt(p + "H", h.h);
    }

    void save(Context c) {
        SharedPreferences.Editor e = c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit();
        e.putBoolean("enabled", enabled);
        e.putInt("color", color);
        e.putInt("alpha", alpha);
        e.putInt("height", height);
        saveHole(e, "l", L);
        saveHole(e, "c", C);
        saveHole(e, "r", R);
        for (int i = 0; i < 3; i++) {
            String q = "p" + i + "_";
            Preset p = presets[i];
            e.putBoolean(q + "has", p.has);
            e.putInt(q + "color", p.color);
            e.putInt(q + "alpha", p.alpha);
            e.putInt(q + "height", p.height);
            saveHole(e, q + "l", p.L);
            saveHole(e, q + "c", p.C);
            saveHole(e, q + "r", p.R);
        }
        e.apply();
    }

    private static void saveHole(SharedPreferences.Editor e, String p, Hole h) {
        e.putBoolean(p + "On", h.on);
        e.putInt(p + "X", h.x);
        e.putInt(p + "Y", h.y);
        e.putInt(p + "W", h.w);
        e.putInt(p + "H", h.h);
    }

    private static void copyHole(Hole from, Hole to) {
        to.on = from.on; to.x = from.x; to.y = from.y; to.w = from.w; to.h = from.h;
    }

    /** 长按：把当前参数存到第 i 个预设。 */
    void capturePreset(int i, Context c) {
        Preset p = presets[i];
        p.has = true;
        p.color = color; p.alpha = alpha; p.height = height;
        copyHole(L, p.L); copyHole(C, p.C); copyHole(R, p.R);
        save(c);
    }

    /** 短按：把第 i 个预设应用到当前参数（调用方负责 save + update）。 */
    void applyPreset(int i) {
        Preset p = presets[i];
        if (!p.has) return;
        color = p.color; alpha = p.alpha; height = p.height;
        copyHole(p.L, L); copyHole(p.C, C); copyHole(p.R, R);
    }
}
