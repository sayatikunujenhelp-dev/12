package dev.fluidbar.mod;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.text.TextPaint;
import android.view.DisplayCutout;
import android.view.View;
import android.view.WindowInsets;
import java.util.List;

/** Полное погружение: сияние под настроение строки, частицы, ореол камеры и текст. */
final class Strip extends View {
    private final Pill pill;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private int tone = 0xB39CFF;
    private long since;
    private int frames;

    Strip(Context c, Pill pill) {
        super(c);
        this.pill = pill;
    }

    /** Центр выреза камеры по горизонтали. */
    static float cameraX(View v) {
        WindowInsets in = v.getRootWindowInsets();
        DisplayCutout cut = in == null ? null : in.getDisplayCutout();
        if (cut != null) {
            List<Rect> rects = cut.getBoundingRects();
            for (Rect r : rects) {
                if (r.top <= 0 && r.width() < v.getResources().getDisplayMetrics().widthPixels / 3) {
                    return r.exactCenterX();
                }
            }
        }
        return v.getResources().getDisplayMetrics().widthPixels / 2f;
    }

    /** Дышащий ореол вокруг камеры с двумя кометами на орбите. */
    static void halo(Canvas c, Paint p, float x, float y, float d, int rgb) {
        float t = SystemClock.uptimeMillis() / 1000f;
        float breath = 0.5f + 0.5f * (float) Math.sin(t * 2.6f);
        float glow = (20 + 5 * breath) * d;
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFFFFFF);
        p.setShader(new RadialGradient(x, y, glow,
                new int[]{rgb, 0xCC000000 | rgb, 0x55000000 | rgb, rgb},
                new float[]{0.3f, 0.46f, 0.66f, 1}, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, glow, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(1.6f * d);
        Matrix turn = new Matrix();
        turn.setRotate(t * 130 % 360, x, y);
        SweepGradient tail = new SweepGradient(x, y,
                new int[]{rgb, 0xFFFFFFFF, rgb, 0xFF000000 | rgb, rgb},
                new float[]{0, 0.4f, 0.41f, 0.9f, 1});
        tail.setLocalMatrix(turn);
        p.setShader(tail);
        c.drawCircle(x, y, (10.5f + breath) * d, p);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 5; i++) {
            double a = -t * (0.7 + i * 0.13) + i * 1.3;
            float far = (15 + 4 * (float) Math.sin(t * 1.7 + i)) * d;
            p.setColor(0xFFFFFF);
            p.setAlpha(90 + 30 * i);
            c.drawCircle(x + (float) Math.cos(a) * far * 1.5f, y + (float) Math.sin(a) * far * 0.7f,
                    (0.7f + 0.2f * i) * d, p);
        }
        p.setAlpha(255);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float d = getResources().getDisplayMetrics().density;
        float w = getWidth(), h = getHeight(), t = SystemClock.uptimeMillis() / 1000f;
        int kind = pill.mood();
        int want = kind == Fx.NONE ? 0xB39CFF : Fx.color(kind) & 0xFFFFFF;
        tone = blend(tone, want, 0.05f);

        paint.setColor(0xFFFFFFFF);
        paint.setShader(new LinearGradient(0, 0, 0, h,
                new int[]{0xE6080610, 0x99080610, 0x00080610}, new float[]{0, 0.6f, 1},
                Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h, paint);
        // три медленно плывущих пятна света
        for (int i = 0; i < 3; i++) {
            float x = w * (0.2f + 0.3f * i) + (float) Math.sin(t * (0.35f + i * 0.11f) + i * 2) * w * 0.18f;
            float y = h * 0.22f + (float) Math.cos(t * 0.5f + i) * h * 0.12f;
            float radius = w * 0.42f;
            paint.setShader(new RadialGradient(x, y, radius, 0x42000000 | tone, tone,
                    Shader.TileMode.CLAMP));
            canvas.drawCircle(x, y, radius, paint);
        }
        paint.setShader(null);

        // пыль в воздухе; с настроением она превращается в дождь, снег, искры и так далее
        for (int i = 0; i < 26; i++) {
            float seed = (i * 0.618034f) % 1;
            float life = (t * (0.08f + 0.1f * ((i * 0.37f) % 1)) + seed) % 1;
            boolean falls = kind == 3 || kind == 4 || kind == 7 || kind == 10;
            float y = h * (falls ? life : 1 - life);
            float x = w * ((i * 0.381966f) % 1) + (float) Math.sin(t + i) * 9 * d;
            float alpha = (float) Math.sin(Math.PI * life);
            paint.setColor(0xFF000000 | tone);
            paint.setAlpha((int) (150 * alpha));
            canvas.drawCircle(x, y, (0.8f + 1.4f * seed) * d, paint);
            if (kind != Fx.NONE && i % 3 == 0) {
                Fx.burst(canvas, paint, kind, x, y, 0, (long) (life * 1600), 1, d);
            }
        }
        paint.setAlpha(255);
        halo(canvas, paint, cameraX(this), pill.barHeight() / 2f + pill.option("camy") * d, d, tone);

        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setShadowLayer(10 * d, 0, 0, 0x99000000 | tone);
        pill.drawImmersive(canvas, text, w, pill.barHeight() + pill.option("texty") * d, d);
        long now = SystemClock.uptimeMillis();
        if (now - since > 5000) {
            if (since != 0 && now - since < 6000) Hook.log("fps погружения: " + frames * 1000 / (now - since));
            since = now;
            frames = 0;
        }
        frames++;
        postInvalidateOnAnimation();
    }

    private static int blend(int a, int b, float t) {
        int out = 0;
        for (int s = 0; s <= 16; s += 8) {
            int from = a >> s & 255, to = b >> s & 255;
            int v = from + Math.round((to - from) * t);
            if (v == from && to != from) v += to > from ? 1 : -1;
            out |= v << s;
        }
        return out;
    }
}
