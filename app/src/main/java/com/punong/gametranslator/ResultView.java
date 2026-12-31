package com.punong.gametranslator;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.View;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 把中文蓋在原文的位置，底色取自原本的畫面。 */
final class ResultView extends View {
    private static final class Item { float l, t, r, b, tx, ty; int bg; StaticLayout sl; }

    private final List<Item> items = new ArrayList<>();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private final int[] at = new int[2];

    ResultView(Context c, Bitmap shot, List<Core.Box> boxes) {
        super(c);
        dp = getResources().getDisplayMetrics().density;
        int W = shot.getWidth(), H = shot.getHeight();
        for (Core.Box b : boxes) {
            float pad = Math.max(3 * dp, b.lineH * .18f);
            Item it = new Item();
            it.l = Math.max(0, b.l - pad); it.t = Math.max(0, b.t - pad * .7f);
            it.r = Math.min(W, b.r + pad); it.b = Math.min(H, b.b + pad * .7f);
            it.bg = background(shot, b);
            TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            tp.setTypeface(Typeface.DEFAULT_BOLD);
            tp.setColor(luma(it.bg) > 140 ? 0xFF111111 : 0xFFFFFFFF);
            float min = 10 * dp, size = Math.max(min, Math.min(b.lineH * .82f, 40 * dp));
            float w = b.r - b.l, h = b.b - b.t;
            // 太窄的格子先放寬到至少放得下幾個字
            float need = Math.min(W, Math.min(b.zh.length(), 5) * min * 1.05f);
            if (w < need) {
                float cx = (b.l + b.r) / 2f;
                it.l = Math.max(0, Math.min(cx - need / 2 - pad, W - need - 2 * pad));
                it.r = Math.min(W, it.l + need + 2 * pad);
                w = need;
            }
            while (true) {
                tp.setTextSize(size);
                it.sl = StaticLayout.Builder.obtain(b.zh, 0, b.zh.length(), tp, Math.max(1, (int) Math.ceil(w)))
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build();
                if (it.sl.getHeight() <= h * 1.12f || size <= min) break;
                size = Math.max(min, size * .92f);
            }
            float th = it.sl.getHeight();
            if (th > it.b - it.t) it.b = it.t + th + pad;
            if (it.b > H) { it.t = Math.max(0, it.t - (it.b - H)); it.b = H; }
            it.tx = it.l + (it.r - it.l - w) / 2;
            it.ty = it.t + (it.b - it.t - th) / 2;
            items.add(it);
        }
    }

    private static int luma(int c) { return (Color.red(c) * 3 + Color.green(c) * 6 + Color.blue(c)) / 10; }

    /** 取文字框外圈一圈像素的中位數當底色。 */
    private static int background(Bitmap s, Core.Box b) {
        int n = 24, k = 0, m = Math.max(2, b.lineH / 8);
        int[] r = new int[n * 2], g = new int[n * 2], u = new int[n * 2];
        for (int i = 0; i < n; i++) for (int side = 0; side < 2; side++) {
            int x = clamp(b.l + (b.r - b.l) * i / (n - 1), s.getWidth());
            int y = clamp(side == 0 ? b.t - m : b.b + m, s.getHeight());
            int c = s.getPixel(x, y);
            r[k] = Color.red(c); g[k] = Color.green(c); u[k++] = Color.blue(c);
        }
        Arrays.sort(r); Arrays.sort(g); Arrays.sort(u);
        return Color.rgb(r[n], g[n], u[n]);
    }

    private static int clamp(int v, int max) { return Math.max(0, Math.min(max - 1, v)); }

    @Override protected void onDraw(Canvas c) {
        getLocationOnScreen(at);                    // 避開瀏海造成的位移
        c.translate(-at[0], -at[1]);
        for (Item i : items) {
            fill.setColor(i.bg);
            c.drawRoundRect(i.l, i.t, i.r, i.b, 4 * dp, 4 * dp, fill);
        }
        for (Item i : items) {
            c.save();
            c.translate(i.tx, i.ty);
            i.sl.draw(c);
            c.restore();
        }
    }
}
