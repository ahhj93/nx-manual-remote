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
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;

/**
 * Shows the photo for a few seconds after it was taken. ReflexHud draws it.
 *
 * The original app downloads the photo only when it is also saved on the phone, and
 * never in RAW. In these cases it is read here, for the screen only. Samsung RAW files
 * start with a ready-made JPEG about as large as the phone's screen, so their beginning
 * would be enough, but an NX3000 answers "400" when asked for one: its manual says that
 * RAW files are not sent to the phone. The way out is RAW + JPEG, offered on the screen.
 */
public final class Review {
    static final long SHOW_MS = 3000;

    /** Usually enough for the preview of a RAW file. */
    static final int FIRST = 896 * 1024;
    private static final int STEP = 256 * 1024;
    private static final int MAX = 20 * 1024 * 1024;
    /** The live view starts again only after the download, so it must stay short. */
    private static final long SEARCH_MS = 6000;
    private static final long READ_MS = 12000;
    /** Smaller images in a RAW file are thumbnails. */
    private static final int MIN_WIDTH = 1000;

    private static final String PREFS = "nxmr";
    private static final String OFF = "review_off";

    static final class Shot {
        final Bitmap bitmap;
        final int rotation;
        final String info;
        /** Only when there is no photo to show: the details, to be copied. */
        String report;
        /** Only when there is no photo to show: what to change to get one, or 0. */
        int fix;
        boolean hold;
        long until;

        Shot(Bitmap bitmap, int rotation, String info) {
            this.bitmap = bitmap;
            this.rotation = rotation;
            this.info = info;
        }
    }

    static final int FIX_QUALITY = 1;
    static final int FIX_SAVE = 2;

    /** The camera answered every request with an error. */
    static final class Refused extends IOException {
        Refused(String message) {
            super(message);
        }
    }

    private static volatile Shot current;
    private static WeakReference<LiveShutter> screen = new WeakReference<LiveShutter>(null);
    private static String lastName = "";
    private static long lastTime;
    private static final StringBuilder notes = new StringBuilder();
    /** The settings with which the camera refused the photo, and how many times in a row. */
    private static String refusedWith = "";
    private static int refusals;
    /** Photos shown and failures reported so far. */
    private static volatile int results;

    private Review() {
    }

    // ------------------------------------------------------------------ for ReflexHud

    static void attach(LiveShutter a) {
        if (screen.get() != a) {
            screen = new WeakReference<LiveShutter>(a);
            current = null;
            refusals = 0;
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
        refusals = 0;
        return on;
    }

    /** The quality that keeps the RAW file and adds a JPEG, or null. The last one has the smallest JPEG. */
    static String rawAndJpeg(DeviceController dc) {
        String found = null;
        ArrayList<String> items = dc.getQualityMenuItems();
        for (int i = 0; i < items.size(); i++) {
            String s = items.get(i).trim();
            if (s.toUpperCase(Locale.ENGLISH).startsWith("RAW") && s.length() > 3) {
                found = items.get(i);
            }
        }
        return found;
    }

    private static boolean rawOnly(String quality) {
        return "RAW".equalsIgnoreCase(String.valueOf(quality).trim());
    }

    // ------------------------------------------------------------------------- hooks

    /**
     * In ShotPrepareTask.doInBackground(): the photo stays in the camera. Runs in the
     * background, before the live view starts again, like the original download.
     */
    public static void fetch(LiveShutter a) {
        if (ReflexHud.supported(a) && enabled(a) && !continuous(a.getDeviceController())) {
            fetchFrom(a, a.getDeviceController().getAFShotResult());
        }
    }

    private static boolean continuous(DeviceController dc) {
        return String.valueOf(dc.getDriveValue()).toUpperCase(Locale.ENGLISH).contains("CONTINUOUS");
    }

    private static void fetchFrom(LiveShutter a, String url) {
        try {
            if (url == null || !url.startsWith("http")) {
                note("no address: '" + url + "'");
                return; // shotDone() reports it
            }
            if (isLast(url)) {
                return;
            }
            DeviceController dc = a.getDeviceController();
            boolean raw = rawOnly(dc.getQualityValue());
            String with = dc.getQualityValue() + " / " + dc.getFileSaveValue();
            if (!with.equals(refusedWith)) {
                refusals = 0;
                refusedWith = with;
            }
            // a JPEG may only have been late, so it gets a second chance
            if (refusals >= (raw ? 1 : 2)) {
                note("not asked: refused before with " + with);
                return;
            }
            long t = System.nanoTime();
            byte[][] data = new byte[1][];
            int[] jpeg;
            try {
                jpeg = download(addresses(url, raw), raw ? 3 : 5, data);
            } catch (Refused e) {
                refusals++;
                note("quality: " + dc.getQualityMenuItems() + ", save: " + dc.getFileSaveMenuItems());
                fail(a, e.getMessage(), raw ? rawAndJpeg(dc) != null ? FIX_QUALITY : 0
                        : isPhone(dc) ? 0 : FIX_SAVE);
                return;
            }
            refusals = 0;
            note(Arrays.toString(jpeg) + " in " + (System.nanoTime() - t) / 1000000 + " ms");
            show(a, data[0], jpeg);
        } catch (Throwable e) {
            // no preview then, but the live view must come back
            Log.w(Journal.TAG, "review", e);
            fail(a, e instanceof IOException ? String.valueOf(e.getMessage()) : e.toString());
        }
    }

    /** Whether photos are also saved on the phone: the first choice of the original app. */
    private static boolean isPhone(DeviceController dc) {
        ArrayList<String> items = dc.getFileSaveMenuItems();
        return items.size() < 2 || items.get(0).equals(dc.getFileSaveValue());
    }

    /**
     * Where the photo may be. The camera can announce a JPEG although it only wrote a RAW
     * file, or the reverse. Samsung cameras also have a small copy at the address + "_SM":
     * the original app shows that one with the oldest models.
     */
    static String[] addresses(String url, boolean rawOnly) {
        int dot = url.lastIndexOf('.');
        String ext = dot > url.lastIndexOf('/') ? url.substring(dot + 1) : "";
        if (!ext.equalsIgnoreCase("JPG") && !ext.equalsIgnoreCase("SRW")) {
            return new String[] {url, url + "_SM"};
        }
        boolean small = ext.equals(ext.toLowerCase(Locale.ENGLISH));
        String jpg = url.substring(0, dot + 1) + (small ? "jpg" : "JPG");
        String srw = url.substring(0, dot + 1) + (small ? "srw" : "SRW");
        return rawOnly ? new String[] {srw, srw + "_SM", jpg + "_SM", jpg} : new String[] {jpg, jpg + "_SM", srw};
    }

    /** At the end of DeviceController.shotAct(): what the camera answered. */
    public static void shotDone(DeviceController dc) {
        try {
            synchronized (notes) {
                notes.setLength(0);
            }
            String url = dc.getAFShotResult();
            note("shot: address='" + url + "' quality=" + dc.getQualityValue() + " drive=" + dc.getDriveValue()
                    + " save=" + dc.getFileSaveValue() + " version=" + dc.getVersionPrefix() + dc.getVersion());
            final LiveShutter a = screen.get();
            if (a == null || !ReflexHud.supported(a) || !enabled(a) || continuous(dc) || url != null && url.startsWith("http")) {
                return;
            }
            // the address may still come in an event
            final int before = results;
            new Thread("review") {
                @Override
                public void run() {
                    pause(6000);
                    if (results == before) {
                        fail(a, ReflexHud.french() ? "l'appareil photo n'a pas donné l'adresse de la photo"
                                : "the camera did not give the address of the photo");
                    }
                }
            }.start();
        } catch (RuntimeException e) {
            Log.w(Journal.TAG, "review", e);
        }
    }

    /** At the start of Graph.getThumbnail(): the original app has just saved a photo on the phone. */
    public static void saved(final String file) {
        final LiveShutter a = screen.get();
        if (a == null || file == null || !ReflexHud.supported(a) || !enabled(a)) {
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
                    if (size > 0) {
                        InputStream in = new FileInputStream(f);
                        try {
                            for (int n = in.read(d); n > 0; n = in.read(d, len, size - len)) {
                                len += n;
                            }
                        } finally {
                            in.close();
                        }
                    }
                    int[] jpeg = find(d, len, true);
                    note("saved " + f.getName() + ", " + len + " bytes -> " + Arrays.toString(jpeg));
                    if (jpeg == null) {
                        // the original download found nothing at the announced address
                        fetchFrom(a, a.getDeviceController().getAFShotResult());
                    } else if (!isLast(file)) {
                        show(a, d, jpeg);
                    }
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
        long now = System.nanoTime() / 1000000;
        if (name.equals(lastName) && now - lastTime < 30000) {
            return true;
        }
        lastName = name;
        lastTime = now;
        return false;
    }

    /** What happened since the last shot, for the report. */
    private static void note(String s) {
        Log.i(Journal.TAG, "review: " + s);
        synchronized (notes) {
            if (notes.length() < 8000) {
                notes.append(s).append('\n');
            }
        }
    }

    private static void fail(LiveShutter a, String why) {
        fail(a, why, 0);
    }

    private static void fail(LiveShutter a, String why, int fix) {
        note("failed: " + why);
        results++;
        if (screen.get() != a) {
            return;
        }
        String detail;
        synchronized (notes) {
            detail = notes.toString();
        }
        Shot s = new Shot(null, 0, why);
        s.report = Journal.snapshot("Review: " + why, detail);
        s.fix = fix;
        s.hold = true;
        current = s;
    }

    private static void show(LiveShutter a, byte[] d, int[] jpeg) {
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
            fail(a, "JPEG not decoded");
            return;
        }
        results++;
        DeviceController dc = a.getDeviceController();
        current = new Shot(b, jpeg[2], ReflexHud.label(ReflexHud.TV, dc.getShutterSpeedValue()) + "    "
                + ReflexHud.label(ReflexHud.AV, dc.getApertureValue()) + "    ISO "
                + ReflexHud.label(ReflexHud.ISO, dc.getISOValue()));
    }

    // ---------------------------------------------------------------------- download

    /**
     * Reads the photo at the first address that has one. Returns {start, end, rotation}
     * of the JPEG in data[0].
     */
    static int[] download(String[] addresses, int rounds, byte[][] data) throws IOException {
        long deadline = System.nanoTime() + SEARCH_MS * 1000000;
        IOException last = null;
        // the camera needs a moment to write the file
        for (int round = 0; round < rounds; round++) {
            pause(round * 700);
            for (String address : addresses) {
                try {
                    return read(address, round % 2 == 1, data);
                } catch (Refused e) {
                    last = last == null ? e : last; // the first address is the one to name
                } catch (IOException e) {
                    note("  " + e);
                    last = e;
                }
                if (System.nanoTime() > deadline) {
                    throw last;
                }
            }
        }
        throw last;
    }

    /**
     * One request on a plain socket, and nothing the camera could dislike in it: the
     * cameras' server is very simple. The other form is the one the live view uses.
     */
    private static int[] read(String address, boolean likeLiveView, byte[][] data) throws IOException {
        URL url = new URL(address);
        int port = url.getPort() > 0 ? url.getPort() : 80;
        String name = address.substring(address.lastIndexOf('/') + 1);
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(url.getHost(), port), 3000);
            s.setSoTimeout(3000);
            String host = "Host: " + url.getHost() + ":" + port + "\r\nConnection: close\r\n\r\n";
            s.getOutputStream().write(("GET " + url.getFile() + (likeLiveView
                    ? " HTTP/1.1\r\nAccept: */*\r\nRange: bytes=0-\r\n" : " HTTP/1.0\r\n") + host).getBytes("US-ASCII"));
            InputStream in = s.getInputStream();
            String head = head(in);
            int code = code(head);
            boolean ok = code == 200 || code == 206;
            s.setSoTimeout(ok ? 3000 : 500);
            note("GET " + name + (likeLiveView ? " (1.1)" : "") + " -> " + (ok ? head : head + " | " + start(in)));
            if (!ok) {
                throw code >= 400 ? new Refused(name + ": HTTP " + code) : new IOException(name + ": '" + head + "'");
            }
            return body(in, length(head), name, data);
        } finally {
            s.close();
        }
    }

    private static int[] body(InputStream in, int length, String name, byte[][] data) throws IOException {
        long deadline = System.nanoTime() + READ_MS * 1000000;
        byte[] buf = new byte[FIRST];
        int len = 0;
        int next = FIRST;
        int[] jpeg = null;
        while (jpeg == null) {
            if (len == buf.length && len < MAX) {
                buf = Arrays.copyOf(buf, Math.min(MAX, len * 2));
            }
            int n = len < MAX && len != length ? in.read(buf, len, buf.length - len) : -1;
            if (n < 0) {
                // a file that is still being written is shorter than announced
                jpeg = find(buf, len, len == MAX || length < 0 || len == length);
                break;
            }
            len += n;
            if (len >= next) {
                jpeg = find(buf, len, false);
                next = len + STEP;
            }
            if (System.nanoTime() > deadline) {
                throw new IOException(name + ": too slow, " + len / 1024 + " KB");
            }
        }
        note("  " + len + " bytes, starts with " + hex(buf, len));
        if (jpeg == null) {
            throw new IOException(name + ": no image, " + len / 1024 + " KB, " + hex(buf, len));
        }
        data[0] = buf;
        return jpeg;
    }

    /** Status and headers, on one line. */
    private static String head(InputStream in) throws IOException {
        StringBuilder b = new StringBuilder();
        int empty = 0;
        for (int c = in.read(); c >= 0 && b.length() < 4000; c = in.read()) {
            if (c == '\n') {
                if (++empty == 2) {
                    break;
                }
                b.append(" | ");
            } else if (c != '\r') {
                empty = 0;
                b.append((char) c);
            }
        }
        while (b.length() >= 3 && b.lastIndexOf(" | ") == b.length() - 3) {
            b.setLength(b.length() - 3);
        }
        return b.toString();
    }

    private static int code(String head) {
        int i = head.indexOf(' ');
        try {
            return head.startsWith("HTTP/") ? Integer.parseInt(head.substring(i + 1, i + 4)) : 0;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private static int length(String head) {
        for (String line : head.split(" \\| ")) {
            if (line.toLowerCase(Locale.ENGLISH).startsWith("content-length:")) {
                try {
                    return Integer.parseInt(line.substring(15).trim());
                } catch (NumberFormatException e) {
                    return -1;
                }
            }
        }
        return -1;
    }

    /** What the camera says about the error. */
    private static String start(InputStream in) {
        StringBuilder b = new StringBuilder();
        try {
            for (int c = in.read(); c >= 0 && b.length() < 300; c = in.read()) {
                b.append(c < ' ' || c > '~' ? ' ' : (char) c);
            }
        } catch (IOException e) {
            // the status is enough
        }
        return b.toString();
    }

    private static String hex(byte[] d, int len) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < Math.min(len, 8); i++) {
            b.append(String.format("%02x", d[i]));
        }
        return b.toString();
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
