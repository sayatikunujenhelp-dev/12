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
    private float pos, vel;   // пружина: 0 = пилюля, 1 = карточка
    private long last, pausedAt;
    private float downY, posY, velY;
    private int pressed, color = 0xFFB9A6FF;
    private final RenderNode content = new RenderNode("card");
    private Drawable blurBack, icon;
    private boolean noBlur;
    private Bitmap tinted;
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
        boolean big = expanded || pos > 0.01f || posY > 0.01f;
        int screen = ctx.getResources().getDisplayMetrics().widthPixels;
        int w = big ? screen : (int) (cfg("w") * d);
        int h = big ? barHeight() + (int) (cardHeight() + 40 * d) : barHeight();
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
        return (cardLyrics() ? 236 : 170) * d;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (player == null) return;
        long now = SystemClock.uptimeMillis();
        float dt = Math.min(0.032f, last == 0 ? 0.016f : (now - last) / 1000f);
        last = now;
        float target = expanded ? 1 : 0, k = cfg("stiff"), c = cfg("damp");
        vel += ((target - pos) * k - vel * c) * dt;
        pos += vel * dt;
        // высота догоняет ширину с задержкой: форма тянется, как жидкость
        velY += ((target - posY) * k * 0.6f - velY * c * 0.8f) * dt;
        posY += velY * dt;
        boolean moving = Math.abs(target - pos) > 0.002f || Math.abs(vel) > 0.02f
                || Math.abs(target - posY) > 0.002f || Math.abs(velY) > 0.02f;
        if (!moving) {
            pos = posY = target;
            vel = velY = 0;
            last = 0;
        }

        float bar = barHeight(), screen = screen();
        float pillH = Math.min(cfg("h") * d, bar - 2 * d), top = (bar - pillH) / 2;
        float pw = immersive ? pillH : cfg("w") * d;
        float px = immersive ? (screen - pillH) / 2 : pillX();
        float offset = getWidth() >= screen ? 0 : pillX(); // позиция окна на экране
        box.set(mix(px, 10 * d, pos) - offset, mix(top, bar + 2 * d, posY),
                mix(px + pw, screen - 10 * d, pos) - offset,
                mix(top + pillH, bar + 2 * d + cardHeight(), posY));
        float t = clamp(posY), r = mix(pillH / 2, 32 * d, t);
        MediaMetadata m = player.getMetadata();
        Bitmap art = m == null ? null : m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (art == null && m != null) art = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
        int tint = tint(art);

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

        if (t > 0.03f && t < 0.9f && cfg("center") == 1) drip(canvas, screen / 2 - offset, bar / 2, t);
        glass(canvas, r, t);
        if (t > 0.01f) {
            paint.setShader(new RadialGradient(box.left + 60 * d, box.bottom, box.width() * 0.8f,
                    (tint & 0xFFFFFF) | ((int) (90 * t) << 24), tint & 0xFFFFFF, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(box, r, r, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(d);
            paint.setColor((int) (40 * t) << 24 | 0xFFFFFF);
            canvas.drawRoundRect(box, r, r, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        canvas.save();
        Path clip = new Path();
        clip.addRoundRect(box, r, r, Path.Direction.CW);
        canvas.clipPath(clip);

        float a = mix(pillH - 6 * d, 56 * d, t);
        float ax = box.left + mix(3 * d, 16 * d, t), ay = box.top + mix(3 * d, 16 * d, t);
        cover(canvas, art, new RectF(ax, ay, ax + a, ay + a), mix(a / 2, 14 * d, t), tint);
        if (t < 0.4f) bars(canvas, box.right - 26 * d, box.centerY(), pillH, tint, 1 - t / 0.4f);

        if (t > 0.3f) {
            float shown = clamp((t - 0.3f) / 0.7f);
            content.setPosition(0, 0, getWidth(), getHeight());
            RecordingCanvas rc = content.beginRecording();
            card(rc, m, (int) (255 * shown));
            content.endRecording();
            float blur = (1 - shown) * 18 * d;
            content.setRenderEffect(blur > 1 ? RenderEffect.createBlurEffect(blur, blur,
                    Shader.TileMode.DECAL) : null);
            canvas.drawRenderNode(content);
        }
        canvas.restore();

        if (moving) postInvalidateOnAnimation();
        else {
            post(this::size);
            if (playing(player)) postInvalidateDelayed(expanded ? 50 : 40);
        }
    }

    /** Капля, которой карточка тянется из выреза камеры. */
    private void drip(Canvas canvas, float cx, float cy, float t) {
        float rad = 8 * d * (1 - t * 0.5f), neck = rad * (1 - t), end = box.top + 4 * d;
        paint.setColor((int) (255 * clamp((0.9f - t) / 0.4f)) << 24);
        canvas.drawCircle(cx, cy, rad, paint);
        Path p = new Path();
        p.moveTo(cx - rad, cy);
        p.quadTo(cx - neck * 0.3f, (cy + end) / 2, cx - rad * 2.5f * (1 - t), end);
        p.lineTo(cx + rad * 2.5f * (1 - t), end);
        p.quadTo(cx + neck * 0.3f, (cy + end) / 2, cx + rad, cy);
        p.close();
        canvas.drawPath(p, paint);
    }

    /** Чёрная капсула, которая по мере раскрытия становится матовым стеклом. */
    private void glass(Canvas canvas, float r, float t) {
        if (blurBack == null && !noBlur) {
            try {
                Object root = View.class.getMethod("getViewRootImpl").invoke(this);
                blurBack = (Drawable) root.getClass().getMethod("createBackgroundBlurDrawable").invoke(root);
                blurBack.getClass().getMethod("setBlurRadius", int.class).invoke(blurBack, (int) (32 * d));
            } catch (Throwable e) {
                noBlur = true;
                Hook.log("размытие: " + e);
            }
        }
        if (blurBack != null && t > 0.02f) {
            try {
                blurBack.getClass().getMethod("setCornerRadius", float.class).invoke(blurBack, r);
                blurBack.setBounds((int) box.left, (int) box.top, (int) box.right, (int) box.bottom);
                blurBack.draw(canvas);
            } catch (Throwable e) {
                noBlur = true;
                blurBack = null;
            }
        }
        boolean glassy = blurBack != null && ctx.getSystemService(WindowManager.class).isCrossWindowBlurEnabled();
        int alpha = (int) mix(cfg("alpha") * 2.55f, glassy ? 165 : 242, t);
        paint.setColor(alpha << 24 | (t > 0.5f ? 0x17151C : 0x000000));
        canvas.drawRoundRect(box, r, r, paint);
    }

    private int tint(Bitmap art) {
        if (art != tinted) {
            tinted = art;
            color = 0xFFB9A6FF;
            if (art != null) {
                try {
                    Bitmap soft = art.copy(Bitmap.Config.ARGB_8888, false);
                    float[] hsv = new float[3];
                    Color.colorToHSV(Bitmap.createScaledBitmap(soft, 1, 1, true).getPixel(0, 0), hsv);
                    hsv[2] = Math.max(hsv[2], 0.85f);
                    color = Color.HSVToColor(hsv);
                } catch (Throwable e) {
                    Hook.log("цвет: " + e);
                }
            }
        }
        return color;
    }

    private void cover(Canvas canvas, Bitmap art, RectF at, float radius, int tint) {
        paint.setColor(0xFF000000 | tint);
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

    private void bars(Canvas canvas, float x, float cy, float height, int tint, float alpha) {
        paint.setColor((int) (255 * alpha) << 24 | (tint & 0xFFFFFF));
        double time = SystemClock.uptimeMillis() / 1000.0;
        for (int i = 0; i < 4; i++) {
            float level = playing(player)
                    ? 0.3f + 0.7f * (float) Math.abs(Math.sin(time * (4.1 + i * 1.3) + i * 2)) : 0.25f;
            float h = height * 0.5f * level, l = x + i * 4.5f * d;
            canvas.drawRoundRect(l, cy - h / 2, l + 2.6f * d, cy + h / 2, 2 * d, 2 * d, paint);
        }
    }

    private static String time(long ms) {
        long s = Math.max(0, ms / 1000);
        return String.format(java.util.Locale.US, "%02d:%02d", s / 60, s % 60);
    }

    /** Содержимое открытой карточки. */
    private void card(Canvas canvas, MediaMetadata m, int alpha) {
        float tx = box.left + 86 * d, width = box.right - tx - 56 * d;
        text.setTextAlign(Paint.Align.LEFT);
        text.setFakeBoldText(true);
        line(canvas, str(m, MediaMetadata.METADATA_KEY_TITLE), tx, box.top + 40 * d, width, 16 * d,
                alpha << 24 | 0xFFFFFF);
        text.setFakeBoldText(false);
        line(canvas, str(m, MediaMetadata.METADATA_KEY_ARTIST), tx, box.top + 60 * d, width, 13 * d,
                (alpha * 6 / 10) << 24 | 0xFFFFFF);
        try {
            if (!player.getPackageName().equals(iconOf)) {
                iconOf = player.getPackageName();
                icon = ctx.getPackageManager().getApplicationIcon(iconOf);
            }
            icon.setBounds((int) (box.right - 46 * d), (int) (box.top + 16 * d),
                    (int) (box.right - 16 * d), (int) (box.top + 46 * d));
            icon.setAlpha(alpha);
            icon.draw(canvas);
        } catch (Throwable e) {
            icon = new android.graphics.drawable.ColorDrawable(0);
        }

        long dur = m == null ? 0 : m.getLong(MediaMetadata.METADATA_KEY_DURATION);
        float done = dur > 0 ? clamp(position() / (float) dur) : 0;
        float l = box.left + 58 * d, rr = box.right - 58 * d, y = box.top + 94 * d;
        text.setTextSize(11 * d);
        text.setColor((alpha / 2) << 24 | 0xFFFFFF);
        canvas.drawText(time(position()), box.left + 16 * d, y + 4 * d, text);
        canvas.drawText(time(dur), box.right - 48 * d, y + 4 * d, text);
        paint.setColor((alpha / 5) << 24 | 0xFFFFFF);
        canvas.drawRoundRect(l, y - 1.5f * d, rr, y + 1.5f * d, 2 * d, 2 * d, paint);
        paint.setColor(alpha << 24 | 0xFFFFFF);
        float head = l + (rr - l) * done;
        canvas.drawRoundRect(l, y - 1.5f * d, head, y + 1.5f * d, 2 * d, 2 * d, paint);
        canvas.drawCircle(head, y, 3.5f * d, paint);

        float cx = box.centerX(), cy = box.top + 134 * d;
        paint.setColor((alpha / 7) << 24 | 0xFFFFFF);
        canvas.drawCircle(cx, cy, 24 * d, paint);
        if (pressed != 0) canvas.drawCircle(cx + (pressed == 2 ? 112 : pressed * 70) * d, cy, 24 * d, paint);
        paint.setColor(alpha << 24 | 0xFFFFFF);
        skip(canvas, cx - 70 * d, cy, -1);
        skip(canvas, cx + 70 * d, cy, 1);
        if (playing(player)) {
            canvas.drawRoundRect(cx - 7 * d, cy - 9 * d, cx - 2 * d, cy + 9 * d, 2 * d, 2 * d, paint);
            canvas.drawRoundRect(cx + 2 * d, cy - 9 * d, cx + 7 * d, cy + 9 * d, 2 * d, 2 * d, paint);
        } else {
            triangle(canvas, cx - 6 * d, cy, 15 * d, 10 * d);
        }
        if (cardLyrics()) {
            float bx = cx + 112 * d;
            for (int i = 0; i < 3; i++) {
                canvas.drawRoundRect(bx - 9 * d, cy + (i * 6 - 7) * d, bx + (i == 2 ? 2 : 9) * d,
                        cy + (i * 6 - 5) * d, d, d, paint);
            }
            text.setTextSize(15 * d);
            text.setFakeBoldText(true);
            lyrics.draw(canvas, text, position(), box.left + 18 * d, box.top + 176 * d,
                    (int) (box.width() - 36 * d), alpha);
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
        if (player == null) return true;
        float dx = e.getX() - box.centerX(), cy = box.top + 134 * d;
        boolean row = expanded && Math.abs(e.getY() - cy) < 28 * d && box.contains(e.getX(), e.getY());
        int button = !row ? 9 : dx > 90 * d ? 2 : dx > 36 * d ? 1 : dx < -36 * d ? -1 : 0;
        if (e.getAction() == MotionEvent.ACTION_DOWN) {
            downY = e.getY();
            pressed = button == 9 ? 0 : button;
            invalidate();
            return true;
        }
        if (e.getAction() == MotionEvent.ACTION_CANCEL) pressed = 0;
        if (e.getAction() != MotionEvent.ACTION_UP) return true;
        pressed = 0;
        float swipe = e.getY() - downY;
        if (!expanded && swipe > 24 * d) {
            openShade();
        } else if (!expanded && immersive) {
            immersive = false;
            updateStrip();
            size();
        } else if (!expanded) {
            toggle(true);
        } else if (swipe < -30 * d || !box.contains(e.getX(), e.getY())) {
            toggle(false);
        } else if (button != 9) {
            MediaController.TransportControls c = player.getTransportControls();
            if (button == 2 && cardLyrics()) {
                immersive = true;
                toggle(false);
            } else if (button == 1) c.skipToNext();
            else if (button == -1) c.skipToPrevious();
            else if (button == 0 && playing(player)) c.pause();
            else if (button == 0) c.play();
            postDelayed(this::invalidate, 150);
        }
        invalidate();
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
