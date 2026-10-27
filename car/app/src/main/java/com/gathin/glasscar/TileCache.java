package com.gathin.glasscar;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The live map's tiles: OpenStreetMap's own (tile.openstreetmap.org), under its tile usage policy. Only the
 * tiles on screen are asked for, never an area ahead of time; the app names itself in its User-Agent; each tile
 * is kept on disk as long as the server says (7 days at least) and checked again with its ETag after that.
 *
 * In memory, about 96 decoded tiles (12 MB as RGB_565); on disk, up to 50 MB, the oldest dropped first, so the
 * roads the car takes every day draw without the network. Two download threads; decoding is off the main thread.
 */
final class TileCache {

    static final String ATTRIBUTION = "© OpenStreetMap contributors";
    private static final String URL = "https://tile.openstreetmap.org/%d/%d/%d.png";
    private static final long MIN_KEEP_MS = 7L * 24 * 3600_000;
    private static final long DISK_LIMIT = 50L << 20;
    /** After a failed download, tiles come from the disk only, for this long. */
    private static final long OFFLINE_BACKOFF_MS = 30_000;

    interface Listener {
        void onTileReady();
    }

    private final File dir;
    /** Names the app to OpenStreetMap's servers, as their policy asks; only the version changes. */
    private final String userAgent;
    private final LruCache<Long, Bitmap> memory = new LruCache<Long, Bitmap>(12 << 20) {
        @Override
        protected int sizeOf(Long key, Bitmap value) {
            return value.getByteCount();
        }
    };
    private final ExecutorService pool = Executors.newFixedThreadPool(2);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Set<Long> pending = Collections.synchronizedSet(new HashSet<>());
    /** Tiles the server doesn't have (404), not asked for again this session. */
    private final Set<Long> missing = Collections.synchronizedSet(new HashSet<>());
    private volatile Listener listener;
    /** Bumped when the map leaves the screen: downloads asked for before are dropped. */
    private volatile int generation;
    private volatile long offlineUntil;
    private volatile String lastError = "";
    private volatile long diskBytes = -1;
    private volatile int downloaded, fromDisk;

    TileCache(File dir, String version) {
        this.dir = dir;
        userAgent = "GlassTVCar/" + version + " (Android car head unit; +https://github.com/cocombee/glass-tv)";
        pool.execute(this::trimDisk);
    }

    void setListener(Listener l) {
        listener = l;
    }

    static long key(int z, int x, int y) {
        return ((long) z << 50) | ((long) x << 25) | y;
    }

    /** The tile if it is in memory, else null; it is then fetched, and the listener told when it is ready. */
    Bitmap get(int z, int x, int y) {
        long k = key(z, x, y);
        Bitmap b = memory.get(k);
        if (b != null || missing.contains(k) || !pending.add(k)) return b;
        int asked = generation;
        pool.execute(() -> {
            try {
                if (asked == generation) load(z, x, y, k);
            } finally {
                pending.remove(k);
            }
        });
        return null;
    }

    /** Memory only, never fetched: a coarser tile drawn under one still on its way. */
    Bitmap peek(int z, int x, int y) {
        return memory.get(key(z, x, y));
    }

    /** The map is off screen: what was asked for and not yet started is dropped. */
    void cancel() {
        generation++;
    }

    void close() {
        cancel();
        pool.shutdownNow();
        memory.evictAll();
    }

    boolean offline() {
        return System.currentTimeMillis() < offlineUntil;
    }

    /** For the map info screen. */
    String stats() {
        long disk = diskBytes;
        return memory.size() / (TileMath.TILE * TileMath.TILE * 2) + " in memory, " + (disk < 0 ? "?" : String.format(java.util.Locale.US,
                "%.1f MB", disk / 1048576.0)) + " on disk; this session " + downloaded + " downloaded, " + fromDisk
                + " from disk" + (lastError.isEmpty() ? "" : "; last error: " + lastError);
    }

    // ---- Loading, on a pool thread ----

    private void load(int z, int x, int y, long k) {
        File png = new File(dir, z + "/" + x + "/" + y + ".png");
        File meta = new File(dir, z + "/" + x + "/" + y + ".meta");
        String[] m = readMeta(meta); // expiry millis, ETag
        long expires = m == null ? 0 : parseLong(m[0]);
        String etag = m == null || m.length < 2 ? null : m[1];
        boolean fresh = png.exists() && System.currentTimeMillis() < expires;
        if (!fresh && !offline()) {
            try {
                download(z, x, y, png, meta, png.exists() ? etag : null);
            } catch (IOException e) {
                lastError = e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
                offlineUntil = System.currentTimeMillis() + OFFLINE_BACKOFF_MS;
            }
        }
        if (!png.exists()) return;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inPreferredConfig = Bitmap.Config.RGB_565;
        Bitmap b = BitmapFactory.decodeFile(png.getPath(), o);
        if (b == null) {
            // A broken file: gone, so it is fetched again next time.
            png.delete();
            meta.delete();
            return;
        }
        if (fresh) {
            fromDisk++;
            png.setLastModified(System.currentTimeMillis()); // used: kept longest when the disk is trimmed
        }
        memory.put(k, b);
        Listener l = listener;
        if (l != null) main.post(l::onTileReady);
    }

    private void download(int z, int x, int y, File png, File meta, String etag) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(String.format(java.util.Locale.US, URL, z, x, y))
                .openConnection();
        c.setConnectTimeout(8_000);
        c.setReadTimeout(8_000);
        c.setRequestProperty("User-Agent", userAgent);
        if (etag != null) c.setRequestProperty("If-None-Match", etag);
        try {
            int code = c.getResponseCode();
            long keep = keepFor(c.getHeaderField("Cache-Control"));
            String newTag = c.getHeaderField("ETag");
            if (code == HttpURLConnection.HTTP_NOT_MODIFIED) {
                writeMeta(meta, keep, newTag != null ? newTag : etag);
                return;
            }
            if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                missing.add(key(z, x, y));
                return;
            }
            if (code != HttpURLConnection.HTTP_OK) throw new IOException("HTTP " + code);
            File parent = png.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("can't save");
            File part = new File(png.getPath() + ".part");
            long size = 0;
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(part)) {
                byte[] buf = new byte[8192];
                for (int n; (n = in.read(buf)) > 0; ) {
                    out.write(buf, 0, n);
                    size += n;
                }
            }
            if (!part.renameTo(png)) throw new IOException("can't save");
            writeMeta(meta, keep, newTag);
            downloaded++;
            if (diskBytes >= 0) diskBytes += size;
            if (diskBytes > DISK_LIMIT) trimDisk();
        } finally {
            c.disconnect();
        }
    }

    private static final Pattern MAX_AGE = Pattern.compile("max-age=(\\d+)");

    /** How long the server lets a tile be kept: its max-age, and never less than the policy's 7 days. */
    static long keepFor(String cacheControl) {
        long ms = 0;
        if (cacheControl != null) {
            Matcher m = MAX_AGE.matcher(cacheControl);
            if (m.find()) ms = parseLong(m.group(1)) * 1000;
        }
        return Math.max(MIN_KEEP_MS, ms);
    }

    private static void writeMeta(File meta, long keep, String etag) {
        String text = (System.currentTimeMillis() + keep) + "\n" + (etag == null ? "" : etag);
        try {
            Files.write(meta.toPath(), text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            // Without it the tile is fetched again next time: no harm.
        }
    }

    private static String[] readMeta(File meta) {
        try {
            return new String(Files.readAllBytes(meta.toPath()), StandardCharsets.UTF_8).split("\n", 2);
        } catch (IOException e) {
            return null;
        }
    }

    private static long parseLong(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Keeps the disk cache under its limit, the tiles not touched longest dropped first. */
    private void trimDisk() {
        List<File> files = new ArrayList<>();
        collect(dir, files);
        long total = 0;
        for (File f : files) total += f.length();
        if (total > DISK_LIMIT) {
            files.sort((a, b) -> Long.compare(a.lastModified(), b.lastModified()));
            long target = DISK_LIMIT * 8 / 10;
            for (File f : files) {
                if (total <= target) break;
                long len = f.length();
                if (f.delete()) total -= len;
            }
        }
        diskBytes = total;
    }

    private static void collect(File d, List<File> into) {
        File[] list = d.listFiles();
        if (list == null) return;
        for (File f : list) {
            if (f.isDirectory()) collect(f, into);
            else into.add(f);
        }
    }
}
