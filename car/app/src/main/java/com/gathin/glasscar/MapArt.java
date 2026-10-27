package com.gathin.glasscar;

import android.graphics.Canvas;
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
 * A drawing of a night map with a glowing route, for the navigation card. Not a real map: that needs a maps
 * service and the network, and the navigation app itself has the real one a tap away.
 */
final class MapArt extends Drawable {

    /** Streets as pairs of points, in fractions of the card. */
    private static final float[][] STREETS = {
            {0f, 0.22f, 1f, 0.30f}, {0f, 0.62f, 1f, 0.55f}, {0f, 0.86f, 1f, 0.92f},
            {0.18f, 0f, 0.12f, 1f}, {0.48f, 0f, 0.55f, 1f}, {0.82f, 0f, 0.78f, 1f},
            {0f, 0.05f, 0.62f, 1f}, {0.30f, 0f, 1f, 0.75f}};
    /** The route, ending at the arrow. */
    private static final float[] ROUTE = {0.30f, 0.98f, 0.33f, 0.70f, 0.54f, 0.58f, 0.58f, 0.40f, 0.80f, 0.28f};

    private final float radius;
    private final Paint ground = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint street = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint route = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final Path line = new Path();
    private final RectF rect = new RectF();

    MapArt(float radius, float u) {
        this.radius = radius;
        street.setStyle(Paint.Style.STROKE);
        street.setStrokeWidth(Math.max(1f, 5f * u));
        street.setColor(0x1AFFFFFF);
        for (Paint p : new Paint[] {glow, route}) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
        }
        glow.setStrokeWidth(18f * u);
        glow.setColor(0x334F8DF5);
        route.setStrokeWidth(6f * u);
        route.setColor(0xFF7FD6E8);
        dot.setColor(0xFFFFFFFF);
    }

    @Override
    protected void onBoundsChange(Rect b) {
        rect.set(b);
        clip.reset();
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW);
        ground.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom, 0xFF13203A, 0xFF0B1222,
                Shader.TileMode.CLAMP));
        line.reset();
        for (int i = 0; i < ROUTE.length; i += 2) {
            float x = b.left + ROUTE[i] * b.width(), y = b.top + ROUTE[i + 1] * b.height();
            if (i == 0) line.moveTo(x, y);
            else line.lineTo(x, y);
        }
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        canvas.save();
        canvas.clipPath(clip);
        canvas.drawRect(b, ground);
        for (float[] s : STREETS) {
            canvas.drawLine(b.left + s[0] * b.width(), b.top + s[1] * b.height(),
                    b.left + s[2] * b.width(), b.top + s[3] * b.height(), street);
        }
        canvas.drawPath(line, glow);
        canvas.drawPath(line, route);
        float ex = b.left + ROUTE[ROUTE.length - 2] * b.width(), ey = b.top + ROUTE[ROUTE.length - 1] * b.height();
        float r = route.getStrokeWidth() * 1.8f;
        canvas.drawCircle(ex, ey, r * 1.8f, glow);
        canvas.drawCircle(ex, ey, r, dot);
        canvas.restore();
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
