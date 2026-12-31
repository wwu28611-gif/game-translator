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
    private static final class Item { float l, t, r, b, tx, ty; int bg; Bitmap patch; int[] ref; boolean stale; StaticLayout sl; }

    private final List<Item> items = new ArrayList<>();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private final int[] at = new int[2];
    private boolean hidden;

    static final float ALPHA = .78f;
    private final boolean seeThrough;

    ResultView(Context c, boolean seeThrough) {
        super(c);
        this.seeThrough = seeThrough;
        dp = getResources().getDisplayMetrics().density;
    }

    boolean isEmpty() { return items.isEmpty(); }
    void clear() { items.clear(); hidden = false; invalidate(); }
    void hide(boolean on) { hidden = on; invalidate(); }

    boolean covers(Core.Box b) {
        for (Item i : items) if (b.l < i.r && b.r > i.l && b.t < i.b && b.b > i.t) return true;
        return false;
    }

    /** 記住「蓋著中文時」的樣子，之後拿來比對底下的原文有沒有換。 */
    boolean remember(Bitmap s) {
        boolean fresh = false;
        for (Item i : items) if (i.ref == null) { i.ref = sample(s, i); fresh = true; }
        return fresh;
    }

    /** 中文蓋層是半透明的，底下的字換了會透出一點差異，用這個判斷要不要重翻。 */
    boolean markStale(Bitmap s) {
        boolean any = false;
        for (Item i : items) {
            i.stale = i.ref != null && Core.changed(i.ref, sample(s, i), 18) > .15f;
            any |= i.stale;
        }
        return any;
    }

    void dropStale() { items.removeIf(i -> i.stale); invalidate(); }

    private static int[] sample(Bitmap s, Item i) {
        int nx = 40, ny = 8;
        int[] v = new int[nx * ny];
        for (int y = 0; y < ny; y++) for (int x = 0; x < nx; x++)
            v[y * nx + x] = luma(s.getPixel(clamp((int) (i.l + (i.r - i.l) * (x + .5f) / nx), s.getWidth()),
                    clamp((int) (i.t + (i.b - i.t) * (y + .5f) / ny), s.getHeight())));
        return v;
    }

    /** 整個畫面的粗略指紋。 */
    static int[] print(Bitmap s) {
        int nx = 64, ny = 36;
        int[] v = new int[nx * ny];
        for (int y = 0; y < ny; y++) for (int x = 0; x < nx; x++)
            v[y * nx + x] = luma(s.getPixel(s.getWidth() * (2 * x + 1) / (2 * nx), s.getHeight() * (2 * y + 1) / (2 * ny)));
        return v;
    }

    void set(Bitmap shot, List<Core.Box> boxes) {
        items.clear();
        hidden = false;
        int W = shot.getWidth(), H = shot.getHeight();
        for (Core.Box b : boxes) {
            float pad = Math.max(3 * dp, b.lineH * .18f);
            Item it = new Item();
            it.l = Math.max(0, b.l - pad); it.t = Math.max(0, b.t - pad * .7f);
            it.r = Math.min(W, b.r + pad); it.b = Math.min(H, b.b + pad * .7f);
            it.bg = background(shot, b);
            if (seeThrough) it.bg = Color.rgb(reach(Color.red(it.bg)), reach(Color.green(it.bg)), reach(Color.blue(it.bg)));
            TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            tp.setTypeface(Typeface.DEFAULT_BOLD);
            tp.setColor(luma(it.bg) > 140 ? 0xFF111111 : 0xFFFFFFFF);
            float min = 10 * dp, size = Math.max(min, Math.min(b.lineH * .88f, 40 * dp));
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
                        .setAlignment(b.lines == 1 && b.text.length() <= 24 ? Layout.Alignment.ALIGN_CENTER : Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build();
                if (it.sl.getHeight() <= h * 1.12f || size <= min) break;
                size = Math.max(min, size * .92f);
            }
            float th = it.sl.getHeight();
            if (th > it.b - it.t) it.b = it.t + th + pad;
            if (it.b > H) { it.t = Math.max(0, it.t - (it.b - H)); it.b = H; }
            it.tx = it.l + (it.r - it.l - w) / 2;
            it.ty = it.t + (it.b - it.t - th) / 2;
            if (seeThrough) it.patch = cancel(shot, it);
            items.add(it);
        }
        invalidate();
    }

    /** 半透明時做得到完全抵銷的底色範圍。 */
    private static int reach(int v) { return Math.max(58, Math.min(197, v)); }

    /** 蓋層只有 78% 不透明，先把底下原文的顏色反向扣掉，疊起來剛好變成乾淨的底色。 */
    private static Bitmap cancel(Bitmap s, Item i) {
        int x = clamp((int) i.l, s.getWidth()), y = clamp((int) i.t, s.getHeight());
        int w = Math.max(1, Math.min(s.getWidth(), (int) Math.ceil(i.r)) - x), h = Math.max(1, Math.min(s.getHeight(), (int) Math.ceil(i.b)) - y);
        int[] px = new int[w * h];
        s.getPixels(px, 0, w, x, y, w, h);
        int[][] fix = new int[3][256];
        for (int c = 0; c < 3; c++) {
            int want = (i.bg >> (16 - 8 * c)) & 255;
            for (int u = 0; u < 256; u++) fix[c][u] = Math.max(0, Math.min(255, Math.round((want - (1 - ALPHA) * u) / ALPHA)));
        }
        for (int k = 0; k < px.length; k++) {
            int p = px[k];
            px[k] = 0xFF000000 | fix[0][(p >> 16) & 255] << 16 | fix[1][(p >> 8) & 255] << 8 | fix[2][p & 255];
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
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
        if (hidden) return;
        getLocationOnScreen(at);                    // 避開瀏海造成的位移
        c.translate(-at[0], -at[1]);
        for (Item i : items) {
            if (i.patch != null) { c.drawBitmap(i.patch, (int) i.l, (int) i.t, null); continue; }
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
