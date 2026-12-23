package dev.fluidbar.mod;

import android.graphics.Canvas;
import android.text.*;
import android.text.style.ForegroundColorSpan;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.*;

/** Синхронный текст с lrclib.net и его отрисовка не более чем в две строки. */
final class Lyrics {
    private static final Pattern TAG = Pattern.compile("\\[(\\d+):(\\d+(?:\\.\\d+)?)\\]");
    private static final String JUNK = "(?i)\\s*[(\\[][^)\\]]*\\b(official|video|audio|lyrics?|remaster(ed)?|feat|ft|prod|with|sped up|slowed)\\b[^)\\]]*[)\\]]";
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Map<String, TreeMap<Long, String>> cache = new HashMap<>();
    private volatile TreeMap<Long, String> lines;
    private volatile String key = "";

    void track(String title, String artist, long durationMs) {
        String k = title + "|" + artist;
        if (title.isEmpty() || k.equals(key)) return;
        key = k;
        lines = null;
        io.execute(() -> {
            if (!k.equals(key)) return;
            try {
                TreeMap<Long, String> found = cache.get(k);
                if (found == null) {
                    found = fetch(title, artist, durationMs);
                    cache.put(k, found);
                }
                if (k.equals(key)) lines = found;
                Hook.log("текст: " + found.size() + " строк");
            } catch (Throwable t) {
                Hook.log("текст: " + t);
                if (k.equals(key)) key = ""; // повторим позже
            }
        });
    }

    boolean ready() {
        TreeMap<Long, String> l = lines;
        return l != null && !l.isEmpty();
    }

    private static TreeMap<Long, String> fetch(String title, String artist, long ms) throws Exception {
        String clean = title.replaceAll(JUNK, "").trim();
        String first = artist.split("\\s*(,|&|;| feat\\.? | ft\\.? )\\s*")[0];
        String[][] tries = {{title, artist}, {clean, first}, {clean, ""}};
        for (String[] t : tries) {
            String body = get("https://lrclib.net/api/search?track_name=" + URLEncoder.encode(t[0], "UTF-8")
                    + (t[1].isEmpty() ? "" : "&artist_name=" + URLEncoder.encode(t[1], "UTF-8")));
            JSONArray found = new JSONArray(body);
            String best = null;
            double bestDiff = t[1].isEmpty() ? 3 : 10;
            for (int i = 0; i < found.length(); i++) {
                JSONObject o = found.getJSONObject(i);
                if (o.isNull("syncedLyrics")) continue;
                double diff = ms > 0 ? Math.abs(o.optDouble("duration") - ms / 1000.0) : 0;
                if (diff <= bestDiff) {
                    best = o.getString("syncedLyrics");
                    bestDiff = diff;
                }
            }
            if (best != null) return parse(best);
        }
        return new TreeMap<>();
    }

    private static TreeMap<Long, String> parse(String lrc) {
        TreeMap<Long, String> out = new TreeMap<>();
        for (String row : lrc.split("\n")) {
            Matcher m = TAG.matcher(row);
            String words = row.replaceAll(TAG.pattern(), "").trim();
            while (m.find()) {
                long time = Long.parseLong(m.group(1)) * 60000
                        + Math.round(Double.parseDouble(m.group(2)) * 1000);
                out.put(time, words.isEmpty() ? "♪" : words);
            }
        }
        return out;
    }

    private static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        c.setRequestProperty("User-Agent", "FluidBar mod");
        try (InputStream in = c.getInputStream()) {
            return new String(in.readAllBytes(), "UTF-8");
        } finally {
            c.disconnect();
        }
    }

    /** Карточка: бледная предыдущая строка и текущая; всего не больше двух строк. */
    void draw(Canvas canvas, TextPaint paint, long pos, float x, float y, int width, int alpha) {
        TreeMap<Long, String> l = lines;
        if (l == null || l.isEmpty() || width <= 0) return;
        Map.Entry<Long, String> cur = l.floorEntry(pos);
        String now = cur == null ? "♪" : cur.getValue();
        long start = cur == null ? 0 : cur.getKey();
        Long next = l.higherKey(cur == null ? -1L : start);
        Map.Entry<Long, String> prev = cur == null ? null : l.lowerEntry(start);
        paint.setTextAlign(android.graphics.Paint.Align.LEFT);
        String before = prev != null && paint.measureText(now) <= width ? TextUtils.ellipsize(
                prev.getValue(), paint, width * 0.95f, TextUtils.TruncateAt.END) + "\n" : "";
        long gap = next == null ? 4000 : next - start;
        long length = Math.max(1, Math.min(Math.round(gap * 0.82), Math.max(380, now.length() * 58L)));
        int lit = 0;
        while (cur != null && lit < now.length() && start + length * lit / now.length() <= pos) {
            int space = now.indexOf(' ', lit);
            lit = space < 0 ? now.length() : space + 1;
        }
        SpannableStringBuilder s = new SpannableStringBuilder(before + now);
        int from = before.length();
        color(s, 0, from, (alpha * 35 / 100 << 24) | 0xFFFFFF);
        color(s, from, from + lit, (alpha << 24) | 0xFFFFFF);
        color(s, from + lit, s.length(), (alpha * 45 / 100 << 24) | 0xFFFFFF);
        for (int i = 0; i < lit; ) {
            int end = now.indexOf(' ', i);
            if (end < 0) end = now.length();
            int kind = Fx.of(now.substring(i, end));
            if (kind != Fx.NONE) {
                color(s, from + i, from + end, (alpha << 24) | (Fx.color(kind) & 0xFFFFFF));
            }
            i = end + 1;
        }
        paint.setColor((alpha << 24) | 0xFFFFFF);
        StaticLayout layout = StaticLayout.Builder.obtain(s, 0, s.length(), paint, width)
                .setEllipsize(TextUtils.TruncateAt.END)
                .setMaxLines(2)
                .build();
        canvas.save();
        canvas.translate(x, y);
        layout.draw(canvas);
        for (int i = 0; cur != null && i < lit; ) {
            int end = now.indexOf(' ', i);
            if (end < 0) end = now.length();
            int line = layout.getLineForOffset(from + i);
            float a = layout.getPrimaryHorizontal(from + i);
            float w = paint.measureText(now, i, end);
            Fx.burst(canvas, paint, Fx.of(now.substring(i, end)), a + w / 2,
                    layout.getLineBaseline(line), w,
                    pos - (start + length * i / Math.max(1, now.length())), 6,
                    paint.getTextSize() / 14);
            i = end + 1;
        }
        canvas.restore();
    }

    /** Крупный текст: слова выплывают из размытия по одному, до двух строк на экране. */
    void immersive(Canvas canvas, TextPaint paint, long pos, float width, float top, float d) {
        TreeMap<Long, String> l = lines;
        if (l == null || l.isEmpty()) return;
        Map.Entry<Long, String> cur = l.floorEntry(pos);
        String now = cur == null ? "♪" : cur.getValue();
        long start = cur == null ? 0 : cur.getKey();
        Long next = l.higherKey(cur == null ? -1L : start);
        Map.Entry<Long, String> prev = cur == null ? null : l.lowerEntry(start);
        paint.setTextAlign(android.graphics.Paint.Align.LEFT);
        paint.setMaskFilter(null);
        if (prev != null) {
            paint.setTextSize(14 * d);
            paint.setColor(0x66FFFFFF);
            String p = TextUtils.ellipsize(prev.getValue(), paint, width - 48 * d,
                    TextUtils.TruncateAt.END).toString();
            canvas.drawText(p, (width - paint.measureText(p)) / 2, top + 18 * d, paint);
        }
        paint.setTextSize(20 * d);
        String[] words = now.split(" +");
        float space = paint.measureText(" ");
        List<List<Integer>> rows = new ArrayList<>();
        List<Integer> row = new ArrayList<>();
        float used = 0;
        for (int i = 0; i < words.length; i++) {
            float w = paint.measureText(words[i]);
            if (!row.isEmpty() && used + space + w > width - 48 * d) {
                rows.add(row);
                row = new ArrayList<>();
                used = 0;
            }
            used += (row.isEmpty() ? 0 : space) + w;
            row.add(i);
        }
        rows.add(row);
        long gap = next == null ? 4000 : next - start;
        long length = Math.max(1, Math.min(Math.round(gap * 0.82), Math.max(380, now.length() * 58L)));
        long[] at = new long[words.length];
        int chars = 0, sung = 0;
        for (int i = 0; i < words.length; i++) {
            at[i] = start + length * chars / Math.max(1, now.length());
            if (at[i] <= pos) sung = i;
            chars += words[i].length() + 1;
        }
        int first = 0;
        for (int r = 0; r < rows.size(); r++) {
            if (rows.get(r).contains(sung)) first = r / 2 * 2;
        }
        for (int r = first; r < Math.min(rows.size(), first + 2); r++) {
            float total = -space;
            for (int i : rows.get(r)) total += paint.measureText(words[i]) + space;
            float x = (width - total) / 2, y = top + 46 * d + (r - first) * 28 * d;
            for (int i : rows.get(r)) {
                float t = Math.max(0, Math.min(1, (pos - at[i]) / 260f));
                if (t > 0) {
                    int kind = Fx.of(words[i]);
                    int rgb = kind == Fx.NONE ? 0xFFFFFF : Fx.color(kind) & 0xFFFFFF;
                    paint.setColor(((int) (255 * t) << 24) | rgb);
                    // только три степени размытия: иначе глифы пересчитываются каждый кадр
                    paint.setMaskFilter(t < 1 ? blur((int) ((1 - t) * 2.99f), d) : null);
                    canvas.drawText(words[i], x, y + (1 - t) * 8 * d, paint);
                    float w = paint.measureText(words[i]);
                    Fx.burst(canvas, paint, kind, x + w / 2, y - 7 * d, w, pos - at[i], 16, d);
                    paint.setTextSize(20 * d);
                }
                x += paint.measureText(words[i]) + space;
            }
        }
        paint.setMaskFilter(null);
    }

    /** Настроение: последнее слово-триггер, уже прозвучавшее в этой или прошлой строке. */
    int mood(long pos) {
        TreeMap<Long, String> l = lines;
        if (l == null) return Fx.NONE;
        Map.Entry<Long, String> cur = l.floorEntry(pos);
        if (cur == null) return Fx.NONE;
        Long next = l.higherKey(cur.getKey());
        Map.Entry<Long, String> prev = l.lowerEntry(cur.getKey());
        int found = Fx.NONE;
        if (prev != null) {
            for (String word : prev.getValue().split(" +")) {
                int k = Fx.of(word);
                if (k != Fx.NONE) found = k;
            }
        }
        String now = cur.getValue();
        long gap = next == null ? 4000 : next - cur.getKey();
        long length = Math.max(1, Math.min(Math.round(gap * 0.82), Math.max(380, now.length() * 58L)));
        int at = 0;
        for (String word : now.split(" +")) {
            if (cur.getKey() + length * at / Math.max(1, now.length()) > pos) break;
            int k = Fx.of(word);
            if (k != Fx.NONE) found = k;
            at += word.length() + 1;
        }
        return found;
    }

    private final android.graphics.BlurMaskFilter[] blurs = new android.graphics.BlurMaskFilter[3];

    private android.graphics.BlurMaskFilter blur(int step, float d) {
        if (blurs[step] == null) {
            blurs[step] = new android.graphics.BlurMaskFilter((step * 2.5f + 1) * d,
                    android.graphics.BlurMaskFilter.Blur.NORMAL);
        }
        return blurs[step];
    }

    private static void color(SpannableStringBuilder s, int from, int to, int color) {
        if (to > from) s.setSpan(new ForegroundColorSpan(color), from, to, 0);
    }
}
