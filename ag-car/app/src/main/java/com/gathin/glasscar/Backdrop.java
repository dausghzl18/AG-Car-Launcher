package com.gathin.glasscar;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * The sky behind the glass: a deep blue-black at night, a pale blue-grey by day, with three soft glows, teal,
 * blue and violet, for the panes to frost over. Drawn from gradients at the screen's own size, so there is no
 * wallpaper in memory and nothing to blur.
 */
final class Backdrop extends Drawable {

    private final Paint sky = new Paint();
    private final Paint[] glows = {new Paint(Paint.ANTI_ALIAS_FLAG), new Paint(Paint.ANTI_ALIAS_FLAG),
            new Paint(Paint.ANTI_ALIAS_FLAG)};
    /** Each glow's centre (fractions of width and height) and radius (fraction of the width). */
    private static final float[][] AT = {{0.12f, 0.18f, 0.55f}, {0.72f, 0.05f, 0.42f}, {0.92f, 0.95f, 0.6f}};
    private final Look look;

    Backdrop(Look look) {
        this.look = look;
    }

    @Override
    protected void onBoundsChange(Rect b) {
        sky.setShader(new LinearGradient(0, b.top, 0, b.bottom, look.skyTop(), look.skyBottom(), Shader.TileMode.CLAMP));
        float w = b.width();
        int[] colours = look.glows();
        for (int i = 0; i < glows.length; i++) {
            float r = Math.max(1f, AT[i][2] * w);
            glows[i].setShader(new RadialGradient(b.left + AT[i][0] * w, b.top + AT[i][1] * b.height(), r,
                    colours[i], colours[i] & 0x00FFFFFF, Shader.TileMode.CLAMP));
        }
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        canvas.drawRect(b, sky);
        for (Paint glow : glows) canvas.drawRect(b, glow);
    }

    @Override
    public void setAlpha(int alpha) {
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.OPAQUE;
    }
}
