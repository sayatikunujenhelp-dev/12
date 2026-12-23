package dev.fluidbar.mod;

import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.*;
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
    private float pos, vel;   // пружина: 0 = пилюля, 1 = карточка
    private long last, pausedAt;
    private float downY;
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
        strip.setVisibility(on ? VISIBLE : GONE);
    }

    void drawImmersive(Canvas c, TextPaint p, float width, float top, float density) {
        if (player != null) lyrics.immersive(c, p, position(), width, top, density);
    }

    boolean hidesStock() {
        return getVisibility() == VISIBLE && cfg("hide") == 1;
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
        wm.addView(this, lp);
        strip = new Strip(ctx, this);
        WindowManager.LayoutParams sp = new WindowManager.LayoutParams(-1, barHeight() + (int) (130 * d), 2017,
                lp.flags | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT);
        sp.gravity = android.view.Gravity.TOP;
        sp.layoutInDisplayCutoutMode = lp.layoutInDisplayCutoutMode;
        sp.setFitInsetsTypes(0);
        sp.setTitle("FluidBarLyrics");
        strip.setVisibility(GONE);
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
        MediaController found = null;
        List<MediaController> all =
                ctx.getSystemService(MediaSessionManager.class).getActiveSessions(null);
        for (MediaController c : all) {
            if (playing(c)) {
                found = c;
                break;
            }
        }
        long now = SystemClock.uptimeMillis();
        if (found != null) {
            player = found;
            pausedAt = 0;
        } else if (player != null) {
            // после паузы держим пилюлю 30 секунд, чтобы можно было продолжить
            if (pausedAt == 0) pausedAt = now;
            if (now - pausedAt > 30000 && !expanded) player = null;
        }
        boolean show = player != null && !shade
                && !ctx.getSystemService(KeyguardManager.class).isKeyguardLocked()
                && ctx.getResources().getConfiguration().orientation
                        != Configuration.ORIENTATION_LANDSCAPE;
        if (!show) expanded = false;
        setVisibility(show ? VISIBLE : GONE);
        if (player != null && cfg("lyr") > 0) {
            MediaMetadata m = player.getMetadata();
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

    private static boolean playing(MediaController c) {
        PlaybackState s = c.getPlaybackState();
        return s != null && s.getState() == PlaybackState.STATE_PLAYING;
    }

    int barHeight() {
        int id = ctx.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id != 0 ? ctx.getResources().getDimensionPixelSize(id) : (int) (32 * d);
    }

    private void size() {
        boolean big = expanded || pos > 0.01f;
        int screen = ctx.getResources().getDisplayMetrics().widthPixels;
        int w = big ? screen : (int) ((cfg("w") + 4) * d);
        int h = big ? barHeight() + (int) ((cardLyrics() ? 200 : 150) * d) : barHeight();
        int x = big ? 0 : (int) (cfg("x") * d);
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

    @Override
    protected void onDraw(Canvas canvas) {
        if (player == null) return;
        long now = SystemClock.uptimeMillis();
        float dt = Math.min(0.032f, last == 0 ? 0.016f : (now - last) / 1000f);
        last = now;
        float target = expanded ? 1 : 0;
        vel += ((target - pos) * cfg("stiff") - vel * cfg("damp")) * dt;
        pos += vel * dt;
        boolean moving = Math.abs(target - pos) > 0.002f || Math.abs(vel) > 0.02f;
        if (!moving) {
            pos = target;
            vel = 0;
            last = 0;
        }

        float bar = barHeight(), screen = ctx.getResources().getDisplayMetrics().widthPixels;
        boolean big = expanded || pos > 0.01f;
        float left = getWidth() >= screen ? cfg("x") * d : 0;
        float pillH = Math.min(cfg("h") * d, bar - 2 * d), top = (bar - pillH) / 2;
        float pw = cfg("w") * d;
        if (immersive) {
            left = (getWidth() >= screen ? screen : getWidth()) / 2 - pillH / 2;
            pw = pillH;
        }
        box.set(mix(left, 10 * d, pos), mix(top, bar + 4 * d, pos),
                mix(left + pw, screen - 10 * d, pos), mix(top + pillH, bar + (cardLyrics() ? 184 : 134) * d, pos));
        float r = mix(pillH / 2, 28 * d, pos);

        setAlpha(mix(cfg("alpha") / 100f, 1f, Math.max(0, Math.min(1, pos))));
        if (immersive && !expanded && pos < 0.05f) {
            paint.setShader(new RadialGradient(box.centerX(), box.centerY(), pillH,
                    new int[]{0xFFFFE2A8, 0x66FFC46B, 0x00FFC46B}, new float[]{0.25f, 0.55f, 1},
                    Shader.TileMode.CLAMP));
            canvas.drawCircle(box.centerX(), box.centerY(), pillH, paint);
            paint.setShader(null);
            if (moving) postInvalidateOnAnimation();
            else post(this::size);
            return;
        }
        paint.setShader(new LinearGradient(box.left, box.top, box.right, box.bottom,
                new int[]{0xFF2B2440, 0xFF352C55, 0xFF1E3048}, null, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(box, r, r, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(d);
        paint.setColor(0x55FFFFFF);
        canvas.drawRoundRect(box, r, r, paint);
        paint.setStyle(Paint.Style.FILL);

        MediaMetadata m = player.getMetadata();
        String title = str(m, MediaMetadata.METADATA_KEY_TITLE);
        String artist = str(m, MediaMetadata.METADATA_KEY_ARTIST);
        Bitmap art = m == null ? null : m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (art == null && m != null) art = m.getBitmap(MediaMetadata.METADATA_KEY_ART);

        float a = mix(pillH - 6 * d, 56 * d, pos);
        float ax = box.left + mix(3 * d, 16 * d, pos), ay = box.top + mix(3 * d, 16 * d, pos);
        RectF cover = new RectF(ax, ay, ax + a, ay + a);
        if (art != null) {
            canvas.save();
            Path clip = new Path();
            float cr = mix(a / 2, 14 * d, pos);
            clip.addRoundRect(cover, cr, cr, Path.Direction.CW);
            canvas.clipPath(clip);
            canvas.drawBitmap(art, null, cover, paint);
            canvas.restore();
        } else {
            paint.setColor(0xFFB9A6FF);
            canvas.drawOval(cover, paint);
        }

        float tx = cover.right + mix(6 * d, 14 * d, pos);
        line(canvas, title, tx, mix(box.centerY() + 4 * d, box.top + 40 * d, pos),
                box.right - tx - 10 * d, mix(11, 16, pos) * d, 0xFFFFFFFF);

        if (pos > 0.6f) {
            int alpha = (int) (255 * Math.min(1, (pos - 0.6f) / 0.4f));
            line(canvas, artist, tx, box.top + 60 * d, box.right - tx - 10 * d, 13 * d,
                    (alpha << 24) | 0xC9C2E6);
            long dur = m == null ? 0 : m.getLong(MediaMetadata.METADATA_KEY_DURATION);
            float done = dur > 0 ? Math.max(0, Math.min(1, position() / (float) dur)) : 0;
            float l = box.left + 18 * d, rr = box.right - 18 * d, y = box.top + 84 * d;
            paint.setColor((alpha / 4 << 24) | 0xFFFFFF);
            canvas.drawRoundRect(l, y, rr, y + 4 * d, 2 * d, 2 * d, paint);
            paint.setColor((alpha << 24) | 0xFFFFFF);
            canvas.drawRoundRect(l, y, l + (rr - l) * done, y + 4 * d, 2 * d, 2 * d, paint);
            float cx = box.centerX(), cy = box.top + 111 * d;
            paint.setColor((alpha << 24) | 0xFFFFFF);
            skip(canvas, cx - 76 * d, cy, -1);
            skip(canvas, cx + 76 * d, cy, 1);
            if (playing(player)) {
                canvas.drawRoundRect(cx - 8 * d, cy - 10 * d, cx - 2 * d, cy + 10 * d, 2 * d, 2 * d, paint);
                canvas.drawRoundRect(cx + 2 * d, cy - 10 * d, cx + 8 * d, cy + 10 * d, 2 * d, 2 * d, paint);
            } else {
                triangle(canvas, cx - 7 * d, cy, 16 * d, 11 * d);
            }
            if (cardLyrics()) {
                float bx = box.right - 34 * d;
                paint.setColor((alpha << 24) | 0xFFFFFF);
                for (int i = 0; i < 3; i++) {
                    canvas.drawRoundRect(bx - 10 * d, cy + (i * 7 - 8) * d,
                            bx + (i == 2 ? 3 : 10) * d, cy + (i * 7 - 5) * d, 2 * d, 2 * d, paint);
                }
                text.setTextSize(14 * d);
                lyrics.draw(canvas, text, position(), l, box.top + 134 * d, (int) (rr - l), alpha);
                if (!moving && playing(player)) postInvalidateDelayed(50);
            }
        }
        if (moving) postInvalidateOnAnimation();
        else post(this::size);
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
        PlaybackState s = player.getPlaybackState();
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
        if (!expanded && e.getY() - downY > 24 * d) {
            openShade(); // свайп вниз по нашему окну всё равно открывает шторку
        } else if (!expanded && immersive) {
            immersive = false;
            updateStrip();
            size();
            invalidate();
        } else if (!expanded) {
            toggle(true);
        } else if (!box.contains(e.getX(), e.getY())) {
            toggle(false);
        } else if (e.getY() > box.top + 92 * d && e.getY() < box.top + 132 * d) {
            MediaController.TransportControls c = player.getTransportControls();
            float dx = e.getX() - box.centerX();
            if (cardLyrics() && e.getX() > box.right - 58 * d) {
                immersive = true;
                toggle(false);
            } else if (dx < -38 * d) c.skipToPrevious();
            else if (dx > 38 * d) c.skipToNext();
            else if (playing(player)) c.pause();
            else c.play();
            postDelayed(this::invalidate, 150);
        } else {
            toggle(false);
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
        updateStrip();
        size();
        invalidate();
    }
}
