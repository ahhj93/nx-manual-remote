package com.samsungimaging.connectionmanager.app.pullservice.demo.rvf;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;
import com.samsungimaging.connectionmanager.app.pullservice.controller.DeviceController;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.Locale;

/**
 * Shows the photo for a few seconds after it was taken. ReflexHud draws it.
 *
 * The original app downloads the photo only when it is also saved on the phone, and
 * never in RAW. In these cases only the beginning of the file is read here: Samsung
 * RAW files start with a ready-made JPEG about as large as the phone's screen.
 */
public final class Review {
    static final long SHOW_MS = 3000;

    /** What the first request asks for: enough for the preview of a RAW file. */
    static final int FIRST = 1280 * 1024;
    private static final int NEXT = 4 * 1024 * 1024;
    private static final int MAX = 20 * 1024 * 1024;
    /** The live view starts again only after the download, so it must stay short. */
    private static final long DEADLINE_MS = 8000;
    /** Smaller images in a RAW file are thumbnails. */
    private static final int MIN_WIDTH = 1000;

    private static final String PREFS = "nxmr";
    private static final String OFF = "review_off";

    static final class Shot {
        final Bitmap bitmap;
        final int rotation;
        final String info;
        boolean hold;
        long until;

        Shot(Bitmap bitmap, int rotation, String info) {
            this.bitmap = bitmap;
            this.rotation = rotation;
            this.info = info;
        }
    }

    private static volatile Shot current;
    private static WeakReference<LiveShutter> screen = new WeakReference<LiveShutter>(null);
    private static String lastName = "";

    private Review() {
    }

    // ------------------------------------------------------------------ for ReflexHud

    static void attach(LiveShutter a) {
        if (screen.get() != a) {
            screen = new WeakReference<LiveShutter>(a);
            current = null;
        }
    }

    static Shot current() {
        return current;
    }

    static void clear() {
        current = null;
    }

    static boolean enabled(Context c) {
        return !c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(OFF, false);
    }

    /** Returns the new state. */
    static boolean toggle(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        boolean on = p.getBoolean(OFF, false);
        p.edit().putBoolean(OFF, !on).commit();
        return on;
    }

    // ------------------------------------------------------------------------- hooks

    /**
     * In ShotPrepareTask.doInBackground(): the photo stays in the camera. Runs in the
     * background, before the live view starts again, like the original download.
     */
    public static void fetch(LiveShutter a) {
        try {
            if (!ReflexHud.supported(a) || !enabled(a)) {
                return;
            }
            DeviceController dc = a.getDeviceController();
            String url = dc.getAFShotResult();
            if (url == null || !url.startsWith("http") || isLast(url)
                    || String.valueOf(dc.getDriveValue()).toUpperCase(Locale.ENGLISH).contains("CONTINUOUS")) {
                return;
            }
            long t = System.nanoTime();
            byte[][] data = new byte[1][];
            int[] jpeg = download(url, data);
            Log.i(Journal.TAG, "review: " + url + " quality=" + dc.getQualityValue() + " -> " + Arrays.toString(jpeg)
                    + " in " + (System.nanoTime() - t) / 1000000 + " ms");
            show(a, data[0], jpeg);
        } catch (Throwable e) {
            // no preview then, but the live view must come back
            Log.w(Journal.TAG, "review", e);
        }
    }

    /** At the start of Graph.getThumbnail(): the original app has just saved a photo on the phone. */
    public static void saved(final String file) {
        final LiveShutter a = screen.get();
        if (a == null || file == null || !ReflexHud.supported(a) || !enabled(a) || isLast(file)) {
            return;
        }
        new Thread("review") {
            @Override
            public void run() {
                try {
                    File f = new File(file);
                    int size = (int) Math.min(f.length(), MAX);
                    byte[] d = new byte[size];
                    int len = 0;
                    InputStream in = new FileInputStream(f);
                    try {
                        for (int n = in.read(d); n > 0; n = in.read(d, len, size - len)) {
                            len += n;
                        }
                    } finally {
                        in.close();
                    }
                    int[] jpeg = find(d, len, true);
                    Log.i(Journal.TAG, "review: " + f.getName() + " -> " + Arrays.toString(jpeg));
                    show(a, d, jpeg);
                } catch (Throwable e) {
                    Log.w(Journal.TAG, "review", e);
                }
            }
        }.start();
    }

    /** The camera can announce the same photo twice. */
    private static synchronized boolean isLast(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        if (name.lastIndexOf('.') > 0) {
            name = name.substring(0, name.lastIndexOf('.')); // RAW + JPEG is one photo
        }
        if (name.equals(lastName)) {
            return true;
        }
        lastName = name;
        return false;
    }

    private static void show(LiveShutter a, byte[] d, int[] jpeg) {
        if (jpeg == null) {
            return;
        }
        int off = jpeg[0];
        int len = jpeg[1] - jpeg[0];
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(d, off, len, o);
        int target = Math.max(a.surfaceViewWidth, a.surfaceViewHeight);
        o.inSampleSize = 1;
        while (o.outWidth / (o.inSampleSize * 2) >= target * 0.55f) {
            o.inSampleSize *= 2;
        }
        o.inJustDecodeBounds = false;
        Bitmap b = BitmapFactory.decodeByteArray(d, off, len, o);
        if (b == null) {
            Log.w(Journal.TAG, "review: not decoded");
            return;
        }
        DeviceController dc = a.getDeviceController();
        current = new Shot(b, jpeg[2], ReflexHud.label(ReflexHud.TV, dc.getShutterSpeedValue()) + "    "
                + ReflexHud.label(ReflexHud.AV, dc.getApertureValue()) + "    ISO "
                + ReflexHud.label(ReflexHud.ISO, dc.getISOValue()));
    }

    // ---------------------------------------------------------------------- download

    /** Reads just enough of the file. Returns {start, end, rotation} of the JPEG in data[0], or null. */
    static int[] download(String address, byte[][] data) throws IOException {
        long deadline = System.nanoTime() + DEADLINE_MS * 1000000;
        byte[] buf = new byte[FIRST];
        int len = 0;
        int errors = 0;
        while (true) {
            int want = len == 0 ? FIRST : Math.min(MAX, len + NEXT);
            HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
            c.setConnectTimeout(3000);
            c.setReadTimeout(3000);
            c.setUseCaches(false);
            if (errors < 2) {
                c.setRequestProperty("Range", "bytes=" + len + "-" + (want - 1));
            }
            boolean end = false;
            try {
                int code = c.getResponseCode();
                if (code != 200 && code != 206) {
                    if (len > 0 && code == 416) {
                        return null; // nothing after what was read
                    }
                    if (++errors > 2) {
                        throw new IOException("HTTP " + code);
                    }
                    // the camera may still be writing the file, or may not know about ranges
                    pause(500);
                    continue;
                }
                boolean part = code == 206;
                if (!part) {
                    // the whole file is coming, from its beginning
                    len = 0;
                    want = MAX;
                }
                int next = FIRST;
                InputStream in = c.getInputStream();
                try {
                    while (len < want) {
                        if (System.nanoTime() > deadline) {
                            throw new IOException("too slow, " + len + " bytes read");
                        }
                        if (len == buf.length) {
                            buf = Arrays.copyOf(buf, Math.min(MAX, buf.length * 2));
                        }
                        int n = in.read(buf, len, Math.min(want, buf.length) - len);
                        if (n < 0) {
                            end = true;
                            break;
                        }
                        len += n;
                        if (!part && len >= next) {
                            int[] jpeg = find(buf, len, false);
                            if (jpeg != null) {
                                data[0] = buf;
                                return jpeg;
                            }
                            next = len + 1024 * 1024;
                        }
                    }
                } finally {
                    in.close();
                }
            } finally {
                c.disconnect();
            }
            int[] jpeg = find(buf, len, end);
            if (jpeg != null || end || len >= MAX) {
                data[0] = buf;
                return jpeg;
            }
        }
    }

    private static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ----------------------------------------------------------------------- formats

    /**
     * The JPEG to show: the file itself, or the first large one stored in a RAW file.
     * Returns {start, end, rotation}, or null when it is not there or not complete yet.
     */
    static int[] find(byte[] d, int len, boolean complete) {
        if (len < 16) {
            return null;
        }
        if (soi(d, 0)) {
            return complete ? new int[] {0, len, exifRotation(d, len)} : null;
        }
        for (int i = 0; i < len - 4; i++) {
            if (soi(d, i)) {
                int end = jpegEnd(d, i, len);
                if (end > 0) {
                    return new int[] {i, end, tiffRotation(d, 0, len)};
                }
            }
        }
        return null;
    }

    private static boolean soi(byte[] d, int i) {
        return d[i] == (byte) 0xFF && d[i + 1] == (byte) 0xD8 && d[i + 2] == (byte) 0xFF;
    }

    private static int u16(byte[] d, int i) {
        return (d[i] & 0xFF) << 8 | d[i + 1] & 0xFF;
    }

    /** End of the JPEG that starts at i. 0 when it is not a complete, large, ordinary JPEG. */
    private static int jpegEnd(byte[] d, int i, int len) {
        int p = i + 2;
        boolean large = false;
        while (p + 9 < len) {
            if (d[p] != (byte) 0xFF) {
                return 0;
            }
            int m = d[p + 1] & 0xFF;
            if (m == 0xFF) {
                p++; // padding
                continue;
            }
            if (m < 0xC0 || m >= 0xD0 && m <= 0xD9) {
                return 0;
            }
            if (m >= 0xC0 && m <= 0xCF && m != 0xC4 && m != 0xC8 && m != 0xCC) {
                if (m > 0xC2) {
                    return 0; // lossless and other kinds that Android cannot show
                }
                large = u16(d, p + 7) >= MIN_WIDTH;
            }
            p += 2 + u16(d, p + 2);
            if (m == 0xDA) {
                if (!large) {
                    return 0;
                }
                break;
            }
        }
        for (; p + 1 < len; p++) {
            if (d[p] == (byte) 0xFF) {
                int m = d[p + 1] & 0xFF;
                if (m == 0xD9) {
                    return p + 2;
                }
                if (m == 0xD8) {
                    return 0; // another image starts here: this one is damaged
                }
            }
        }
        return 0;
    }

    private static int exifRotation(byte[] d, int len) {
        int p = 2;
        while (p + 18 < len && d[p] == (byte) 0xFF && (d[p + 1] & 0xFF) >= 0xE0) {
            if (d[p + 1] == (byte) 0xE1 && d[p + 4] == 'E' && d[p + 5] == 'x') {
                return tiffRotation(d, p + 10, len);
            }
            p += 2 + u16(d, p + 2);
        }
        return 0;
    }

    /** The orientation tag of the TIFF header at t, as an angle. */
    private static int tiffRotation(byte[] d, int t, int len) {
        if (t + 8 > len) {
            return 0;
        }
        boolean little = d[t] == 'I';
        long ifd = little ? u16le(d, t + 4) | (long) u16le(d, t + 6) << 16 : (long) u16(d, t + 4) << 16 | u16(d, t + 6);
        if (ifd < 8 || t + ifd + 2 > len) {
            return 0;
        }
        int p = t + (int) ifd;
        int n = little ? u16le(d, p) : u16(d, p);
        p += 2;
        for (int i = 0; i < n && p + 12 <= len; i++, p += 12) {
            if ((little ? u16le(d, p) : u16(d, p)) == 0x112) {
                int v = little ? u16le(d, p + 8) : u16(d, p + 8);
                return v == 3 ? 180 : v == 6 ? 90 : v == 8 ? 270 : 0;
            }
        }
        return 0;
    }

    private static int u16le(byte[] d, int i) {
        return (d[i + 1] & 0xFF) << 8 | d[i] & 0xFF;
    }
}
