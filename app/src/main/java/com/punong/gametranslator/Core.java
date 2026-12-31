package com.punong.gametranslator;

import java.util.ArrayList;
import java.util.List;

/** 不依賴安卓的邏輯，方便單獨測試。 */
final class Core {
    private Core() {}

    static final class Box {
        int l, t, r, b, lineH, lines = 1, lastW;
        String text, zh;
        Box(int l, int t, int r, int b, String text) {
            this.l = l; this.t = t; this.r = r; this.b = b; this.text = text;
            lineH = Math.max(1, b - t); lastW = r - l;
        }
    }

    static boolean cjk(char c) {
        return (c >= 0x3040 && c <= 0x30FF) || (c >= 0x3400 && c <= 0x9FFF) || (c >= 0xF900 && c <= 0xFAFF);
    }

    static String join(String a, String b) {
        if (a.isEmpty()) return b;
        if (b.isEmpty()) return a;
        char x = a.charAt(a.length() - 1), y = b.charAt(0);
        if (cjk(x) || cjk(y)) return a + b;
        if (x == '-' && Character.isLowerCase(y)) return a.substring(0, a.length() - 1) + b;
        return a + " " + b;
    }

    /** 把同一段折行的字接起來；選單那種一行一項的不接，免得翻成一坨。 */
    static List<Box> group(List<Box> lines) {
        List<Box> in = new ArrayList<>(lines), out = new ArrayList<>();
        in.sort((p, q) -> p.t != q.t ? Integer.compare(p.t, q.t) : Integer.compare(p.l, q.l));
        for (Box n : in) {
            Box best = null;
            for (Box p : out) {
                int h = Math.min(p.lineH, n.lineH), gap = n.t - p.b;
                if (Math.max(p.lineH, n.lineH) > h * 1.45) continue;
                if (gap < -h * 0.5 || gap > h * 0.9) continue;
                boolean left = Math.abs(p.l - n.l) < h * 1.5;
                boolean center = Math.abs((p.l + p.r) - (n.l + n.r)) < h * 3;
                if (!left && !center) continue;
                boolean wrapped = p.lastW > h * 9 && p.lastW >= (n.r - n.l) * 0.75;
                if (!wrapped) continue;
                best = p;
            }
            if (best == null) { out.add(n); continue; }
            best.text = join(best.text, n.text);
            best.lineH = (best.lineH * best.lines + n.lineH) / (best.lines + 1);
            best.lines++;
            best.lastW = n.r - n.l;
            best.l = Math.min(best.l, n.l); best.r = Math.max(best.r, n.r);
            best.b = Math.max(best.b, n.b);
        }
        return out;
    }

    /** 數字、單一符號、已經是中文的都不用翻。 */
    static boolean worth(String s, String lang) {
        int letters = 0, han = 0, kana = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0x3040 && c <= 0x30FF) kana++;
            else if (cjk(c)) han++;
            else if (Character.isLetter(c)) letters++;
        }
        if (lang.equals("ja")) return kana + han >= 1 || letters >= 3;
        if (lang.equals("ko")) return letters >= 1 && letters >= han;
        return letters >= 2 && letters > han + kana;
    }

    static String norm(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetterOrDigit(c)) b.append(Character.toLowerCase(c));
        }
        return b.toString();
    }

    /** 辨識偶爾會抖動一兩個字，差一點點就當成同一句；長度不同（打字機效果）就不算。 */
    static boolean same(String a, String b) {
        a = norm(a); b = norm(b);
        if (a.equals(b)) return true;
        if (Math.abs(a.length() - b.length()) > 1 || a.length() < 12 || a.length() > 600) return false;
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++)
                cur[j] = Math.min(Math.min(cur[j - 1], prev[j]) + 1,
                        prev[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[b.length()] <= a.length() * 0.08;
    }

    /** 兩組取樣點之間，亮度差超過 limit 的比例。 */
    static float changed(int[] a, int[] b, int limit) {
        if (a == null || b == null || a.length != b.length) return 1;
        int n = 0;
        for (int i = 0; i < a.length; i++) if (Math.abs(a[i] - b[i]) > limit) n++;
        return n / (float) a.length;
    }

    /** 切批次，回傳每批的結束位置。 */
    static List<Integer> batches(List<String> s, int max) {
        List<Integer> ends = new ArrayList<>();
        int n = 0;
        for (int i = 0; i < s.size(); i++) {
            int len = s.get(i).length() + 1;
            if (n > 0 && n + len > max) { ends.add(i); n = 0; }
            n += len;
        }
        if (!s.isEmpty()) ends.add(s.size());
        return ends;
    }
}
