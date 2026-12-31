package com.punong.gametranslator;

import android.icu.text.Transliterator;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;

import org.json.JSONArray;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 線上翻譯優先，失敗自動改用手機內建的離線翻譯。 */
final class Translate {
    interface Done { void run(List<String> zh, String note); }

    private final ExecutorService pool = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, String> cache = new LinkedHashMap<String, String>(64, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, String> e) { return size() > 800; }
    };
    private Translator offline;
    private String offlineLang;
    private Transliterator toTrad;
    private long skipOnline;

    /** 主執行緒呼叫，結果也回主執行緒。zh 為 null 代表失敗，note 是原因。 */
    void run(List<String> src, String lang, boolean onlyOffline, Done done) {
        String[] out = new String[src.size()];
        List<Integer> miss = new ArrayList<>();
        List<String> ask = new ArrayList<>();
        for (int i = 0; i < out.length; i++) {
            out[i] = cache.get(lang + "|" + src.get(i));
            if (out[i] == null) { miss.add(i); ask.add(src.get(i).replace('\n', ' ')); }
        }
        if (miss.isEmpty()) { done.run(Arrays.asList(out), null); return; }
        if (onlyOffline) { offline(src, ask, miss, out, lang, null, done); return; }
        // 線上剛失敗過，一分鐘內先不重試，免得每次都卡在等連線
        if (!lang.equals("auto") && System.currentTimeMillis() < skipOnline) { offline(src, ask, miss, out, lang, "線上翻譯連不上", done); return; }
        pool.execute(() -> {
            List<String> got = null;
            String err = null;
            try { got = online(ask, lang); } catch (Exception e) { android.util.Log.w("GT", "online failed", e); err = "線上翻譯連不上"; }
            final List<String> g = got;
            final String er = err;
            main.post(() -> {
                if (g == null) { skipOnline = System.currentTimeMillis() + 60000; offline(src, ask, miss, out, lang, er, done); return; }
                for (int k = 0; k < miss.size(); k++) {
                    int i = miss.get(k);
                    out[i] = g.get(k);
                    cache.put(lang + "|" + src.get(i), out[i]);
                }
                done.run(Arrays.asList(out), null);
            });
        });
    }

    private static List<String> online(List<String> ask, String lang) throws Exception {
        List<String> all = new ArrayList<>();
        int from = 0;
        for (int end : Core.batches(ask, 1800)) {
            List<String> part = ask.subList(from, end);
            List<String> r = parse(post(String.join("\n", part), lang));
            if (r.size() != part.size()) {          // 行數對不上就一句一句翻
                r = new ArrayList<>();
                for (String s : part) r.add(String.join("", parse(post(s, lang))));
            }
            all.addAll(r);
            from = end;
        }
        return all;
    }

    static List<String> parse(String json) throws Exception {
        JSONArray seg = new JSONArray(json).getJSONArray(0);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < seg.length(); i++) {
            JSONArray s = seg.getJSONArray(i);
            if (!s.isNull(0)) b.append(s.getString(0));
        }
        return Arrays.asList(b.toString().split("\n", -1));
    }

    private static String post(String q, String lang) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(
                "https://translate.googleapis.com/translate_a/single?client=gtx&dt=t&tl=zh-TW&sl=" + lang).openConnection();
        try {
            c.setConnectTimeout(4000);
            c.setReadTimeout(6000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded;charset=utf-8");
            try (OutputStream o = c.getOutputStream()) {
                o.write(("q=" + URLEncoder.encode(q, "UTF-8")).getBytes("UTF-8"));
            }
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[8192];
                for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
            }
            return b.toString("UTF-8");
        } finally { c.disconnect(); }
    }

    /** 下載（或確認已有）離線翻譯包。 */
    void prepare(String lang, Done done) {
        if (lang.equals("auto")) { done.run(null, "「其他歐洲語言」沒有離線翻譯，要連網路才能用"); return; }
        client(lang).downloadModelIfNeeded()
                .addOnSuccessListener(v -> done.run(new ArrayList<>(), null))
                .addOnFailureListener(e -> done.run(null, "離線翻譯包下載失敗，請確認網路：" + e.getMessage()));
    }

    private Translator client(String lang) {
        if (offline == null || !lang.equals(offlineLang)) {
            if (offline != null) offline.close();
            offline = Translation.getClient(new TranslatorOptions.Builder()
                    .setSourceLanguage(lang).setTargetLanguage("zh").build());
            offlineLang = lang;
        }
        return offline;
    }

    private void offline(List<String> src, List<String> ask, List<Integer> miss, String[] out,
                         String lang, String why, Done done) {
        String pre = why == null ? "" : why + "；";
        prepare(lang, (ok, err) -> {
            if (ok == null) { done.run(null, pre + err); return; }
            for (int k = miss.size() - 1; k >= 0; k--) {
                String hit = cache.get("off|" + lang + "|" + ask.get(k));
                if (hit != null) { out[miss.get(k)] = hit; miss.remove(k); ask.remove(k); }
            }
            String tip = why == null ? null : "目前用離線翻譯";
            if (ask.isEmpty()) { done.run(Arrays.asList(out), tip); return; }
            int[] left = {ask.size()};
            boolean[] failed = {false};
            Translator t = client(lang);
            for (int k = 0; k < ask.size(); k++) {
                final int i = miss.get(k);
                final String key = "off|" + lang + "|" + ask.get(k);
                t.translate(ask.get(k)).addOnSuccessListener(s -> {
                    out[i] = trad(s);
                    cache.put(key, out[i]);
                    if (--left[0] == 0 && !failed[0]) done.run(Arrays.asList(out), tip);
                }).addOnFailureListener(e -> {
                    if (!failed[0]) { failed[0] = true; done.run(null, pre + "離線翻譯也失敗：" + e.getMessage()); }
                });
            }
        });
    }

    private String trad(String s) {
        if (Build.VERSION.SDK_INT < 29) return s;
        try {
            if (toTrad == null) toTrad = Transliterator.getInstance("Simplified-Traditional");
            return toTrad.transliterate(s);
        } catch (RuntimeException e) { return s; }
    }

    void close() {
        pool.shutdownNow();
        if (offline != null) { offline.close(); offline = null; }
    }
}
