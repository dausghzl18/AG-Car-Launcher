package com.gathin.glasscar;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.location.Location;
import android.os.SystemClock;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;

/**
 * A live map that follows the car: OpenStreetMap tiles (see TileCache) drawn round the car's marker, which
 * stays at the anchor while the map glides under it between GPS fixes. Optionally the map turns with the car
 * (heading up, the road ahead pointing up the screen), and the zoom follows the speed. A drag stops following;
 * {@link #recenter()} starts it again.
 *
 * Light on a 2 GB head unit: no map library, 20 to 40 tiles drawn per frame from a cache, and frames only while
 * something moves (30 a second at most); a parked car draws nothing. A colour filter turns the map into a
 * night map (navy land, amber main roads, pale labels) on the GPU, with no second copy of any tile; by day the
 * same night map, a little brighter.
 */
@SuppressLint("ViewConstructor") // made in code only, with its tile cache
final class LiveMap extends View implements TileCache.Listener {

    interface Listener {
        void onFollowChanged(boolean following);
    }

    /** The car's speed below which the GPS direction is noise: the map keeps its last heading. */
    private static final float HEADING_MIN_KMH = 5;
    /** A jump further than this (a first fix, a tunnel) is not animated: the map is simply there. */
    private static final double JUMP_M = 2000;
    private static final long FRAME_MS = 33;

    private final TileCache cache;
    private final float u;
    private final boolean night;
    private final boolean reducedMotion;
    private final Paint tilePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint ground = new Paint();
    /** The outline of a tile not here yet: the map still visibly moves under the car while roads load. */
    private final Paint gap = new Paint();
    private final Paint marker = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint markerEdge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrow = new Path();
    private final RectF dst = new RectF();
    private final Rect src = new Rect();
    private final GestureDetector gestures;
    private Listener listener;

    /** Where the car is drawn, in world units (0 to 1), as it glides from one fix to the next. */
    private double fromX, fromY, toX, toY;
    private long moveStart, moveTime;
    private float fromBearing, toBearing;
    /** The map's zoom, gliding from one level to the next. */
    private float fromZoom = 16, toZoom = 16;
    private long zoomStart;
    private static final long ZOOM_MS = 700;
    /** Where the person dragged the map to, while not following. */
    private double camX, camY;
    /** 0 to 1 back from the dragged view to the car, after recenter. */
    private long recenterStart;
    private double recenterFromX, recenterFromY;
    private static final long RECENTER_MS = 450;
    private boolean hasFix, stale = true, following = true, headingUp;
    private long lastFixAt;
    private float anchorFx = 0.5f, anchorFy = 0.5f;
    /** Tiles on screen in the last frame, and how many of them were drawn: the status says loading, or why not. */
    private int tilesWanted, tilesDrawn;

    LiveMap(Context context, TileCache cache, float u, boolean night, boolean reducedMotion) {
        super(context);
        this.cache = cache;
        this.u = u;
        this.night = night; // only how bright the night map is: the map itself is always dark
        this.reducedMotion = reducedMotion;
        cache.setListener(this);
        ground.setColor(night ? 0xFF10141E : 0xFF161C28);
        gap.setColor(0x24FFFFFF);
        gap.setStyle(Paint.Style.STROKE);
        tilePaint.setColorFilter(nightFilter(night ? 1f : 1.3f));
        marker.setColor(0xFF2BB5C8);
        markerEdge.setColor(0xFFFFFFFF);
        markerEdge.setStyle(Paint.Style.STROKE);
        markerEdge.setStrokeWidth(Math.max(2f, 3f * u));
        markerEdge.setStrokeJoin(Paint.Join.ROUND);
        halo.setColor(0x402BB5C8);
        disc.setColor(0xFFFFFFFF);
        // An arrow pointing up, 1 unit tall, drawn round its centre.
        arrow.moveTo(0f, -0.5f);
        arrow.lineTo(0.38f, 0.42f);
        arrow.lineTo(0f, 0.22f);
        arrow.lineTo(-0.38f, 0.42f);
        arrow.close();
        gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                pan(dx, dy);
                return true;
            }

            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                performClick();
                return true;
            }

            @Override
            public void onLongPress(MotionEvent e) {
                performLongClick();
            }
        });
    }

    /**
     * OpenStreetMap's colours to the dashboard's night map: pale land to dark navy, white streets to darker
     * lines, orange and yellow main roads to amber, dark labels to pale. Fitted by least squares to those
     * pairs of colours, then shifted a little towards navy; {@code brightness} above 1 lifts the whole map, for daylight.
     */
    static ColorMatrixColorFilter nightFilter(float brightness) {
        ColorMatrix m = new ColorMatrix(new float[] {
                1.423f, -1.476f, -0.754f, 0, 204.375f,
                0.486f, -0.731f, -0.580f, 0, 216.376f,
                -0.337f, -0.490f, -0.008f, 0, 242.806f,
                0, 0, 0, 1, 0});
        ColorMatrix lift = new ColorMatrix();
        lift.setScale(brightness, brightness, brightness, 1f);
        m.postConcat(lift);
        return new ColorMatrixColorFilter(m);
    }

    void setListener(Listener l) {
        listener = l;
    }

    /** Where the car sits on the view, as fractions: the middle of what the glass leaves uncovered. */
    void setAnchor(float fx, float fy) {
        anchorFx = fx;
        anchorFy = fy;
        invalidate();
    }

    void setHeadingUp(boolean on) {
        headingUp = on;
        invalidate();
    }

    boolean following() {
        return following;
    }

    /** Whether the map is on screen at all (a place is known) and how much of it has come: 0 to 1. */
    boolean showing() {
        return hasFix;
    }

    float tilesShown() {
        return tilesWanted == 0 ? 0f : tilesDrawn / (float) tilesWanted;
    }

    /** Carries the car, view and zoom over from the map this one replaces (a new look, or full screen). */
    void takeOver(LiveMap old) {
        if (old == null) return;
        fromX = toX = old.carX(now());
        fromY = toY = old.carY(now());
        fromBearing = toBearing = old.bearing(now());
        fromZoom = toZoom = old.toZoom;
        camX = old.camX;
        camY = old.camY;
        hasFix = old.hasFix;
        stale = old.stale;
        following = old.following;
        lastFixAt = old.lastFixAt;
    }

    /** A place known from before (the last one saved), shown as stale until a fix comes. */
    void showPlace(double lat, double lon) {
        if (hasFix) return;
        fromX = toX = TileMath.x(lon);
        fromY = toY = TileMath.y(lat);
        hasFix = true;
        stale = true;
        invalidate();
    }

    void onFix(Location l) {
        long now = now();
        double x = TileMath.x(l.getLongitude()), y = TileMath.y(l.getLatitude());
        float kmh = l.hasSpeed() ? l.getSpeed() * 3.6f : 0f;
        float bearing = l.hasBearing() && kmh >= HEADING_MIN_KMH ? l.getBearing() : toBearing;
        double jumpM = Math.hypot(x - carX(now), y - carY(now)) * 40_075_016.0 * Math.cos(Math.toRadians(l.getLatitude()));
        boolean jump = !hasFix || jumpM > JUMP_M;
        if (jump || reducedMotion) {
            fromX = toX = x;
            fromY = toY = y;
            fromBearing = toBearing = bearing;
            moveTime = 0;
        } else {
            fromX = carX(now);
            fromY = carY(now);
            fromBearing = bearing(now);
            toX = x;
            toY = y;
            toBearing = bearing;
            moveStart = now;
            // Glide for as long as fixes come apart: the car arrives as the next fix does.
            moveTime = Math.max(300, Math.min(1500, now - lastFixAt));
        }
        lastFixAt = now;
        hasFix = true;
        stale = false;
        if (following) {
            int z = TileMath.zoomForSpeed(kmh, Math.round(toZoom));
            if (z != Math.round(toZoom)) zoomTo(z, now);
        }
        invalidate();
    }

    void setStale(boolean s) {
        if (stale == s) return;
        stale = s;
        invalidate();
    }

    void recenter() {
        if (following) return;
        long now = now();
        recenterFromX = camX;
        recenterFromY = camY;
        recenterStart = reducedMotion ? 0 : now;
        following = true;
        if (listener != null) listener.onFollowChanged(true);
        invalidate();
    }

    private void zoomTo(float z, long now) {
        fromZoom = reducedMotion ? z : zoom(now);
        toZoom = z;
        zoomStart = now;
    }

    // ---- Where things are at a moment ----

    private static long now() {
        return SystemClock.uptimeMillis();
    }

    private float moveT(long now) {
        if (moveTime <= 0) return 1f;
        return Math.min(1f, (now - moveStart) / (float) moveTime);
    }

    private double carX(long now) {
        return fromX + (toX - fromX) * moveT(now);
    }

    private double carY(long now) {
        return fromY + (toY - fromY) * moveT(now);
    }

    private float bearing(long now) {
        return TileMath.lerpAngle(fromBearing, toBearing, moveT(now));
    }

    private float zoom(long now) {
        float t = Math.min(1f, (now - zoomStart) / (float) ZOOM_MS);
        t = t * t * (3 - 2 * t); // eased
        return fromZoom + (toZoom - fromZoom) * t;
    }

    private float recenterT(long now) {
        if (recenterStart == 0) return 1f;
        return Math.min(1f, (now - recenterStart) / (float) RECENTER_MS);
    }

    private boolean animating(long now) {
        return moveT(now) < 1f || zoom(now) != toZoom || recenterT(now) < 1f;
    }

    // ---- Drawing ----

    @Override
    protected void onDraw(Canvas canvas) {
        // With no place yet, nothing: whatever is behind (the card's drawing of a map, or the backdrop) shows.
        if (!hasFix) return;
        int w = getWidth(), h = getHeight();
        canvas.drawRect(0, 0, w, h, ground);
        long now = now();
        double carX = carX(now), carY = carY(now);
        double cx, cy;
        if (following) {
            float t = recenterT(now);
            cx = recenterFromX + (carX - recenterFromX) * t;
            cy = recenterFromY + (carY - recenterFromY) * t;
            if (t >= 1f) recenterStart = 0;
        } else {
            cx = camX;
            cy = camY;
        }
        float carBearing = bearing(now);
        float rotation = headingUp ? carBearing : 0f;
        float zoom = zoom(now);
        int z = Math.max(TileMath.MIN_ZOOM, Math.min(TileMath.MAX_ZOOM, Math.round(zoom)));
        float scale = (float) Math.pow(2, zoom - z);
        double world = (double) TileMath.TILE * (1L << z);
        double px = cx * world, py = cy * world;
        // Heading up, the car sits lower so more of the road ahead shows.
        float ax = w * anchorFx, ay = h * anchorFy + (headingUp ? h * 0.12f : 0f);

        canvas.save();
        canvas.translate(ax, ay);
        canvas.rotate(-rotation);
        canvas.scale(scale, scale);
        // The tiles under the view: its corners, turned onto the map, and the box round them.
        float left = Float.MAX_VALUE, top = Float.MAX_VALUE, right = -Float.MAX_VALUE, bottom = -Float.MAX_VALUE;
        double turn = Math.toRadians(rotation);
        float cos = (float) Math.cos(turn), sin = (float) Math.sin(turn);
        for (int corner = 0; corner < 4; corner++) {
            float sx = ((corner & 1) == 0 ? -ax : w - ax) / scale, sy = (corner < 2 ? -ay : h - ay) / scale;
            float mx = sx * cos - sy * sin, my = sx * sin + sy * cos;
            left = Math.min(left, mx);
            right = Math.max(right, mx);
            top = Math.min(top, my);
            bottom = Math.max(bottom, my);
        }
        int n = 1 << z;
        int wanted = 0, drawn = 0;
        gap.setStrokeWidth(Math.max(1f, u) / scale);
        int tx0 = (int) Math.floor((px + left) / TileMath.TILE), tx1 = (int) Math.floor((px + right) / TileMath.TILE);
        int ty0 = (int) Math.max(0, Math.floor((py + top) / TileMath.TILE));
        int ty1 = (int) Math.min(n - 1, Math.floor((py + bottom) / TileMath.TILE));
        for (int ty = ty0; ty <= ty1; ty++) {
            for (int tx = tx0; tx <= tx1; tx++) {
                int wx = ((tx % n) + n) % n;
                float l = (float) (tx * (double) TileMath.TILE - px), t = (float) (ty * (double) TileMath.TILE - py);
                dst.set(l, t, l + TileMath.TILE, t + TileMath.TILE);
                Bitmap b = cache.get(z, wx, ty);
                wanted++;
                if (b != null) {
                    canvas.drawBitmap(b, null, dst, tilePaint);
                    drawn++;
                    continue;
                }
                // Still on its way: the coarser tile's quarter, if that one is in memory.
                Bitmap parent = z > TileMath.MIN_ZOOM ? cache.peek(z - 1, wx >> 1, ty >> 1) : null;
                if (parent != null) {
                    int half = TileMath.TILE / 2;
                    int sx = (wx & 1) * half, sy = (ty & 1) * half;
                    src.set(sx, sy, sx + half, sy + half);
                    canvas.drawBitmap(parent, src, dst, tilePaint);
                    drawn++;
                } else {
                    canvas.drawRect(dst, gap);
                }
            }
        }
        canvas.restore();
        tilesWanted = wanted;
        tilesDrawn = drawn;

        // The car: where it is relative to the view's centre, turned with the map.
        double dx = (carX - cx) * world * scale, dy = (carY - cy) * world * scale;
        double rad = Math.toRadians(-rotation);
        float mx = ax + (float) (dx * Math.cos(rad) - dy * Math.sin(rad));
        float my = ay + (float) (dx * Math.sin(rad) + dy * Math.cos(rad));
        drawCar(canvas, mx, my, carBearing - rotation);

        if (animating(now)) postInvalidateDelayed(FRAME_MS);
    }

    private void drawCar(Canvas canvas, float x, float y, float turn) {
        float size = 40 * u;
        // A blue disc in a white ring with a white arrow, in two rings of glow; grey while the fix is old.
        int colour = stale ? 0xFF8A93A3 : 0xFF2B7BF5;
        halo.setColor((colour & 0x00FFFFFF) | 0x26000000);
        canvas.drawCircle(x, y, size * 1.25f, halo);
        halo.setColor((colour & 0x00FFFFFF) | 0x47000000);
        canvas.drawCircle(x, y, size * 0.9f, halo);
        marker.setColor(colour);
        canvas.drawCircle(x, y, size * 0.6f, marker);
        markerEdge.setStrokeWidth(Math.max(2f, 3f * u));
        canvas.drawCircle(x, y, size * 0.6f, markerEdge);
        canvas.save();
        canvas.translate(x, y);
        canvas.rotate(turn);
        canvas.scale(size * 0.62f, size * 0.62f);
        canvas.drawPath(arrow, disc);
        canvas.restore();
    }

    // ---- Touch ----

    @Override
    @SuppressWarnings("ClickableViewAccessibility") // taps go through performClick, in the gesture detector
    public boolean onTouchEvent(MotionEvent e) {
        return gestures.onTouchEvent(e) || super.onTouchEvent(e);
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    private void pan(float dx, float dy) {
        if (!hasFix) return;
        long now = now();
        if (following) {
            float t = recenterT(now);
            camX = recenterFromX + (carX(now) - recenterFromX) * t;
            camY = recenterFromY + (carY(now) - recenterFromY) * t;
            following = false;
            if (listener != null) listener.onFollowChanged(false);
        }
        // The finger's move, turned back from the map's rotation, in world units.
        double rad = Math.toRadians(headingUp ? bearing(now) : 0f);
        double wx = dx * Math.cos(rad) - dy * Math.sin(rad), wy = dx * Math.sin(rad) + dy * Math.cos(rad);
        double world = TileMath.TILE * Math.pow(2, zoom(now));
        camX += wx / world;
        camY += wy / world;
        invalidate();
    }

    @Override
    public void onTileReady() {
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        cache.cancel();
    }
}
