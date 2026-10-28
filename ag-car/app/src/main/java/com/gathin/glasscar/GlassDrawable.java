package com.gathin.glasscar;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * A pane of frosted glass: a faint white sheen that fades from the top-left, a rim that catches the light
 * at the top-left and again at the bottom-right, and a brighter pane while a finger is on it. Gradients
 * only, no blur pass and no bitmap, so a 2 GB head unit draws it for free. Panes that float over the
 * backdrop can also cast a soft shadow a little below them: a few faint round-rects stacked outside the
 * pane, which add up to a smooth falloff without a blur. Its colours come from the day or night {@link Look}.
 */
final class GlassDrawable extends Drawable {

    private final float radius;
    private final Paint base = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint press = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Look look;
    private final RectF rect = new RectF();
    private final Path pane = new Path();
    private float shadowBlur, shadowDrop;
    private boolean pressed;
    /** Shows only while pressed: for buttons that sit on a pane of glass already. */
    private final boolean pressOnly;

    /**
     * {@code baseColor} 0 for glass over the backdrop, which takes the look's own tint; a dark tint for a
     * dialog over a dimmed screen, or a pane over the map, which stays dark by day too.
     */
    GlassDrawable(float radius, float stroke, int baseColor, Look look) {
        this(radius, stroke, baseColor, false, look);
    }

    static GlassDrawable pressOnly(float radius, Look look) {
        return new GlassDrawable(radius, 1f, 0, true, look);
    }

    private GlassDrawable(float radius, float stroke, int baseColor, boolean pressOnly, Look look) {
        this.pressOnly = pressOnly;
        this.radius = radius;
        this.look = baseColor != 0 ? new Look(false) : look;
        base.setColor(baseColor != 0 ? baseColor : look.paneBase());
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(stroke);
        press.setColor(this.look.pressed());
        // Darkness right under the pane's edge: enough to lift the pane, not to smudge the map.
        shade.setColor(Color.argb(this.look.shadowAlpha() / SHADOW_LAYERS, 0, 0, 0));
    }

    private static final int SHADOW_LAYERS = 6;

    /**
     * Casts a soft shadow {@code blur} wide, {@code drop} below the pane. It draws outside the bounds, so the
     * parent must not clip its children, and it is left out under the glass so the pane keeps its tint.
     */
    GlassDrawable shadow(float blur, float drop) {
        shadowBlur = blur;
        shadowDrop = drop;
        invalidateSelf();
        return this;
    }

    @Override
    protected void onBoundsChange(Rect b) {
        sheen.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom,
                look.sheenTop(), look.sheenBottom(), Shader.TileMode.CLAMP));
        rim.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom,
                look.rim(), new float[] {0f, 0.55f, 1f},
                Shader.TileMode.CLAMP));
        pane.reset();
        rect.set(b);
        pane.addRoundRect(rect, radius, radius, Path.Direction.CW);
    }

    @Override
    public void draw(Canvas canvas) {
        if (shadowBlur > 0f && !pressOnly) drawShadow(canvas);
        rect.set(getBounds());
        if (pressOnly) {
            if (pressed) canvas.drawRoundRect(rect, radius, radius, press);
            return;
        }
        if (base.getColor() != 0) canvas.drawRoundRect(rect, radius, radius, base);
        canvas.drawRoundRect(rect, radius, radius, sheen);
        if (pressed) canvas.drawRoundRect(rect, radius, radius, press);
        float half = rim.getStrokeWidth() / 2f;
        rect.inset(half, half);
        canvas.drawRoundRect(rect, radius - half, radius - half, rim);
    }

    private void drawShadow(Canvas canvas) {
        canvas.save();
        canvas.clipOutPath(pane);
        // Each layer reaches a little further out; where they overlap, near the pane, the shadow is darkest.
        for (int i = 1; i <= SHADOW_LAYERS; i++) {
            float out = shadowBlur * (i / (float) SHADOW_LAYERS) - shadowBlur * 0.25f;
            rect.set(getBounds());
            rect.offset(0f, shadowDrop);
            rect.inset(-out, -out);
            float r = Math.max(0f, radius + out);
            canvas.drawRoundRect(rect, r, r, shade);
        }
        canvas.restore();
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
