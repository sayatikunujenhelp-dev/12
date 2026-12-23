package dev.fluidbar.mod;

import android.content.Context;
import android.graphics.*;
import android.text.TextPaint;
import android.view.View;

/** Полное погружение: затемнённый верх и крупный текст. Касания проходят насквозь. */
final class Strip extends View {
    private final Pill pill;
    private final Paint shade = new Paint();
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    Strip(Context c, Pill pill) {
        super(c);
        this.pill = pill;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float d = getResources().getDisplayMetrics().density;
        shade.setShader(new LinearGradient(0, 0, 0, getHeight(),
                new int[]{0xD9100C16, 0x80100C16, 0x00100C16}, new float[]{0, 0.6f, 1},
                Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, getWidth(), getHeight(), shade);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        pill.drawImmersive(canvas, text, getWidth(), pill.barHeight(), d);
        postInvalidateOnAnimation();
    }
}
