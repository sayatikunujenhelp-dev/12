package dev.fluidbar.mod;

import android.content.Context;
import android.graphics.*;
import android.text.TextPaint;
import android.view.View;

/** Две строки под статус-баром. Окно не перехватывает касания. */
final class Strip extends View {
    private final Pill pill;
    private final Paint back = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    Strip(Context c, Pill pill) {
        super(c);
        this.pill = pill;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float d = getResources().getDisplayMetrics().density;
        back.setColor(0xD9141020);
        canvas.drawRoundRect(12 * d, 2 * d, getWidth() - 12 * d, getHeight() - 2 * d, 16 * d, 16 * d, back);
        text.setTextSize(14 * d);
        pill.drawLyrics(canvas, text, 22 * d, 7 * d, getWidth() - (int) (44 * d), 255);
        postInvalidateDelayed(50);
    }
}
