package com.punong.gametranslator;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;

/** 用手指框出字幕區。 */
final class PickView extends View {
    interface Picked { void run(Rect r); }

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Picked done;
    private final float dp;
    private float x0, y0, x1, y1;      // 螢幕座標
    private boolean drag;

    PickView(Context c, Picked done) {
        super(c);
        this.done = done;
        dp = getResources().getDisplayMetrics().density;
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: x0 = x1 = e.getRawX(); y0 = y1 = e.getRawY(); drag = true; break;
            case MotionEvent.ACTION_MOVE: x1 = e.getRawX(); y1 = e.getRawY(); break;
            case MotionEvent.ACTION_UP:
                x1 = e.getRawX(); y1 = e.getRawY();
                Rect r = new Rect((int) Math.min(x0, x1), (int) Math.min(y0, y1), (int) Math.max(x0, x1), (int) Math.max(y0, y1));
                done.run(r.width() > 60 * dp && r.height() > 18 * dp ? r : null);
                return true;
            case MotionEvent.ACTION_CANCEL: done.run(null); return true;
        }
        invalidate();
        return true;
    }

    @Override protected void onDraw(Canvas c) {
        c.drawColor(0x66000000);
        p.setStyle(Paint.Style.FILL); p.setColor(0xFFFFFFFF); p.setTextAlign(Paint.Align.CENTER); p.setTextSize(20 * dp);
        c.drawText("用手指把字幕或對話框框起來", getWidth() / 2f, getHeight() * .2f, p);
        if (!drag) return;
        int[] at = new int[2];
        getLocationOnScreen(at);
        c.translate(-at[0], -at[1]);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3 * dp); p.setColor(0xFFFFC83D);
        c.drawRect(Math.min(x0, x1), Math.min(y0, y1), Math.max(x0, x1), Math.max(y0, y1), p);
    }
}
