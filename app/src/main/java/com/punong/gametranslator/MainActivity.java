package com.punong.gametranslator;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private static final String[][] LANGS = {{"en", "英文"}, {"ja", "日文"}, {"ko", "韓文"}, {"auto", "其他歐洲語言（法、德、西…）"}};
    private SharedPreferences sp;
    private Button perm, go, pack;
    private Translate tr;
    private LinearLayout box;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        sp = getSharedPreferences("s", MODE_PRIVATE);
        tr = new Translate();
        int m = dp(20);
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(m, m, m, m);
        ScrollView sv = new ScrollView(this);
        sv.setFitsSystemWindows(true);
        sv.addView(box);
        setContentView(sv);

        text("遊戲直翻", 28);
        text("1. 開啟懸浮窗權限", 18);
        perm = button("", v -> startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));
        text("如果開關是灰的：設定 → 應用程式 → 遊戲直翻 → 右上角 ⋮ →「允許受限制的設定」，再回來開。", 14);

        text("2. 遊戲裡是什麼語言？", 18);
        RadioGroup g = new RadioGroup(this);
        for (int i = 0; i < LANGS.length; i++) {
            RadioButton r = new RadioButton(this);
            r.setId(i + 1); r.setText(LANGS[i][1]); r.setTextSize(17); r.setMinHeight(dp(44));
            g.addView(r);
            if (LANGS[i][0].equals(sp.getString("lang", "en"))) g.check(i + 1);
        }
        g.setOnCheckedChangeListener((x, id) -> { if (id > 0) sp.edit().putString("lang", LANGS[id - 1][0]).apply(); });
        box.addView(g);

        text("3. 開始", 18);
        go = button("", v -> start());

        button("打開英文範例畫面試試看", v -> startActivity(new Intent(this, DemoActivity.class)));

        text("怎麼用", 18);
        text("・打開遊戲就會自動翻，中文直接蓋在原文上，照常玩就好\n・點懸浮球：暫停，再點一下繼續\n・長按懸浮球：可以只翻框起來的地方，或停住一張慢慢看\n・按住拖曳：移動位置", 16);

        text("翻譯方式", 18);
        CheckBox c = new CheckBox(this);
        c.setText("只用離線翻譯（不用網路，但比較不通順）");
        c.setTextSize(16);
        c.setChecked(sp.getBoolean("offline", false));
        c.setOnCheckedChangeListener((x, on) -> sp.edit().putBoolean("offline", on).apply());
        box.addView(c);
        pack = button("下載離線翻譯包", v -> {
            pack.setEnabled(false); pack.setText("下載中…");
            tr.prepare(sp.getString("lang", "en"), (ok, err) -> {
                pack.setEnabled(true); pack.setText(ok != null ? "離線翻譯包已就緒 ✓" : "下載離線翻譯包");
                if (ok == null) toast(err);
            });
        });
        text("線上翻譯會把辨識出來的文字送到 Google 翻譯，畫面截圖不會離開手機。", 14);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 5);
    }

    @Override protected void onResume() { super.onResume(); refresh(); }

    private void refresh() {
        boolean ok = Settings.canDrawOverlays(this);
        perm.setText(ok ? "懸浮窗權限已開啟 ✓" : "去開啟");
        go.setText(TranslateService.running ? "關閉翻譯" : "開始翻譯");
        go.setEnabled(ok);
    }

    private void start() {
        if (TranslateService.running) {
            stopService(new Intent(this, TranslateService.class));
            go.postDelayed(this::refresh, 300);
            return;
        }
        MediaProjectionManager m = getSystemService(MediaProjectionManager.class);
        // 安卓 14 以上直接要整個螢幕，免得誤選成單一 App
        startActivityForResult(Build.VERSION.SDK_INT >= 34
                ? m.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
                : m.createScreenCaptureIntent(), 7);
    }

    @Override protected void onActivityResult(int req, int code, Intent data) {
        super.onActivityResult(req, code, data);
        if (req != 7) return;
        if (code != RESULT_OK || data == null) { toast("要允許擷取畫面才能翻譯"); return; }
        startForegroundService(new Intent(this, TranslateService.class).putExtra("code", code).putExtra("data", data));
        toast("好了，打開遊戲就會自動翻");
        moveTaskToBack(true);
    }

    @Override protected void onDestroy() { tr.close(); super.onDestroy(); }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private void text(String s, int size) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTextColor(size >= 18 ? 0xFF14201D : 0xFF46534F);
        t.setPadding(0, dp(size >= 18 ? 16 : 6), 0, dp(4));
        box.addView(t);
    }

    private Button button(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s); b.setTextSize(17); b.setMinHeight(dp(52)); b.setOnClickListener(l);
        box.addView(b);
        return b;
    }
}
