package dev.fluidbar.mod;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/** Слова-триггеры и частицы. Частицы считаются из возраста слова, хранить их не нужно. */
final class Fx {
    static final int NONE = -1;
    private static final int HEART = 0, BROKEN = 1, FIRE = 2, RAIN = 3, SNOW = 4, STAR = 5,
            MUSIC = 6, MONEY = 7, SUN = 8,
            BUBBLE = 9, LEAF = 10, BOLT = 11;
    private static final int[] COLORS = {
        0xFFFF8FB8, 0xFFB9A0FF, 0xFFFF9A45, 0xFF7FC4FF, 0xFFCDEFFF, 0xFFFFE58A,
        0xFF8CF0C8, 0xFF9BE27A, 0xFFFFC857,
        0xFF5FD8E8, 0xFFE9A070, 0xFFC9D4FF};
    // "=слово" только целиком, иначе начало слова
    private static final String[] WORDS = {
        "love loving heart kiss =baby darling honey люб сердц поцел целу обним милый милая родн",
        "broke =break goodbye hurt pain alone lonely sorry =lost miss боль больн прощай одинок потеря разби скуча",
        "fire burn flame =hot hell огон огн горю горит горим пламя пламен жара жарк пожар",
        "rain =cry crying =cried tear дожд плач плак слез ливен мокр",
        "snow =cold winter freez =ice frozen снег снеж холод зима зимн мороз =лед замерз",
        "=star =stars shine shining dream =sky moon night звезд мечт =сон =сны небо луна ночь ночи сияй",
        "music song =sing singing dance dancing музык песн танц =пой =поет петь",
        "money cash =gold rich =bank деньг денег бабки золот богат кэш",
        "=sun sunshine summer =light bright солнц солнеч лето летн рассвет",
    };

    private static final java.util.HashMap<String, Integer> SEEN = new java.util.HashMap<>();

    static int of(String raw) {
        Integer known = SEEN.get(raw);
        if (known == null) {
            if (SEEN.size() > 2000) SEEN.clear();
            SEEN.put(raw, known = find(raw));
        }
        return known;
    }

    private static final java.util.HashMap<String, Integer> DICT = load();

    private static java.util.HashMap<String, Integer> load() {
        java.util.HashMap<String, Integer> out = new java.util.HashMap<>();
        try (java.io.BufferedReader in = new java.io.BufferedReader(new java.io.InputStreamReader(
                Fx.class.getClassLoader().getResourceAsStream("words.tsv"), "UTF-8"))) {
            for (String row; (row = in.readLine()) != null; ) {
                int tab = row.indexOf('\t');
                out.put(row.substring(0, tab), Integer.parseInt(row.substring(tab + 1)));
            }
        } catch (Throwable t) {
            Hook.log("словарь: " + t);
        }
        Hook.log("слов в словаре: " + out.size());
        return out;
    }

    private static int find(String raw) {
        String w = raw.toLowerCase().replace('ё', 'е').replaceAll("[^\\p{L}]", "");
        if (w.isEmpty()) return NONE;
        Integer exact = DICT.get(w);
        if (exact != null) return exact;
        for (int k = 0; k < WORDS.length; k++) {
            for (String stem : WORDS[k].split(" ")) {
                if (stem.charAt(0) == '=' ? w.equals(stem.substring(1)) : w.startsWith(stem)) return k;
            }
        }
        return NONE;
    }

    static int color(int kind) {
        return COLORS[kind];
    }

    private static float random(int seed) {
        double v = Math.sin(seed * 12.9898) * 43758.5453;
        return (float) (v - Math.floor(v));
    }

    static void burst(Canvas c, Paint p, int kind, float x, float y, float width, long age,
                      int count, float d) {
        if (kind == NONE || age < 0 || age > 2200) return;
        int oldColor = p.getColor();
        Paint.Style oldStyle = p.getStyle();
        p.setMaskFilter(null);
        for (int i = 0; i < count; i++) {
            float t = age / 2200f - random(i + 40) * 0.25f;
            if (t <= 0) continue;
            float side = random(i) - 0.5f;
            float px = x + side * (width + 30 * d) + (float) Math.sin(t * 7 + i) * 5 * d;
            boolean falls = kind == RAIN || kind == SNOW || kind == MONEY || kind == LEAF;
            float rise = (18 + 40 * random(i + 9)) * d * t;
            float py = y + (falls ? rise : -rise) + (random(i + 3) - 0.5f) * 14 * d;
            float s = (3 + 4 * random(i + 17)) * d;
            p.setColor(COLORS[kind]);
            p.setAlpha((int) (255 * Math.max(0, 1 - t) * Math.min(1, t * 6)));
            p.setStyle(Paint.Style.FILL);
            if (kind == HEART || kind == BROKEN) {
                float gap = kind == BROKEN ? s * 0.5f * t * 2 : 0;
                half(c, p, px - gap, py, s, -1);
                half(c, p, px + gap, py, s, 1);
            } else if (kind == FIRE) {
                c.drawCircle(px, py, s * (1 - t) * 0.8f, p);
            } else if (kind == RAIN) {
                p.setStrokeWidth(1.5f * d);
                c.drawLine(px, py, px - d, py + s * 1.8f, p);
            } else if (kind == SNOW) {
                c.drawCircle(px, py, s * 0.35f, p);
            } else if (kind == STAR || kind == SUN) {
                Path star = new Path();
                star.moveTo(px, py - s);
                star.quadTo(px, py, px + s, py);
                star.quadTo(px, py, px, py + s);
                star.quadTo(px, py, px - s, py);
                star.quadTo(px, py, px, py - s);
                c.drawPath(star, p);
            } else if (kind == BUBBLE) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(d);
                c.drawCircle(px, py, s * (0.5f + t), p);
            } else if (kind == LEAF) {
                c.save();
                c.rotate(t * 260 + i * 57, px, py);
                c.drawOval(px - s, py - s * 0.45f, px + s, py + s * 0.45f, p);
                c.restore();
            } else if (kind == BOLT) {
                p.setStrokeWidth(1.5f * d);
                c.drawLine(px, py - s, px - s * 0.5f, py, p);
                c.drawLine(px - s * 0.5f, py, px + s * 0.4f, py, p);
                c.drawLine(px + s * 0.4f, py, px - s * 0.2f, py + s, p);
            } else {
                p.setTextSize(s * 2.6f);
                c.drawText(kind == MUSIC ? "♪" : "$", px, py, p);
            }
        }
        p.setColor(oldColor);
        p.setStyle(oldStyle);
    }

    private static void half(Canvas c, Paint p, float x, float y, float s, int dir) {
        Path h = new Path();
        h.moveTo(x, y + s);
        h.cubicTo(x + dir * s * 1.6f, y - s * 0.1f, x + dir * s * 0.8f, y - s * 1.2f, x, y - s * 0.35f);
        h.close();
        c.drawPath(h, p);
    }
}
