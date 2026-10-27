package com.gathin.glasscar;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;

/** A thin line under the song: how far into the track it is. */
@SuppressLint("ViewConstructor") // made in code only, never from a layout file
final class SongProgress extends View {

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint done = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float fraction = -1f;

    SongProgress(Context context, Look look) {
        super(context);
        track.setColor(look.ink(0x26));
        track.setStrokeCap(Paint.Cap.ROUND);
        done.setStrokeCap(Paint.Cap.ROUND);
    }

    /** 0 to 1, or negative to hide the line (no song, or a live stream with no length). */
    void setFraction(float f) {
        if (Math.abs(f - fraction) < 0.001f) return;
        fraction = f;
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        track.setStrokeWidth(h);
        done.setStrokeWidth(h);
        done.setShader(new LinearGradient(0, 0, w, 0, 0xFF7FD6E8, 0xFF9B6BF2, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (fraction < 0f) return;
        float y = getHeight() / 2f, cap = getHeight() / 2f, end = getWidth() - cap;
        canvas.drawLine(cap, y, end, y, track);
        float f = Math.min(1f, fraction);
        if (f > 0f) canvas.drawLine(cap, y, cap + (end - cap) * f, y, done);
    }
}
