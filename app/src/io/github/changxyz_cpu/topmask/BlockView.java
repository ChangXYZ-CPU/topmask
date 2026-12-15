package io.github.changxyz_cpu.topmask;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

/** 单块纯色挡板 View：多窗口架构里每个实例就是一块独立的黑区窗口。 */
final class BlockView extends View {
    interface Listener { void onGesture(int which); } // 1=双击显隐 2=三击关闭

    /** 共享手势识别器：双击/三击跨窗口也能连续识别（多个窗口共用一个实例）。 */
    static final class TapDetector {
        private static final long GAP = 320;
        private final Listener listener;
        private long lastTap;
        private int tapCount;
        TapDetector(Listener l) { this.listener = l; }
        void onTap() {
            long now = System.currentTimeMillis();
            if (now - lastTap > GAP) tapCount = 0;
            tapCount++;
            lastTap = now;
            if (tapCount >= 3) { tapCount = 0; listener.onGesture(2); }
            else if (tapCount == 2) { listener.onGesture(1); }
        }
    }

    private final Paint paint = new Paint(); // 无抗锯齿：避免拼接边缘出现半透明缝
    private final TapDetector detector;
    private boolean hidden = false;

    BlockView(Context c, TapDetector d) { super(c); this.detector = d; }

    /** 只改颜色/透明度，就地重绘，不碰窗口。 */
    void setAppearance(int color, int alpha) {
        int a = alpha < 0 ? 0 : (alpha > 255 ? 255 : alpha);
        paint.setColor(Color.argb(a, Color.red(color), Color.green(color), Color.blue(color)));
        invalidate();
    }

    /** 双击显隐：只切绘制标志，View 始终接收触摸，可再次双击恢复。 */
    void toggleHidden() { hidden = !hidden; invalidate(); }
    boolean isHidden() { return hidden; }

    @Override protected void onDraw(Canvas cv) {
        if (hidden) return;
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        cv.drawRect(0, 0, w, h, paint);
    }

    @Override public boolean onTouchEvent(MotionEvent ev) {
        if (ev.getAction() == MotionEvent.ACTION_UP) detector.onTap();
        return true;
    }
}
