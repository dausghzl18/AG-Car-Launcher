package com.gathin.glasscar;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * A button lit in neon blue: a deep blue gradient, a bright rim, and a glow that spreads outside it and fades,
 * strongest just below, as light from the button falls on the glass under it. Like GlassDrawable's shadow, the
 * glow is a few faint round-rects stacked outside the bounds, with no blur pass, so a 2 GB head unit draws it for
 * free; the parent must not clip its children. Brighter while a finger is on it.
 */
final class NeonDrawable extends Drawable {

    private static final int GLOW_LAYERS = 8;
    private static final int NEON = 0x3D8BFF;

    private final float radius, glow, stroke;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint press = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** A wide, faint copy of the rim under the bright one: the tube's own glow along the edge. */
    private final Paint tube = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private boolean pressed;

    NeonDrawable(float radius, float glow, float stroke) {
        this.radius = radius;
        this.glow = glow;
        this.stroke = stroke;
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(stroke);
        tube.setStyle(Paint.Style.STROKE);
        tube.setStrokeWidth(stroke * 3f);
        tube.setColor(0x52000000 | NEON);
        press.setColor(0x26FFFFFF);
    }

    @Override
    protected void onBoundsChange(Rect b) {
        fill.setShader(new LinearGradient(0, b.top, 0, b.bottom, 0xFF2F74F0, 0xFF16388F, Shader.TileMode.CLAMP));
        rim.setShader(new LinearGradient(0, b.top, 0, b.bottom, 0xFFD6E6FF, 0xFF7FB4FF, Shader.TileMode.CLAMP));
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        // The glow: each layer a little further out and fainter, nudged down so the light pools under the button.
        int strength = pressed ? 0x48 : 0x2E;
        for (int i = GLOW_LAYERS; i >= 1; i--) {
            float out = glow * i / GLOW_LAYERS;
            halo.setColor((strength * (GLOW_LAYERS + 1 - i) / GLOW_LAYERS) << 24 | NEON);
            rect.set(b);
            rect.inset(-out, -out);
            rect.offset(0, out * 0.35f);
            canvas.drawRoundRect(rect, radius + out, radius + out, halo);
        }
        rect.set(b);
        canvas.drawRoundRect(rect, radius, radius, fill);
        if (pressed) canvas.drawRoundRect(rect, radius, radius, press);
        float half = stroke / 2f;
        rect.inset(half, half);
        canvas.drawRoundRect(rect, radius - half, radius - half, tube);
        canvas.drawRoundRect(rect, radius - half, radius - half, rim);
    }

    @Override
    public boolean isStateful() {
        return true;
    }

    @Override
    protected boolean onStateChange(int[] state) {
        boolean now = false;
        for (int s : state) if (s == android.R.attr.state_pressed) now = true;
        if (now == pressed) return false;
        pressed = now;
        invalidateSelf();
        return true;
    }

    @Override
    public void setAlpha(int alpha) {
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
