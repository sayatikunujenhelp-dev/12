package dev.fluidbar.mod;

import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.hardware.display.DisplayManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import java.util.List;

/** Пилюля с музыкой и раскрывающаяся карточка. Всё в dp * d. */
final class Pill extends View {
    private final float d;
    private final Context ctx;
    private final WindowManager wm;
    private WindowManager.LayoutParams lp;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private MediaController player;
    private boolean shade, expanded;
    private static final float[] RESPONSE = {0.5f, 0.52f, 0.54f, 0.44f};
    private static final float[] DAMPING = {0.8f, 0.86f, 0.76f, 0.6f};
    private PlaybackState state;
    private MediaMetadata meta;
    private MediaController.Callback callback;
    // left, top, right, bottom: у каждого края своя пружина, поэтому форма тянется
    private final float[] edge = new float[4], speed = new float[4];
    private float fade, glass = 1;
    private long barUntil;
    private boolean placed, settled = true;
    private long last;
    private float downY;
    private final RenderNode content = new RenderNode("card");
    private Drawable blurBack, icon;
    private boolean noBlur;
    private String iconOf;
    private final Lyrics lyrics = new Lyrics();
    private Strip strip;
    private boolean immersive;
    private Bundle cfg = new Bundle();

    Pill(Context app) {
        super(app.createWindowContext(app.getSystemService(DisplayManager.class).getDisplay(0),
                2017, null));
        ctx = getContext();
        wm = ctx.getSystemService(WindowManager.class);
        d = ctx.getResources().getDisplayMetrics().density;
    }

    private int cfg(String key) {
        for (Object[] i : Config.ITEMS) {
            if (i[0].equals(key)) return cfg.getInt(key, (Integer) i[4]);
        }
        return 0;
    }

    private void load() {
        try {
            Bundle b = ctx.getContentResolver().call(Config.URI, "get", null, null);
            if (b != null) cfg = b;
        } catch (Throwable t) {
            Hook.log("настройки: " + t);
        }
    }

    void drawLyrics(Canvas c, TextPaint p, float x, float y, int width, int alpha) {
        if (player != null) lyrics.draw(c, p, position(), x, y, width, alpha);
    }

    private boolean cardLyrics() {
        return cfg("lyr") > 0 && lyrics.ready();
    }

    private void updateStrip() {
        if (strip == null) return;
        boolean on = getVisibility() == VISIBLE && immersive && !expanded && cfg("lyr") > 0
                && lyrics.ready();
        if (on == (strip.getVisibility() == VISIBLE)) return;
        strip.setVisibility(on ? VISIBLE : GONE);
        if (on) {
            strip.setAlpha(0);
            strip.animate().alpha(1).setStartDelay(350).setDuration(350);
        }
    }

    void drawImmersive(Canvas c, TextPaint p, float width, float top, float density) {
        if (player != null) lyrics.immersive(c, p, position(), width, top, density);
    }

    boolean hidesStock() {
        return player != null && (getVisibility() == VISIBLE || shade) && cfg("hide") == 1;
    }

    void attach() {
        load();
        ctx.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                load();
                size();
                invalidate();
            }
        }, new IntentFilter(Config.CHANGED), Context.RECEIVER_EXPORTED);
        lp = new WindowManager.LayoutParams(1, 1, 2017 /* STATUS_BAR_SUB_PANEL */,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        lp.gravity = android.view.Gravity.TOP | android.view.Gravity.LEFT;
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        lp.setFitInsetsTypes(0);
        lp.setTitle("FluidBarMod");
        lp.windowAnimations = 0;
        try {
            java.lang.reflect.Field f = WindowManager.LayoutParams.class.getField("privateFlags");
            f.setInt(lp, f.getInt(lp) | 0x40); // NO_MOVE_ANIMATION
        } catch (Throwable t) {
            Hook.log("privateFlags: " + t);
        }
        size();
        setVisibility(GONE);
        lp.preferredRefreshRate = 120f;
        setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_HIGH);
        wm.addView(this, lp);
        strip = new Strip(ctx, this);
        WindowManager.LayoutParams sp = new WindowManager.LayoutParams(-1, barHeight() + (int) (190 * d), 2017,
                lp.flags | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT);
        sp.gravity = android.view.Gravity.TOP;
        sp.layoutInDisplayCutoutMode = lp.layoutInDisplayCutoutMode;
        sp.setFitInsetsTypes(0);
        sp.setTitle("FluidBarLyrics");
        strip.setVisibility(GONE);
        sp.preferredRefreshRate = 120f;
        strip.setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_HIGH);
        wm.addView(strip, sp);
        new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                try {
                    refresh();
                } catch (Throwable t) {
                    Hook.log("обновление: " + t);
                }
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(this, 500);
            }
        });
    }

    boolean hasMusic() {
        return player != null;
    }

    void setShade(boolean open) {
        if (shade == open) return;
        shade = open;
        refresh();
    }

    private void refresh() {
        MediaController found = null, same = null;
        List<MediaController> all =
                ctx.getSystemService(MediaSessionManager.class).getActiveSessions(null);
        for (MediaController c : all) {
            if (player != null && c.getSessionToken().equals(player.getSessionToken())) same = c;
            if (found == null && playing(c)) found = c;
        }
        MediaController next = found != null ? found : same != null ? same : player;
        if (next != null && (player == null
                || !next.getSessionToken().equals(player.getSessionToken()))) {
            watch(next);
        } else if (next != null) {
            next = player;
        }
        player = next;
        boolean show = player != null && !shade
                && !ctx.getSystemService(KeyguardManager.class).isKeyguardLocked()
                && ctx.getResources().getConfiguration().orientation
                        != Configuration.ORIENTATION_LANDSCAPE;
        if (!show) expanded = false;
        setVisibility(show ? VISIBLE : GONE);
        if (player != null && cfg("lyr") > 0) {
            MediaMetadata m = meta;
            if (m != null) {
                lyrics.track(str(m, MediaMetadata.METADATA_KEY_TITLE),
                        str(m, MediaMetadata.METADATA_KEY_ARTIST),
                        m.getLong(MediaMetadata.METADATA_KEY_DURATION));
            }
        }
        updateStrip();
        if (show) {
            size();
            invalidate();
        }
    }

    private void watch(MediaController c) {
        if (player != null && callback != null) player.unregisterCallback(callback);
        state = c.getPlaybackState();
        meta = c.getMetadata();
        callback = new MediaController.Callback() {
            @Override
            public void onPlaybackStateChanged(PlaybackState s) {
                state = s;
                invalidate();
            }

            @Override
            public void onMetadataChanged(MediaMetadata m) {
                meta = m;
                invalidate();
            }

            @Override
            public void onSessionDestroyed() {
                if (player != null && player.getSessionToken().equals(c.getSessionToken())) {
                    player = null;
                    refresh();
                }
            }
        };
        c.registerCallback(callback, new android.os.Handler(android.os.Looper.getMainLooper()));
    }

    private boolean playing() {
        return state != null && state.getState() == PlaybackState.STATE_PLAYING;
    }

    private static boolean playing(MediaController c) {
        PlaybackState s = c.getPlaybackState();
        return s != null && s.getState() == PlaybackState.STATE_PLAYING;
    }

    int barHeight() {
        int id = ctx.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id != 0 ? ctx.getResources().getDimensionPixelSize(id) : (int) (32 * d);
    }

    private void size() {
        boolean big = expanded || !settled;
        int screen = ctx.getResources().getDisplayMetrics().widthPixels;
        int w = big ? screen : (int) (cfg("w") * d);
        int h = big ? barHeight() + (int) (190 * d) : barHeight();
        int x = big ? 0 : (int) pillX();
        if (!big && immersive) {
            w = screen;
            x = 0;
        }
        if (lp.width == w && lp.height == h && lp.x == x) return;
        lp.width = w;
        lp.height = h;
        lp.x = x;
        if (isAttachedToWindow()) wm.updateViewLayout(this, lp);
    }

    private static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float clamp(float v) {
        return Math.max(0, Math.min(1, v));
    }

    private int screen() {
        return ctx.getResources().getDisplayMetrics().widthPixels;
    }

    private float pillX() {
        return cfg("center") == 1 ? (screen() - cfg("w") * d) / 2 : cfg("x") * d;
    }

    private float cardHeight() {
        return (cardLyrics() ? 146 : 100) * d;
    }

    private float[] target(long now) {
        float bar = barHeight(), sw = screen();
        float ph = Math.min(cfg("h") * d, bar - 2 * d), top = (bar - ph) / 2;
        if (expanded) return new float[]{8 * d, bar, sw - 8 * d, bar + cardHeight()};
        // перед погружением сжимаемся в полосу на всю ширину
        if (now < barUntil) return new float[]{5 * d, 3 * d, sw - 5 * d, bar - d};
        if (immersive) return new float[]{(sw - ph) / 2, top, (sw + ph) / 2, top + ph};
        return new float[]{pillX(), top, pillX() + cfg("w") * d, top + ph};
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (player == null) return;
        long now = SystemClock.uptimeMillis();
        float dt = Math.min(0.032f, last == 0 ? 0.016f : (now - last) / 1000f);
        last = now;
        float[] to = target(now);
        if (!placed) {
            System.arraycopy(to, 0, edge, 0, 4);
            placed = true;
        }
        float speedUp = Math.max(0.3f, cfg("speed") / 100f);
        float loose = (35 - cfg("bounce")) / 100f * 0.9f;
        boolean moving = false;
        int steps = Math.max(1, (int) Math.ceil(dt / 0.004f));
        float step = dt / steps;
        for (int i = 0; i < 4; i++) {
            float omega = (float) (2 * Math.PI) / (RESPONSE[i] / speedUp);
            float zeta = Math.max(0.3f, Math.min(1, loose + DAMPING[i]));
            for (int n = 0; n < steps; n++) {
                speed[i] += (omega * omega * (to[i] - edge[i]) - 2 * zeta * omega * speed[i]) * step;
                edge[i] += speed[i] * step;
            }
            if (Math.abs(to[i] - edge[i]) > 0.6f || Math.abs(speed[i]) > 12) moving = true;
        }
        if (!moving) {
            System.arraycopy(to, 0, edge, 0, 4);
            java.util.Arrays.fill(speed, 0);
        }
        fade += ((expanded ? 1 : 0) - fade) * Math.min(1, dt * (expanded ? 9 : 18));
        boolean orb = immersive && !expanded && now >= barUntil;
        glass += ((orb ? 0 : 1) - glass) * Math.min(1, dt * 9);
        boolean busy = moving || now < barUntil || Math.abs((expanded ? 1 : 0) - fade) > 0.01f
                || (orb && glass > 0.02f);

        canvas.save();
        canvas.translate(getWidth() >= screen() ? 0 : -pillX(), 0);
        box.set(edge[0], edge[1], Math.max(edge[2], edge[0] + 8 * d), Math.max(edge[3], edge[1] + 8 * d));
        float r = Math.min(box.height() / 2, 30 * d);
        if (expanded && fade < 0.95f) drop(canvas);
        if (glass > 0.02f) glass(canvas, r);
        if (orb) orb(canvas);

        canvas.save();
        Path clip = new Path();
        clip.addRoundRect(box, r, r, Path.Direction.CW);
        canvas.clipPath(clip);
        int kind = mood();
        if (fade > 0.02f && kind != Fx.NONE) {
            int rgb = Fx.color(kind) & 0xFFFFFF;
            float x = box.centerX() + (float) Math.sin(now / 900.0) * box.width() * 0.3f;
            paint.setColor(0xFFFFFFFF);
            paint.setShader(new RadialGradient(x, box.bottom, box.width() * 0.6f,
                    (int) (90 * Math.min(1, fade)) << 24 | rgb, rgb, Shader.TileMode.CLAMP));
            canvas.drawRect(box, paint);
            paint.setShader(null);
        }
        if (fade > 0.02f) {
            content.setPosition(0, 0, screen(), barHeight() + (int) (190 * d));
            RecordingCanvas rc = content.beginRecording();
            card(rc);
            content.endRecording();
            content.setAlpha(Math.min(1, fade));
            float blur = (1 - fade) * 16 * d;
            content.setRenderEffect(blur > 1
                    ? RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.DECAL) : null);
            canvas.drawRenderNode(content);
        } else if (!immersive && !expanded) {
            small(canvas);
        }
        canvas.restore();
        canvas.restore();

        settled = !busy;
        if (busy) {
            postInvalidateOnAnimation();
        } else {
            last = 0;
            post(this::size);
            if (!immersive && playing()) {
                if (expanded) postInvalidateOnAnimation();
                else postInvalidateDelayed(16); // эквалайзер
            }
        }
    }

    /** Капля, отрывающаяся от выреза камеры. */
    private void drop(Canvas canvas) {
        float gap = Math.max(0, 1 - fade);
        paint.setColor((int) (160 * gap) << 24 | 0xFFFFFF);
        canvas.drawCircle(screen() / 2f, barHeight() / 2f + fade * 9 * d, 7 * d * gap + d, paint);
    }

    /** Размытый фон, лёгкий тон и светящийся ободок. */
    private void glass(Canvas canvas, float r) {
        if (blurBack == null && !noBlur) {
            try {
                Object root = View.class.getMethod("getViewRootImpl").invoke(this);
                blurBack = (Drawable) root.getClass().getMethod("createBackgroundBlurDrawable").invoke(root);
                blurBack.getClass().getMethod("setBlurRadius", int.class).invoke(blurBack, (int) (24 * d));
            } catch (Throwable e) {
                noBlur = true;
                Hook.log("размытие: " + e);
            }
        }
        if (blurBack != null) {
            try {
                blurBack.getClass().getMethod("setCornerRadius", float.class).invoke(blurBack, r);
                blurBack.setAlpha((int) (255 * glass));
                blurBack.setBounds((int) box.left, (int) box.top, (int) box.right, (int) box.bottom);
                blurBack.draw(canvas);
            } catch (Throwable e) {
                noBlur = true;
                blurBack = null;
            }
        }
        boolean blurred = blurBack != null && wm.isCrossWindowBlurEnabled();
        float a = glass * cfg("alpha") / 100f * (blurred ? 0.55f : 0.95f);
        paint.setShader(new LinearGradient(0, box.top, 0, box.bottom,
                new int[]{0xFF4A4456, 0xFF25212F, 0xFF524A61}, null, Shader.TileMode.CLAMP));
        paint.setAlpha((int) (255 * a));
        canvas.drawRoundRect(box, r, r, paint);
        paint.setShader(null);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(5 * d);
        paint.setColor((int) (36 * glass) << 24 | 0xFFFFFF);
        RectF in = new RectF(box);
        in.inset(2.5f * d, 2.5f * d);
        canvas.drawRoundRect(in, Math.max(0, r - 2 * d), Math.max(0, r - 2 * d), paint);
        paint.setStrokeWidth(1.3f * d);
        paint.setShader(new LinearGradient(box.left, box.top, box.right, box.bottom,
                new int[]{0xD0FFFFFF, 0x38FFFFFF, 0x38FFFFFF, 0xB0FFFFFF},
                new float[]{0, 0.3f, 0.7f, 1}, Shader.TileMode.CLAMP));
        paint.setAlpha((int) (255 * glass));
        canvas.drawRoundRect(box, r, r, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
    }

    private void orb(Canvas canvas) {
        int kind = mood();
        Strip.halo(canvas, paint, Strip.cameraX(this), barHeight() / 2f + cfg("camy") * d, d,
                kind == Fx.NONE ? 0xB39CFF : Fx.color(kind) & 0xFFFFFF);
        if (playing()) postInvalidateOnAnimation();
    }

    int option(String key) {
        return cfg(key);
    }

    int mood() {
        return player == null ? Fx.NONE : lyrics.mood(position());
    }

    private Bitmap art(MediaMetadata m) {
        if (m == null) return null;
        Bitmap b = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        return b != null ? b : m.getBitmap(MediaMetadata.METADATA_KEY_ART);
    }

    private void cover(Canvas canvas, Bitmap art, RectF at, float radius) {
        paint.setColor(0xFFB9A6FF);
        if (art == null) {
            canvas.drawRoundRect(at, radius, radius, paint);
            return;
        }
        canvas.save();
        Path p = new Path();
        p.addRoundRect(at, radius, radius, Path.Direction.CW);
        canvas.clipPath(p);
        canvas.drawBitmap(art, null, at, paint);
        canvas.restore();
    }

    /** Свёрнутый вид: значок плеера, название и эквалайзер. */
    private void small(Canvas canvas) {
        String pkg = player.getPackageName();
        if (!pkg.equals(iconOf)) {
            iconOf = pkg;
            try {
                icon = ctx.getPackageManager().getApplicationIcon(pkg);
            } catch (Exception e) {
                icon = null;
            }
        }
        float i = box.height() - 8 * d, x = box.left + 5 * d, y = box.top + 4 * d;
        if (i <= 0) return;
        if (icon != null) {
            icon.setBounds((int) x, (int) y, (int) (x + i), (int) (y + i));
            icon.draw(canvas);
        }
        line(canvas, str(meta, MediaMetadata.METADATA_KEY_TITLE), x + i + 5 * d,
                box.centerY() + 4 * d, box.right - x - i - 32 * d, 11 * d, 0xFFFFFFFF);
        paint.setColor(0xFFFFFFFF);
        double t = SystemClock.uptimeMillis() / 140.0;
        for (int n = 0; n < 4; n++) {
            float level = playing() ? (float) Math.abs(Math.sin(t * (1 + n * 0.23) + n * 1.7)) : 0;
            float half = (1.5f + 4 * level) * d, bx = box.right - (21 - n * 4) * d;
            canvas.drawRoundRect(bx, box.centerY() - half, bx + 2 * d, box.centerY() + half, d, d, paint);
        }
    }

    private static String time(long ms) {
        long s = Math.max(0, ms / 1000);
        return String.format(java.util.Locale.US, "%02d:%02d", s / 60, s % 60);
    }

    /** Карточка рисуется в конечном положении, растущая форма её только обрезает. */
    private void card(Canvas canvas) {
        MediaMetadata m = meta;
        float top = barHeight(), left = 8 * d, right = screen() - 8 * d;
        RectF art = new RectF(left + 14 * d, top + 13 * d, left + 76 * d, top + 75 * d);
        cover(canvas, art(m), art, 14 * d);
        float tx = art.right + 12 * d, width = right - 164 * d - tx;
        line(canvas, str(m, MediaMetadata.METADATA_KEY_TITLE), tx, top + 32 * d, width, 15 * d, 0xFFFFFFFF);
        line(canvas, str(m, MediaMetadata.METADATA_KEY_ARTIST), tx, top + 50 * d, width, 12 * d, 0xB3FFFFFF);
        long dur = m == null ? 0 : m.getLong(MediaMetadata.METADATA_KEY_DURATION);
        float done = dur > 0 ? clamp(position() / (float) dur) : 0, y = top + 66 * d;
        paint.setColor(0x44FFFFFF);
        canvas.drawRoundRect(tx, y, tx + width, y + 3 * d, 2 * d, 2 * d, paint);
        paint.setColor(0xFFFFFFFF);
        canvas.drawRoundRect(tx, y, tx + width * done, y + 3 * d, 2 * d, 2 * d, paint);
        canvas.drawCircle(tx + width * done, y + 1.5f * d, 5 * d, paint);
        String t = time(position()) + " / " + time(dur);
        text.setTextSize(11 * d);
        line(canvas, t, right - 16 * d - text.measureText(t), top + 77 * d, 110 * d, 11 * d, 0xB3FFFFFF);

        float cy = top + 38 * d, cx = right - 108 * d;
        paint.setColor(0xFFFFFFFF);
        skip(canvas, right - 144 * d, cy, -1);
        if (playing()) {
            canvas.drawRoundRect(cx - 7 * d, cy - 9 * d, cx - 2 * d, cy + 9 * d, 2 * d, 2 * d, paint);
            canvas.drawRoundRect(cx + 2 * d, cy - 9 * d, cx + 7 * d, cy + 9 * d, 2 * d, 2 * d, paint);
        } else {
            triangle(canvas, cx - 6 * d, cy, 14 * d, 10 * d);
        }
        skip(canvas, right - 72 * d, cy, 1);
        if (cardLyrics()) {
            float bx = right - 30 * d;
            for (int i = 0; i < 3; i++) {
                canvas.drawRoundRect(bx - 10 * d, cy + (i * 7 - 8) * d, bx + (i == 0 ? 10 : 2) * d,
                        cy + (i * 7 - 5.5f) * d, d, d, paint);
            }
            canvas.drawCircle(bx + 6 * d, cy + 6 * d, 3 * d, paint);
            canvas.drawRect(bx + 7.5f * d, cy - 3 * d, bx + 9 * d, cy + 6 * d, paint);
            text.setTextSize(14 * d);
            text.setFakeBoldText(true);
            lyrics.draw(canvas, text, position(), left + 16 * d, top + 92 * d,
                    (int) (right - left - 32 * d), 255);
            text.setFakeBoldText(false);
        }
    }

    private void triangle(Canvas c, float x, float cy, float width, float half) {
        Path p = new Path();
        p.moveTo(x, cy - half);
        p.lineTo(x + width, cy);
        p.lineTo(x, cy + half);
        p.close();
        c.drawPath(p, paint);
    }

    private void skip(Canvas c, float cx, float cy, int dir) {
        c.save();
        c.scale(dir, 1, cx, cy);
        triangle(c, cx - 11 * d, cy, 10 * d, 8 * d);
        triangle(c, cx - d, cy, 10 * d, 8 * d);
        c.drawRect(cx + 9 * d, cy - 8 * d, cx + 12 * d, cy + 8 * d, paint);
        c.restore();
    }

    private void line(Canvas c, String s, float x, float y, float width, float size, int color) {
        text.setTextSize(size);
        text.setColor(color);
        c.drawText(TextUtils.ellipsize(s, text, Math.max(0, width), TextUtils.TruncateAt.END)
                .toString(), x, y, text);
    }

    private static String str(MediaMetadata m, String key) {
        CharSequence s = m == null ? null : m.getText(key);
        return s == null ? "" : s.toString();
    }

    private long position() {
        PlaybackState s = state;
        if (s == null) return 0;
        long p = s.getPosition();
        if (s.getState() == PlaybackState.STATE_PLAYING) {
            p += (long) ((SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime())
                    * s.getPlaybackSpeed());
        }
        return p;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_OUTSIDE) {
            toggle(false);
            return false;
        }
        if (e.getAction() == MotionEvent.ACTION_DOWN) downY = e.getY();
        if (e.getAction() != MotionEvent.ACTION_UP || player == null) return true;
        float x = e.getX() + (getWidth() >= screen() ? 0 : pillX()), swipe = e.getY() - downY;
        if (!expanded && swipe > 24 * d) {
            openShade();
        } else if (!expanded && immersive) {
            immersive = false;
            barUntil = 0;
            // пилюля собирается обратно из полосы на всю ширину
            edge[0] = 5 * d;
            edge[1] = 3 * d;
            edge[2] = screen() - 5 * d;
            edge[3] = barHeight() - d;
            glass = 1;
            settled = false;
            updateStrip();
            size();
            invalidate();
        } else if (!expanded) {
            toggle(true);
        } else if (swipe < -30 * d || !box.contains(x, e.getY())) {
            toggle(false);
        } else if (e.getY() < box.top + 62 * d && x > box.right - 162 * d) {
            MediaController.TransportControls c = player.getTransportControls();
            if (x > box.right - 51 * d) {
                if (cardLyrics()) {
                    immersive = true;
                    barUntil = SystemClock.uptimeMillis() + 420;
                    toggle(false);
                }
            } else if (x > box.right - 90 * d) c.skipToNext();
            else if (x > box.right - 126 * d) {
                if (playing()) c.pause();
                else c.play();
            } else c.skipToPrevious();
            postDelayed(this::invalidate, 150);
        }
        return true;
    }

    private void openShade() {
        try {
            Object bar = ctx.getSystemService("statusbar");
            bar.getClass().getMethod("expandNotificationsPanel").invoke(bar);
        } catch (Throwable t) {
            Hook.log("шторка: " + t);
        }
    }

    private void toggle(boolean open) {
        if (expanded == open) return;
        expanded = open;
        settled = false;
        updateStrip();
        size();
        invalidate();
    }
}
