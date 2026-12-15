package io.github.changxyz_cpu.topmask;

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
    public static final String ACT_UPDATE = "io.github.changxyz_cpu.topmask.UPDATE";
    public static final String ACT_RESUME = "io.github.changxyz_cpu.topmask.RESUME";
    public static final String ACT_STOP = "io.github.changxyz_cpu.topmask.STOP";
    public static final String ACT_STATE = "io.github.changxyz_cpu.topmask.STATE"; // 服务侧改开关后通知设置页回同步
    private static final String CHANNEL = "topmask_overlay";
    private static final int OVERLAP = 1; // 相邻块外扩像素，消除拼接缝

    private final List<BlockView> views = new ArrayList<>();
    /** 与 views 一一对应，记录每块窗口当前的矩形，用于增量更新。 */
    private final List<int[]> viewRects = new ArrayList<>();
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
                // 点通知 = 打开/关闭切换（原来只会置 true，无法关闭）
                cfg.enabled = !cfg.enabled;
                cfg.save(OverlayService.this);
                if (cfg.enabled) {
                    for (BlockView v : views) if (v.isHidden()) v.toggleHidden();
                }
                applyConfig();
                // 开关变了就回同步设置页
                sendBroadcast(new Intent(ACT_STATE).setPackage(getPackageName()));
            } else if (ACT_STOP.equals(a)) {
                stopSelf();
            } else if (Intent.ACTION_CONFIGURATION_CHANGED.equals(a)) {
                // 横竖屏切换：屏幕宽度变化，窗口需按新宽度重排。
                // 广播到达瞬间 WindowManager 的 display metrics 可能尚未更新完，
                // post 到下一帧再取宽度，避免拿到旋转前的旧值。
                if (!views.isEmpty()) {
                    views.get(0).post(new Runnable() {
                        @Override public void run() {
                            screenW = 0;    // 清宽度缓存，强制重新读取
                            lastGeom = "";  // 强制重建（宽度变了但用户参数没变）
                            applyConfig();
                        }
                    });
                } else {
                    // 关闭状态下旋转也必须清缓存：否则下次开启时 screenWidth()
                    // 会直接返回关闭前的旧宽度（横屏关→竖屏开就错）。
                    screenW = 0;
                }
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
        f.addAction(Intent.ACTION_CONFIGURATION_CHANGED);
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
        // 每次从「关」转「开」都强制重读屏幕宽度：关闭期间可能已旋转过横竖屏，
        // 此时缓存的 screenW 已失效（旋转广播在关闭状态下只清了缓存但没窗口可 post）。
        if (!lastEnabled) screenW = 0;
        String geom = geomKey(cfg);
        if (lastEnabled && geom.equals(lastGeom) && !views.isEmpty()) {
            for (BlockView v : views) v.setAppearance(cfg.color, cfg.alpha);
            return;
        }
        lastEnabled = true;
        lastGeom = geom;
        rebuild();
    }

    private String geomKey(Config c) {
        // 把当前屏幕宽度纳入几何 key：横竖屏切换 / 分屏导致宽度变化时，
        // 即使参数没动也能识别为几何变化而重建（右洞贴右、中洞居中都依赖宽度）。
        return screenWidth() + "|" + c.height + "|" + holeKey(c.L) + "|" + holeKey(c.C) + "|" + holeKey(c.R);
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
     * 增量重建。两代实现踩过的坑：
     *  1) 全量 add+remove：新 Surface 未出图、旧 Surface 已撤 → 露底闪一帧（顶部横条闪）。
     *  2) 按索引复用 views[k]<->target[k]：solidRects 切出的矩形"顺序"会随洞几何拓扑变化
     *     而重排（洞宽/高到临界点时某块消失、某块裂成两块）。此时同一个 index 在相邻两帧
     *     代表的物理块完全不同，updateViewLayout 会把 A 块瞬移到 B 处 → 来回跳、边缘不齐
     *     （看着像"不同步"）。
     * 现改为按"几何身份"配对：每个目标矩形优先复用与其重叠面积最大的旧窗口，
     * 没变的块（如洞上方横条）原位不动；只有真正新增/消失的块才 add/remove。
     */
    private void rebuild() {
        List<int[]> rects = solidRects(screenWidth(), cfg.height, cfg);
        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        // 去掉无效矩形，得到需要窗口的最终列表
        List<int[]> target = new ArrayList<>();
        for (int[] r : rects) {
            if (r[2] - r[0] >= 1 && r[3] - r[1] >= 1) target.add(r);
        }

        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        int n = target.size(), m = views.size();

        // 1) 几何配对：为每个目标矩形找一个尚未被占用的、重叠面积最大的旧窗口。
        //    完全相等优先，避免临界抖动时在等面积块之间反复交换身份。
        int[] match = new int[n];
        boolean[] taken = new boolean[m];
        for (int t = 0; t < n; t++) {
            int best = -1;
            long bestArea = 0;
            int[] tr = target.get(t);
            for (int o = 0; o < m; o++) {
                if (taken[o]) continue;
                if (sameRect(viewRects.get(o), tr)) { best = o; bestArea = Long.MAX_VALUE; break; }
                long ov = overlapArea(viewRects.get(o), tr);
                if (ov > bestArea) { bestArea = ov; best = o; }
            }
            match[t] = best;                 // -1 表示需要新建
            if (best >= 0) taken[best] = true;
        }

        // 2) 复用块：几何变了才 updateViewLayout，没变只刷颜色
        for (int t = 0; t < n; t++) {
            int o = match[t];
            if (o < 0) continue;
            BlockView v = views.get(o);
            v.setAppearance(cfg.color, cfg.alpha);
            int[] newR = target.get(t);
            if (!sameRect(viewRects.get(o), newR)) {
                try { wm.updateViewLayout(v, layoutFor(newR, type)); } catch (Throwable ignored) { }
                viewRects.set(o, newR.clone());
            }
        }

        // 3) 新增目标里没配到旧窗口的块
        for (int t = 0; t < n; t++) {
            if (match[t] >= 0) continue;
            BlockView v = new BlockView(this, detector);
            v.setAppearance(cfg.color, cfg.alpha);
            int[] r = target.get(t);
            try {
                wm.addView(v, layoutFor(r, type));
                views.add(v);
                viewRects.add(r.clone());
            } catch (Throwable ignored) { }
        }

        // 4) 回收没有被复用的旧窗口（倒序遍历，remove 不影响剩余索引）
        for (int o = m - 1; o >= 0; o--) {
            if (taken[o]) continue;
            BlockView v = views.get(o);
            try { wm.removeView(v); } catch (Throwable ignored) { }
            views.remove(o);
            viewRects.remove(o);
        }
    }

    /** 两个矩形的相交面积；不相交返回 0。用于按几何身份配对窗口。 */
    private static long overlapArea(int[] a, int[] b) {
        int x1 = Math.max(a[0], b[0]), y1 = Math.max(a[1], b[1]);
        int x2 = Math.min(a[2], b[2]), y2 = Math.min(a[3], b[3]);
        if (x2 <= x1 || y2 <= y1) return 0;
        return (long) (x2 - x1) * (y2 - y1);
    }

    private static boolean sameRect(int[] a, int[] b) {
        return a != null && b != null && a.length == b.length
                && a[0] == b[0] && a[1] == b[1] && a[2] == b[2] && a[3] == b[3];
    }

    private WindowManager.LayoutParams layoutFor(int[] r, int type) {
        int x1 = r[0], y1 = r[1], x2 = r[2], y2 = r[3];
        int w = x2 - x1, h = y2 - y1;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                w + OVERLAP * 2, h + OVERLAP * 2,
                type, windowFlags(), PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = x1 - OVERLAP;
        lp.y = y1 - OVERLAP;
        return lp;
    }

    private void clearViews() {
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        for (BlockView v : views) {
            try { wm.removeView(v); } catch (Throwable ignored) { }
        }
        views.clear();
        viewRects.clear();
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

    /** anchor: 0=左(距左) 1=右(距右) 2=中(h.x 为相对中心的偏移，0=居中)。 */
    private static int[] holeRect(Config.Hole h, int W, int H, int anchor) {
        int w = Math.max(0, h.w);
        int x1;
        if (anchor == 0) x1 = clamp(h.x, 0, W);
        else if (anchor == 1) { int x2 = clamp(W - h.x, 0, W); x1 = clamp(x2 - w, 0, W); }
        else x1 = (W - w) / 2 + h.x;   // 中洞：在居中基础上叠加偏移(-100..100)
        x1 = clamp(x1, 0, W);
        int x2 = clamp(x1 + w, 0, W);
        int y1 = clamp(h.y, 0, H);
        int y2 = clamp(h.y + Math.max(0, h.h), 0, H);
        return new int[]{x1, y1, x2, y2};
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
