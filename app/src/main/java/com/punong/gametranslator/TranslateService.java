package com.punong.gametranslator;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions;
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.util.ArrayList;
import java.util.List;

public class TranslateService extends Service {
    static final String STOP = "stop";
    static boolean running;

    private final Handler h = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private SharedPreferences sp;
    private MediaProjection mp;
    private Grabber grabber;
    private Translate tr;
    private TextRecognizer ocr;
    private String ocrLang;
    private float dp;

    private TextView ball, panel;
    private WindowManager.LayoutParams ballLp;
    private View menu, result, picker;
    private boolean busy, dead;

    // 字幕自動翻
    private Rect area;
    private String seen = "", shown = "";
    private int changes, empties, autoId;

    // 整個畫面自動翻
    private ResultView live;
    private boolean auto, noted, tossed;
    private int[] last;
    private int moving;
    private long refreshed, looked;
    private final List<String> plain = new ArrayList<>();   // 翻了也一樣的字（人名、HP），別一直重翻

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        wm = getSystemService(WindowManager.class);
        sp = getSharedPreferences("s", MODE_PRIVATE);
        dp = getResources().getDisplayMetrics().density;
        tr = new Translate();
    }

    @Override public int onStartCommand(Intent in, int flags, int id) {
        if (in == null || STOP.equals(in.getAction())) { stopSelf(); return START_NOT_STICKY; }
        if (mp != null) return START_NOT_STICKY;
        foreground();
        Intent data = in.getParcelableExtra("data");
        if (data != null) mp = getSystemService(MediaProjectionManager.class)
                .getMediaProjection(in.getIntExtra("code", Activity.RESULT_CANCELED), data);
        if (mp == null) { toast("沒有取得畫面權限，請重新按開始"); stopSelf(); return START_NOT_STICKY; }
        mp.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() {
                if (!dead) { toast("畫面擷取被系統停掉了，要用請回 App 重新開始"); stopSelf(); }
            }
        }, h);
        try {
            grabber = new Grabber(this, mp);
            live = new ResultView(this, true);
            wm.addView(live, liveLp());
            showBall();
            running = true;
            h.postDelayed(() -> { if (!dead) startAuto(); }, 1200);
        } catch (RuntimeException e) { toast("啟動失敗：" + e.getMessage()); stopSelf(); }
        return START_NOT_STICKY;
    }

    private void foreground() {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("run", "翻譯執行中", NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, TranslateService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent open = PendingIntent.getActivity(this, 2,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, "run").setSmallIcon(R.drawable.ic_fg)
                .setContentTitle("遊戲直翻執行中").setContentText("點懸浮球暫停或繼續，長按看選單")
                .setContentIntent(open).setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "關閉", stop).build()).build();
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        else startForeground(1, n);
    }

    // ---------- 懸浮窗 ----------

    private WindowManager.LayoutParams lp(int w, int ht, int extra) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(w, ht,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | extra, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        if (Build.VERSION.SDK_INT >= 30) {
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            p.setFitInsetsTypes(0);
        } else if (Build.VERSION.SDK_INT >= 28)
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        return p;
    }

    private WindowManager.LayoutParams full() {
        Point s = grabber.size();
        return lp(s.x, s.y, 0);
    }

    private WindowManager.LayoutParams liveLp() {
        Point s = grabber.size();
        WindowManager.LayoutParams p = lp(s.x, s.y, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        p.alpha = ResultView.ALPHA;      // 安卓 12 以上，超過 0.8 會擋住遊戲的觸控
        return p;
    }

    private void drop(View v) { if (v != null && v.isAttachedToWindow()) wm.removeViewImmediate(v); }

    private GradientDrawable round(int color, float r) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color); d.setCornerRadius(r * dp);
        return d;
    }

    @SuppressLint("ClickableViewAccessibility")
    private void showBall() {
        ball = new TextView(this);
        ball.setGravity(Gravity.CENTER);
        ball.setTextColor(0xFFFFFFFF);
        ball.setTextSize(19);
        paintBall();
        int s = (int) (46 * dp);
        ballLp = lp(s, s, 0);
        ballLp.alpha = .85f;
        Point z = grabber.size();
        ballLp.x = (int) (sp.getFloat("bx", 0f) * (z.x - s));
        ballLp.y = (int) (sp.getFloat("by", .4f) * (z.y - s));
        int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        ball.setOnTouchListener(new View.OnTouchListener() {
            float dx, dy; int ox, oy; boolean moved, held;
            final Runnable hold = () -> { held = true; toggleMenu(); };
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        dx = e.getRawX(); dy = e.getRawY(); ox = ballLp.x; oy = ballLp.y; moved = held = false;
                        h.postDelayed(hold, 420);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (!moved && Math.hypot(e.getRawX() - dx, e.getRawY() - dy) > slop) { moved = true; h.removeCallbacks(hold); }
                        if (moved && !held) {
                            Point z = grabber.size();
                            ballLp.x = Math.max(0, Math.min(z.x - s, ox + (int) (e.getRawX() - dx)));
                            ballLp.y = Math.max(0, Math.min(z.y - s, oy + (int) (e.getRawY() - dy)));
                            wm.updateViewLayout(ball, ballLp);
                        }
                        return true;
                    case MotionEvent.ACTION_CANCEL: h.removeCallbacks(hold); return true;
                    case MotionEvent.ACTION_UP:
                        h.removeCallbacks(hold);
                        if (moved && !held) {
                            Point z = grabber.size();
                            sp.edit().putFloat("bx", ballLp.x / (float) Math.max(1, z.x - s))
                                    .putFloat("by", ballLp.y / (float) Math.max(1, z.y - s)).apply();
                        } else if (!held) { if (auto || area != null) { stopAuto(); toast("已暫停，再點一下繼續翻"); } else startAuto(); }
                        return true;
                }
                return false;
            }
        });
        wm.addView(ball, ballLp);
    }

    private void paintBall() {
        boolean on = auto || area != null;
        ball.setText(busy ? "…" : on ? "譯" : "停");
        ball.setBackground(round(on ? 0xFF0B6E5F : 0xFF5C6663, 23));
    }

    private void toggleMenu() {
        if (menu != null) { drop(menu); menu = null; return; }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(round(0xF5202826, 12));
        if (!auto) item(box, "整個畫面自動翻", this::startAuto);
        item(box, area == null ? "只翻框起來的地方" : "重新框一次", this::pick);
        item(box, "翻這一張，停住慢慢看", this::shoot);
        item(box, "換語言／設定", () -> startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        item(box, "關閉翻譯", this::stopSelf);
        box.measure(0, 0);
        Point z = grabber.size();
        WindowManager.LayoutParams p = lp(-2, -2, WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH);
        int right = ballLp.x + ballLp.width + (int) (6 * dp);
        p.x = right + box.getMeasuredWidth() <= z.x ? right : Math.max(0, ballLp.x - box.getMeasuredWidth() - (int) (6 * dp));
        p.y = Math.max(0, Math.min(ballLp.y, z.y - box.getMeasuredHeight()));
        box.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE && menu == box) { drop(menu); menu = null; }
            return false;
        });
        wm.addView(menu = box, p);
    }

    private void item(LinearLayout box, String s, Runnable r) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextColor(0xFFFFFFFF); t.setTextSize(16);
        t.setPadding((int) (18 * dp), (int) (12 * dp), (int) (18 * dp), (int) (12 * dp));
        t.setOnClickListener(v -> { drop(menu); menu = null; r.run(); });
        box.addView(t);
    }

    // ---------- 翻整個畫面 ----------

    private void shoot() {
        if (busy || grabber == null) return;
        busy = true;
        drop(menu); menu = null;
        ball.setVisibility(View.INVISIBLE);
        live.clear();
        if (panel != null) panel.setVisibility(View.INVISIBLE);
        h.postDelayed(() -> grabber.grab(null, (bmp, black) -> {
            if (dead) return;
            ball.setVisibility(View.VISIBLE);
            if (panel != null) panel.setVisibility(View.VISIBLE);
            paintBall();
            if (bmp == null) { end("沒抓到畫面，再按一次試試"); return; }
            if (black) { end("畫面是全黑的，這款遊戲可能擋住了擷取"); return; }
            String lang = lang();
            read(bmp, lang, boxes -> {
                if (boxes == null) return;
                if (boxes.isEmpty()) { end("畫面上沒找到要翻的字，看看語言有沒有選對"); return; }
                translate(boxes, lang, note -> {
                    if (note != null) toast(note);
                    Point now = grabber.size();
                    if (now.x != bmp.getWidth() || now.y != bmp.getHeight()) { end("畫面轉向了，請再按一次"); return; }
                    ResultView v = new ResultView(this, false);
                    v.set(bmp, boxes);
                    v.setOnClickListener(x -> closeResult());
                    wm.addView(result = v, full());
                    end(null);
                });
            });
        }), 140);
    }

    private void closeResult() { drop(result); result = null; }

    private void end(String msg) {
        busy = false;
        if (ball != null) paintBall();
        if (msg != null) toast(msg);
    }

    // ---------- 字幕自動翻 ----------

    private void pick() {
        stopAuto();
        PickView v = new PickView(this, r -> {
            drop(picker); picker = null;
            if (r == null) { toast("框太小了，請從選單再框一次"); return; }
            area = r;
            seen = shown = "";
            changes = empties = 0;
            paintBall();
            int id = ++autoId;
            h.postDelayed(() -> tick(id), 250);
        });
        wm.addView(picker = v, full());
    }

    private void startAuto() {
        stopAuto();
        auto = true;
        last = null; moving = 0; refreshed = 0; noted = false;
        paintBall();
        int id = autoId;
        h.post(() -> liveTick(id));
    }

    private void liveNext(int id, long ms) { if (id == autoId && !dead) h.postDelayed(() -> liveTick(id), ms); }

    /** 平常只看有沒有變；有新的字或原文換了，才把中文藏一瞬間、重抓一張來翻。 */
    private void liveTick(int id) {
        if (dead || id != autoId) return;
        if (busy || result != null || picker != null || menu != null) { liveNext(id, 500); return; }
        grabber.grab(null, (bmp, black) -> {
            if (dead || id != autoId) return;
            if (bmp == null || black) { liveNext(id, 900); return; }
            int[] now = ResultView.print(bmp);
            float diff = Core.changed(last, now, 14);
            boolean first = last == null;
            last = now;
            if (live.remember(bmp)) diff = 1;
            else if (!first && diff < .0006f && System.currentTimeMillis() - looked < 2500) { moving = 0; liveNext(id, 450); return; }   // 畫面沒動，省電
            if (!first && diff < 1 && diff > .5f && ++moving < 3) {                       // 正在大幅轉場，等它停
                if (!live.isEmpty() && live.markStale(bmp)) live.dropStale();
                liveNext(id, 250); return;
            }
            moving = 0;
            looked = System.currentTimeMillis();
            if (live.isEmpty()) { liveShow(id, bmp); return; }
            boolean stale = live.markStale(bmp);
            long wait = refreshed + 1200 - System.currentTimeMillis();
            if (stale) { if (wait > 0) { live.dropStale(); last = null; liveNext(id, wait); } else liveRefresh(id); return; }
            read(bmp, lang(), boxes -> {
                if (id != autoId) return;
                boolean fresh = false;
                if (boxes != null) for (Core.Box b : boxes) if (!live.covers(b) && !isPlain(b.text)) { fresh = true; break; }
                if (!fresh) liveNext(id, 500);
                else if (wait > 0) { last = null; liveNext(id, wait); }
                else liveRefresh(id);
            });
        });
    }

    private boolean isPlain(String s) {
        for (String p : plain) if (Core.same(p, s)) return true;
        return false;
    }

    private void liveRefresh(int id) {
        live.hide(true);
        h.postDelayed(() -> {
            if (dead || id != autoId) return;
            grabber.grab(null, (bmp, black) -> {
                if (dead || id != autoId) return;
                live.dropStale();
                live.hide(false);
                if (bmp == null || black) { last = null; liveNext(id, 700); return; }
                liveShow(id, bmp);
            });
        }, 90);
    }

    private void liveShow(int id, Bitmap bmp) {
        String lang = lang();
        long shotAt = System.currentTimeMillis();
        read(bmp, lang, boxes -> {
            if (id != autoId) return;
            if (boxes == null) { last = null; liveNext(id, 1500); return; }
            plain.clear();
            if (boxes.isEmpty()) { live.clear(); liveNext(id, 500); return; }
            translate(boxes, lang, note -> {
                if (id != autoId) return;
                if (note != null && !noted) { noted = true; toast(note); }
                // 翻太久畫面多半換了，丟掉重抓（最多一次，慢的手機才不會永遠出不來）；翻過的有記住，下一次很快
                if (!tossed && System.currentTimeMillis() - shotAt > 2000) { tossed = true; live.clear(); last = null; liveNext(id, 50); return; }
                tossed = false;
                List<Core.Box> show = new ArrayList<>();
                for (Core.Box b : boxes) {
                    if (b.zh.isEmpty() || Core.norm(b.zh).equals(Core.norm(b.text))) plain.add(b.text);
                    else show.add(b);
                }
                Point z = grabber.size();
                if (z.x != bmp.getWidth() || z.y != bmp.getHeight()) { live.clear(); last = null; liveNext(id, 300); return; }
                live.set(bmp, show);
                refreshed = System.currentTimeMillis();
                liveNext(id, 260);
            });
        });
    }

    private void stopAuto() {
        autoId++;
        auto = false;
        if (live != null) live.clear();
        area = null;
        drop(panel); panel = null;
        if (ball != null) paintBall();
    }

    private void next(int id, long ms) { if (id == autoId && !dead) h.postDelayed(() -> tick(id), ms); }

    private void tick(int id) {
        if (dead || id != autoId || area == null) return;
        if (busy || result != null || picker != null) { next(id, 600); return; }
        grabber.grab(new Rect(area), (bmp, black) -> {
            if (dead || id != autoId) return;
            if (bmp == null || black) { next(id, 900); return; }
            String lang = lang();
            read(bmp, lang, boxes -> {
                if (id != autoId) return;
                if (boxes == null) { next(id, 1500); return; }
                StringBuilder sb = new StringBuilder();
                for (Core.Box b : boxes) sb.append(b.text).append('\n');
                String all = sb.toString();
                if (all.isEmpty()) {
                    if (++empties >= 2) { drop(panel); panel = null; shown = seen = ""; }
                    next(id, 700); return;
                }
                empties = 0;
                if (Core.same(all, shown)) { changes = 0; next(id, 700); return; }
                // 字還在一個一個冒出來時先等它停，最多等三次
                if (!Core.same(all, seen) && ++changes < 4) { seen = all; next(id, 280); return; }
                seen = all; changes = 0;
                translate(boxes, lang, note -> {
                    if (id != autoId) return;
                    StringBuilder zh = new StringBuilder();
                    for (Core.Box b : boxes) { if (zh.length() > 0) zh.append('\n'); zh.append(b.zh); }
                    shown = all;
                    showPanel(zh.toString());
                    next(id, 700);
                });
            });
        });
    }

    /** 中文放在字幕區旁邊，不蓋住原文，才不會抓到自己。 */
    private void showPanel(String zh) {
        drop(panel);
        Point z = grabber.size();
        panel = new TextView(this);
        panel.setText(zh); panel.setTextColor(0xFFFFFFFF); panel.setTextSize(17);
        panel.setBackground(round(0xFF101614, 8));
        panel.setPadding((int) (10 * dp), (int) (6 * dp), (int) (10 * dp), (int) (6 * dp));
        int w = Math.min(z.x, Math.max(area.width(), (int) (200 * dp)));
        int above = area.top, below = z.y - area.bottom, room = Math.max(above, below) - (int) (6 * dp);
        panel.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(Math.max(1, room), View.MeasureSpec.AT_MOST));
        int ht = panel.getMeasuredHeight();
        WindowManager.LayoutParams p = lp(w, ht, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        p.alpha = .78f;      // 安卓 12 以上，超過 0.8 會擋住遊戲的觸控
        p.x = Math.max(0, Math.min(area.left, z.x - w));
        p.y = above >= below ? area.top - ht - (int) (4 * dp) : area.bottom + (int) (4 * dp);
        wm.addView(panel, p);
    }

    // ---------- 辨識與翻譯 ----------

    private String lang() { return sp.getString("lang", "en"); }

    private interface Boxes { void run(List<Core.Box> b); }
    private interface Note { void run(String s); }

    private TextRecognizer ocr(String lang) {
        if (ocr == null || !lang.equals(ocrLang)) {
            if (ocr != null) ocr.close();
            ocr = lang.equals("ja") ? TextRecognition.getClient(new JapaneseTextRecognizerOptions.Builder().build())
                    : lang.equals("ko") ? TextRecognition.getClient(new KoreanTextRecognizerOptions.Builder().build())
                    : TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
            ocrLang = lang;
        }
        return ocr;
    }

    private void read(Bitmap bmp, String lang, Boxes done) {
        // 太小的圖辨識會失敗，補一塊底
        Bitmap in = bmp;
        if (bmp.getWidth() < 32 || bmp.getHeight() < 32) {
            in = Bitmap.createBitmap(Math.max(32, bmp.getWidth()), Math.max(32, bmp.getHeight()), Bitmap.Config.ARGB_8888);
            new android.graphics.Canvas(in).drawBitmap(bmp, 0, 0, null);
        }
        ocr(lang).process(InputImage.fromBitmap(in, 0)).addOnSuccessListener(t -> {
            if (dead) return;
            List<Core.Box> out = new ArrayList<>();
            for (Text.TextBlock b : t.getTextBlocks()) {
                List<Core.Box> lines = new ArrayList<>();
                for (Text.Line l : b.getLines()) {
                    Rect r = l.getBoundingBox();
                    if (l.getConfidence() > 0 && l.getConfidence() < .4f) continue;   // 把花紋誤認成字
                    if (r != null && !l.getText().trim().isEmpty())
                        lines.add(new Core.Box(r.left, r.top, r.right, r.bottom, l.getText().trim()));
                }
                for (Core.Box g : Core.group(lines)) if (Core.worth(g.text, lang)) out.add(g);
            }
            done.run(out);
        }).addOnFailureListener(e -> {
            if (dead) return;
            if (busy) end("文字辨識失敗：" + e.getMessage());
            done.run(null);
        });
    }

    private void translate(List<Core.Box> boxes, String lang, Note done) {
        List<String> src = new ArrayList<>();
        for (Core.Box b : boxes) src.add(b.text);
        tr.run(src, lang, sp.getBoolean("offline", false), (zh, note) -> {
            if (dead) return;
            if (zh == null) {
                if (busy) end(note);
                else { toast("自動翻停止：" + note); stopAuto(); }
                return;
            }
            for (int i = 0; i < zh.size(); i++) boxes.get(i).zh = zh.get(i).trim();
            done.run(note);
        });
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (grabber == null || ball == null) return;
        closeResult();
        drop(menu); menu = null;
        drop(picker); picker = null;
        if (area != null) { stopAuto(); toast("畫面轉向了，字幕區要重新框"); }
        live.clear();
        last = null;
        if (live.isAttachedToWindow()) wm.updateViewLayout(live, liveLp());
        Point z = grabber.size();
        ballLp.x = (int) (sp.getFloat("bx", 0f) * (z.x - ballLp.width));
        ballLp.y = (int) (sp.getFloat("by", .4f) * (z.y - ballLp.height));
        if (ball.isAttachedToWindow()) wm.updateViewLayout(ball, ballLp);
    }

    @Override public void onDestroy() {
        dead = true;
        running = false;
        h.removeCallbacksAndMessages(null);
        for (View v : new View[]{ball, live, panel, menu, result, picker}) drop(v);
        if (grabber != null) grabber.close();
        if (mp != null) mp.stop();
        if (ocr != null) ocr.close();
        tr.close();
        super.onDestroy();
    }
}
