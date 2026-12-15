package com.local.shangyin;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.IBinder;
import android.view.Gravity;
import android.view.WindowManager;

import java.util.ArrayList;
import java.util.List;

/**
 * 多窗口挡板服务：挡板整块减去左/中/右三洞后，每个实心矩形建一个独立窗口。
 * 洞区不建窗口 -> 触摸天然穿透到底层，且不使用 FLAG_NOT_TOUCHABLE，
 * 因此不会触发 Android 12+ 的 0.8 alpha 限制，黑块保持纯黑。
 */
public class OverlayService extends Service {
    public static final String ACT_UPDATE = "com.local.shangyin.UPDATE";
    public static final String ACT_RESUME = "com.local.shangyin.RESUME";
    public static final String ACT_STOP = "com.local.shangyin.STOP";
    public static final String ACT_STATE = "com.local.shangyin.STATE"; // 服务侧改开关后通知设置页回同步
    private static final String CHANNEL = "shangyin_overlay";
    private static final int OVERLAP = 1; // 相邻块外扩像素，消除拼接缝

    private final List<BlockView> views = new ArrayList<>();
    private Config cfg;
    private int screenW = 0;
    private boolean lastEnabled = false;
    private String lastGeom = "";

    private final BlockView.Listener gestureCb = new BlockView.Listener() {
        @Override public void onGesture(int which) {
            if (which == 1) { // 双击显隐：所有块一起切绘制标志
                for (BlockView v : views) v.toggleHidden();
            } else if (which == 2) { // 三击关闭
                if (cfg != null) { cfg.enabled = false; cfg.save(OverlayService.this); }
                clearViews();
                // 通知设置页把总开关同步为关闭
                sendBroadcast(new Intent(ACT_STATE).setPackage(getPackageName()));
            }
        }
    };
    private final BlockView.TapDetector detector = new BlockView.TapDetector(gestureCb);

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if (ACT_UPDATE.equals(a)) {
                cfg = Config.get(OverlayService.this);
                applyConfig();
            } else if (ACT_RESUME.equals(a)) {
                cfg = Config.get(OverlayService.this);
                boolean was = cfg.enabled;
                if (!cfg.enabled) { cfg.enabled = true; cfg.save(OverlayService.this); }
                for (BlockView v : views) if (v.isHidden()) v.toggleHidden();
                applyConfig();
                // 点通知开启了挡板，回同步设置页开关
                if (!was) sendBroadcast(new Intent(ACT_STATE).setPackage(getPackageName()));
            } else if (ACT_STOP.equals(a)) {
                stopSelf();
            }
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        cfg = Config.get(this);
        IntentFilter f = new IntentFilter();
        f.addAction(ACT_UPDATE);
        f.addAction(ACT_RESUME);
        f.addAction(ACT_STOP);
        registerReceiver(receiver, f);
        startForegroundNotify();
    }

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        cfg = Config.get(this);
        applyConfig();
        return START_STICKY;
    }

    /** 纯颜色/透明度变化只就地重绘；几何/开关变化才重建窗口。 */
    private void applyConfig() {
        if (!cfg.enabled) { clearViews(); lastEnabled = false; lastGeom = ""; return; }
        String geom = geomKey(cfg);
        if (lastEnabled && geom.equals(lastGeom) && !views.isEmpty()) {
            for (BlockView v : views) v.setAppearance(cfg.color, cfg.alpha);
            return;
        }
        lastEnabled = true;
        lastGeom = geom;
        rebuild();
    }

    private static String geomKey(Config c) {
        return c.height + "|" + holeKey(c.L) + "|" + holeKey(c.C) + "|" + holeKey(c.R);
    }
    private static String holeKey(Config.Hole h) {
        return h.on + "," + h.x + "," + h.y + "," + h.w + "," + h.h;
    }

    private int screenWidth() {
        if (screenW > 0) return screenW;
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
        wm.getDefaultDisplay().getMetrics(dm);
        screenW = dm.widthPixels;
        return screenW;
    }

    /** 窗口 flag：绝不加 NOT_TOUCHABLE，保证纯黑 + 双击/三击手势。 */
    private int windowFlags() {
        return WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
    }

    /**
     * 重建：先 add 全部新窗口，再 remove 旧窗口，全程屏幕有覆盖，不闪。
     * 每个实心矩形一个窗口；洞区不建窗口 -> 天然穿透点击。
     */
    private void rebuild() {
        List<int[]> rects = solidRects(screenWidth(), cfg.height, cfg);
        List<BlockView> newViews = new ArrayList<>();
        List<WindowManager.LayoutParams> newLps = new ArrayList<>();
        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        for (int[] r : rects) {
            int x1 = r[0], y1 = r[1], x2 = r[2], y2 = r[3];
            int w = x2 - x1, h = y2 - y1;
            if (w < 1 || h < 1) continue;
            BlockView v = new BlockView(this, detector);
            v.setAppearance(cfg.color, cfg.alpha);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    w + OVERLAP * 2, h + OVERLAP * 2,
                    type, windowFlags(), PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.x = x1 - OVERLAP;
            lp.y = y1 - OVERLAP;
            newViews.add(v);
            newLps.add(lp);
        }

        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        for (int k = 0; k < newViews.size(); k++) {
            try { wm.addView(newViews.get(k), newLps.get(k)); } catch (Throwable ignored) { }
        }
        clearViews();
        views.addAll(newViews);
    }

    private void clearViews() {
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        for (BlockView v : views) {
            try { wm.removeView(v); } catch (Throwable ignored) { }
        }
        views.clear();
    }

    // ---------- 矩形拆分：整块减去三个洞 ----------
    private static int clamp(int v, int lo, int hi) { return v < lo ? lo : (hi < v ? hi : v); }

    private static List<int[]> solidRects(int W, int H, Config cfg) {
        List<int[]> cur = new ArrayList<>();
        cur.add(new int[]{0, 0, W, H});
        if (cfg.L.on) cur = subtract(cur, holeRect(cfg.L, W, H, 0));
        if (cfg.C.on) cur = subtract(cur, holeRect(cfg.C, W, H, 2));
        if (cfg.R.on) cur = subtract(cur, holeRect(cfg.R, W, H, 1));
        return cur;
    }

    /** anchor: 0=左(距左) 1=右(距右) 2=中(水平居中，忽略 x)。 */
    private static int[] holeRect(Config.Hole h, int W, int H, int anchor) {
        int w = Math.max(0, h.w);
        int x1;
        if (anchor == 0) x1 = clamp(h.x, 0, W);
        else if (anchor == 1) { int x2 = clamp(W - h.x, 0, W); x1 = clamp(x2 - w, 0, W); }
        else x1 = (W - w) / 2;
        int x2 = clamp(x1 + w, 0, W);
        int y1 = clamp(h.y, 0, H);
        int y2 = clamp(h.y + Math.max(0, h.h), 0, H);
        return new int[]{clamp(x1, 0, W), y1, x2, y2};
    }

    /** 从矩形列表里减去一个洞矩形：每块最多切 4 片（上/下/左/右）。 */
    private static List<int[]> subtract(List<int[]> rects, int[] hole) {
        List<int[]> out = new ArrayList<>();
        int hx1 = hole[0], hy1 = hole[1], hx2 = hole[2], hy2 = hole[3];
        if (hx2 <= hx1 || hy2 <= hy1) return rects;
        for (int[] r : rects) {
            int x1 = r[0], y1 = r[1], x2 = r[2], y2 = r[3];
            int ix1 = Math.max(x1, hx1), iy1 = Math.max(y1, hy1);
            int ix2 = Math.min(x2, hx2), iy2 = Math.min(y2, hy2);
            if (ix2 <= ix1 || iy2 <= iy1) { out.add(r); continue; }
            if (y1 < iy1) out.add(new int[]{x1, y1, x2, iy1});
            if (iy2 < y2) out.add(new int[]{x1, iy2, x2, y2});
            if (x1 < ix1) out.add(new int[]{x1, iy1, ix1, iy2});
            if (ix2 < x2) out.add(new int[]{ix2, iy1, x2, iy2});
        }
        return out;
    }

    private void startForegroundNotify() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL,
                    getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW);
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.createNotificationChannel(ch);
        }
        Intent resume = new Intent(ACT_RESUME).setPackage(getPackageName());
        int fl = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent pi = PendingIntent.getBroadcast(this, 0, resume, fl);
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        Notification n = b.setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle(getString(R.string.notif_title))
                .setContentText(getString(R.string.notif_text))
                .setContentIntent(pi).setOngoing(true).build();
        startForeground(1, n);
    }

    @Override public void onDestroy() {
        clearViews();
        try { unregisterReceiver(receiver); } catch (Throwable ignored) { }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
