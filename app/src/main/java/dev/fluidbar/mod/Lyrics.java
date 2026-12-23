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

    /** Текущая строка с подсветкой слов; если она короткая, ниже следующая. */
    void draw(Canvas canvas, TextPaint paint, long pos, float x, float y, int width, int alpha) {
        TreeMap<Long, String> l = lines;
        if (l == null || l.isEmpty() || width <= 0) return;
        Map.Entry<Long, String> cur = l.floorEntry(pos);
        String now = cur == null ? "♪" : cur.getValue();
        long start = cur == null ? 0 : cur.getKey();
        Long next = l.higherKey(cur == null ? -1L : start);
        paint.setTextAlign(android.graphics.Paint.Align.LEFT);
        boolean oneLine = paint.measureText(now) <= width;
        String after = oneLine && next != null ? "\n" + l.get(next) : "";
        SpannableStringBuilder s = new SpannableStringBuilder(now + after);
        long gap = next == null ? 4000 : next - start;
        long length = Math.max(1, Math.min(Math.round(gap * 0.82), Math.max(380, now.length() * 58L)));
        // слово загорается, когда доходит его доля времени строки
        int lit = 0;
        while (cur != null && lit < now.length()
                && start + length * lit / now.length() <= pos) {
            int space = now.indexOf(' ', lit);
            lit = space < 0 ? now.length() : space + 1;
        }
        color(s, 0, lit, (alpha << 24) | 0xFFFFFF);
        color(s, lit, now.length(), (alpha * 45 / 100 << 24) | 0xFFFFFF);
        color(s, now.length(), s.length(), (alpha * 35 / 100 << 24) | 0xFFFFFF);
        paint.setColor((alpha << 24) | 0xFFFFFF);
        StaticLayout layout = StaticLayout.Builder.obtain(s, 0, s.length(), paint, width)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setEllipsize(TextUtils.TruncateAt.END)
                .setMaxLines(2)
                .build();
        canvas.save();
        canvas.translate(x, y);
        layout.draw(canvas);
        canvas.restore();
    }

    private static void color(SpannableStringBuilder s, int from, int to, int color) {
        if (to > from) s.setSpan(new ForegroundColorSpan(color), from, to, 0);
    }
}
