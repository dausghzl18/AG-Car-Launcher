package com.gathin.glasscar;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/**
 * The speedometer: a 270° dial from 0 to 200 km/h, lit in teal to violet up to the speed, with the speed in
 * the middle. It only draws when the speed changes, eased over half a second (at once when the person has
 * switched animations off).
 */
@SuppressLint("ViewConstructor") // made in code only, never from a layout file
final class SpeedGauge extends View {

    static final float MAX = 200f;
    private static final float START = 135f, SWEEP = 270f;

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lit = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint number = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint unit = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arc = new RectF();
    private final String unitText;
    private float shown;
    private boolean known;
    private ValueAnimator easing;

    SpeedGauge(Context context, Typeface light, Typeface regular, String unitText, Look look) {
        super(context);
        this.unitText = unitText;
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeCap(Paint.Cap.ROUND);
        track.setColor(look.ink(0x1F));
        lit.setStyle(Paint.Style.STROKE);
        lit.setStrokeCap(Paint.Cap.ROUND);
        tick.setColor(look.ink(0x59));
        tick.setStrokeCap(Paint.Cap.ROUND);
        number.setTypeface(light);
        number.setColor(look.ink(0xFF));
        number.setTextAlign(Paint.Align.CENTER);
        unit.setTypeface(regular);
        unit.setColor(look.ink(0x99));
        unit.setTextAlign(Paint.Align.CENTER);
    }

    /** km/h from the GPS, or a negative number while there is no fix. */
    void setSpeed(float kmh) {
        boolean nowKnown = kmh >= 0f;
        float to = nowKnown ? Math.min(kmh, MAX) : 0f;
        if (easing != null) easing.cancel();
        if (nowKnown != known) {
            known = nowKnown;
            invalidate();
        }
        if (Math.abs(to - shown) < 0.5f || !ValueAnimator.areAnimatorsEnabled()) {
            shown = to;
            invalidate();
            return;
        }
        easing = ValueAnimator.ofFloat(shown, to);
        easing.setDuration(500);
        easing.setInterpolator(new DecelerateInterpolator());
        easing.addUpdateListener(a -> {
            shown = (float) a.getAnimatedValue();
            invalidate();
        });
        easing.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (easing != null) easing.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        float size = Math.min(w, h);
        float stroke = size * 0.06f;
        float r = size / 2f - stroke;
        float cx = w / 2f, cy = h / 2f + size * 0.04f;
        arc.set(cx - r, cy - r, cx + r, cy + r);
        track.setStrokeWidth(stroke);
        lit.setStrokeWidth(stroke);
        tick.setStrokeWidth(Math.max(1f, size * 0.008f));
        SweepGradient sweep = new SweepGradient(cx, cy,
                new int[] {0xFF7FD6E8, 0xFF4F8DF5, 0xFF9B6BF2, 0xFF7FD6E8}, new float[] {0f, 0.4f, 0.75f, 1f});
        Matrix m = new Matrix();
        m.setRotate(START - 10f, cx, cy);
        sweep.setLocalMatrix(m);
        lit.setShader(sweep);
        number.setTextSize(size * 0.27f);
        unit.setTextSize(size * 0.075f);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.drawArc(arc, START, SWEEP, false, track);
        if (known && shown > 0.5f) canvas.drawArc(arc, START, SWEEP * shown / MAX, false, lit);
        float cx = arc.centerX(), cy = arc.centerY(), r = arc.width() / 2f;
        float in = r - track.getStrokeWidth() * 1.3f, out = in - track.getStrokeWidth() * 0.6f;
        for (int k = 0; k <= 10; k++) {
            double a = Math.toRadians(START + SWEEP * k / 10f);
            float c = (float) Math.cos(a), s = (float) Math.sin(a);
            canvas.drawLine(cx + in * c, cy + in * s, cx + out * c, cy + out * s, tick);
        }
        String text = known ? String.valueOf(Math.round(shown)) : "–";
        canvas.drawText(text, cx, cy + number.getTextSize() * 0.32f, number);
        canvas.drawText(unitText, cx, cy + number.getTextSize() * 0.32f + unit.getTextSize() * 1.6f, unit);
    }
}
