package com.punong.gametranslator;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.Display;

import java.nio.ByteBuffer;

/** 只在需要的那一瞬間抓一張畫面，平常不抓，遊戲才不會變卡。 */
final class Grabber {
    interface Got { void run(Bitmap bmp, boolean black); }

    private final HandlerThread thread = new HandlerThread("grab");
    private final Handler h, main = new Handler(Looper.getMainLooper());
    private final Display display;
    private final int dpi;
    private VirtualDisplay vd;
    private ImageReader reader;
    private int w, ht;
    private Got cb;
    private Rect crop;
    private long deadline;
    private Bitmap blackShot;
    private final Runnable timeout = () -> finish(blackShot, blackShot != null);

    Grabber(Context c, MediaProjection mp) {
        thread.start();
        h = new Handler(thread.getLooper());
        display = ((DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE)).getDisplay(Display.DEFAULT_DISPLAY);
        dpi = c.getResources().getDisplayMetrics().densityDpi;
        Point p = size();
        w = p.x; ht = p.y;
        newReader();
        vd = mp.createVirtualDisplay("game-translator", w, ht, dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, null, null, h);
    }

    @SuppressWarnings("deprecation")
    Point size() { Point p = new Point(); display.getRealSize(p); return p; }

    private void newReader() {
        if (reader != null) reader.close();
        reader = ImageReader.newInstance(w, ht, PixelFormat.RGBA_8888, 2);
        reader.setOnImageAvailableListener(r -> frame(), h);
    }

    void grab(Rect area, Got done) {
        h.post(() -> {
            if (vd == null || cb != null) { main.post(() -> done.run(null, false)); return; }
            Point p = size();
            if (p.x != w || p.y != ht) { w = p.x; ht = p.y; newReader(); vd.resize(w, ht, dpi); }
            Image old = reader.acquireLatestImage();
            if (old != null) old.close();
            cb = done; crop = area; blackShot = null;
            deadline = System.currentTimeMillis() + 900;
            h.postDelayed(timeout, 1500);
            vd.setSurface(reader.getSurface());
        });
    }

    private void frame() {
        Image img;
        try { img = reader.acquireLatestImage(); } catch (IllegalStateException e) { return; }
        if (img == null) return;
        try {
            if (cb == null) return;
            Bitmap b = toBitmap(img);
            if (isBlack(b)) {                       // 第一張偶爾是黑的，再等下一張
                blackShot = b;
                if (System.currentTimeMillis() < deadline) return;
                finish(b, true);
            } else finish(b, false);
        } finally { img.close(); }
    }

    private void finish(Bitmap b, boolean black) {
        h.removeCallbacks(timeout);
        if (vd != null) vd.setSurface(null);
        Got g = cb;
        cb = null; blackShot = null;
        if (g != null) main.post(() -> g.run(b, black));
    }

    private Bitmap toBitmap(Image img) {
        Image.Plane p = img.getPlanes()[0];
        ByteBuffer buf = p.getBuffer();
        int full = p.getRowStride() / p.getPixelStride();
        Bitmap b = Bitmap.createBitmap(full, img.getHeight(), Bitmap.Config.ARGB_8888);
        // 有些手機最後一行沒有補滿，直接複製會閃退，所以先檢查大小
        if (buf.remaining() >= b.getByteCount()) b.copyPixelsFromBuffer(buf);
        else {
            ByteBuffer pad = ByteBuffer.allocateDirect(b.getByteCount());
            pad.put(buf); pad.rewind();
            b.copyPixelsFromBuffer(pad);
        }
        Rect r = new Rect(0, 0, img.getWidth(), img.getHeight());
        if (crop != null && !r.intersect(crop)) r.set(0, 0, img.getWidth(), img.getHeight());
        if (r.left == 0 && r.top == 0 && r.width() == full && r.height() == b.getHeight()) return b;
        return Bitmap.createBitmap(b, r.left, r.top, r.width(), r.height());
    }

    private static boolean isBlack(Bitmap b) {
        for (int y = 1; y < 24; y++) for (int x = 1; x < 24; x++) {
            int c = b.getPixel(b.getWidth() * x / 24, b.getHeight() * y / 24);
            if (((c >> 16) & 255) + ((c >> 8) & 255) + (c & 255) > 12) return false;
        }
        return true;
    }

    void close() {
        h.post(() -> {
            h.removeCallbacksAndMessages(null);
            cb = null;
            if (vd != null) { vd.release(); vd = null; }
            reader.close();
            thread.quitSafely();
        });
    }
}
