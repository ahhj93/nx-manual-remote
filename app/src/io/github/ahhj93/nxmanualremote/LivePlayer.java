package io.github.ahhj93.nxmanualremote;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Build;
import android.os.SystemClock;
import android.view.Surface;
import io.github.ahhj93.nxmanualremote.cam.AviReader;
import io.github.ahhj93.nxmanualremote.cam.Camera;
import io.github.ahhj93.nxmanualremote.cam.H264;
import io.github.ahhj93.nxmanualremote.cam.Http;
import io.github.ahhj93.nxmanualremote.cam.Late;
import io.github.ahhj93.nxmanualremote.cam.Nudge;
import java.io.BufferedInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * Shows the live view of the camera, with as little delay as possible: an image is drawn
 * as soon as it is decoded, and only the newest one.
 *
 * Decoders like to keep images back. The stream is changed to tell them not to, and when
 * the decoder of the phone still does, the one of Android takes its place. That one keeps
 * two images whatever the stream says, so it is nudged: see Nudge.
 */
final class LivePlayer {
    interface Listener {
        /** The first image is there, or there has been none for a while. Any thread. */
        void live(boolean on);

        /** The camera took the connection and never sent an image. Any thread. */
        void stuck();
    }

    /**
     * Silence after which the stream is opened again. The older cameras need time to start it,
     * and do not like it closed.
     */
    private static final int QUIET_MS = 3000, QUIET_OLD_MS = 30000;
    /** Before the first image. */
    private static final int START_MS = 5000;
    private static final int SLOW_MS = 60;
    /** A decoder can keep more images than it did before. Started again, it often does not. */
    private static final int STUCK_MS = 200, RESTARTS = 3;
    static final String[] ANDROID_DECODERS = {"OMX.google.h264.decoder", "c2.android.avc.decoder"};

    private final Context context;
    private final Camera camera;
    private final Listener listener;
    private final Peaking peaking;
    private volatile Thread thread;
    /** Held while the surface or the decoder is used. */
    private final Object lock = new Object();
    private Surface surface;
    private Decoder decoder;
    private volatile int rotation;
    private volatile boolean allowed = true;
    /** The stream must be opened again. */
    private volatile boolean again;
    private volatile Socket socket;
    private volatile boolean on;
    /** When something was last received. */
    private volatile long quietSince;
    /** When the last photo was over, or 0 when there was none since the stream was opened. */
    private volatile long shotAt;
    private volatile boolean started;
    private volatile int width = 640, height = 480;
    private volatile String stats = "";
    private volatile int late;
    /** The least time that an image needed in the decoder, and how often it was started again since. */
    private int best = Integer.MAX_VALUE, restarts;

    /** What was learned about the decoders of this phone. */
    private String name;
    private int firstDelay = -1;
    private boolean settled;
    /** The stream has images that wait for others: it must not be changed. */
    private boolean untouched;
    /** What makes the decoder give its images at once, or null. */
    private Nudge nudge;
    /** It did not like that. */
    private boolean plain;

    LivePlayer(Context context, Camera camera, Listener listener, Peaking peaking) {
        this.context = context.getApplicationContext();
        this.camera = camera;
        this.listener = listener;
        this.peaking = peaking;
        plain = Ui.options(context).getBoolean(Ui.PLAIN, false);
        String known = Ui.options(context).getString(Ui.DECODER, "?");
        if (!known.equals("?")) {
            name = known.length() == 0 ? null : known;
            settled = true;
        }
    }

    // ----------------------------------------------------------------- for the screen

    void start() {
        thread = new Thread("live") {
            @Override
            public void run() {
                loop();
            }
        };
        thread.start();
    }

    void close() {
        thread = null;
        cut();
        show(null);
    }

    /**
     * null: there is no place to draw any more. The stream goes on without being shown, as
     * the camera does not like to see it closed. Nothing is drawn there after the return.
     */
    void show(Surface s) {
        synchronized (lock) {
            surface = s;
            drop();
        }
    }

    /** Degrees, clockwise. */
    void turn(int degrees) {
        rotation = degrees;
    }

    /** The camera changed its stream. */
    void reopen() {
        again = true;
        if (allowed) {
            cut();
        }
    }

    /**
     * No while the camera takes a photo: it may end the stream or only pause it, but a
     * stream opened or closed by the phone at that moment can block the camera.
     */
    void allow(boolean yes) {
        allowed = yes;
        if (yes) {
            quietSince = System.nanoTime();
            shotAt = quietSince;
            if (again) {
                cut();
            }
        }
    }

    boolean on() {
        return on;
    }

    int width() {
        return width;
    }

    int height() {
        return height;
    }

    /** Size, rate and delay in the phone. */
    String stats() {
        return stats;
    }

    private void cut() {
        Socket s = socket;
        if (s != null) {
            try {
                s.close();
            } catch (IOException e) {
                Journal.d("live: " + e);
            }
        }
    }

    private void live(boolean yes) {
        if (yes != on) {
            on = yes;
            listener.live(yes);
        }
    }

    // ------------------------------------------------------------------------- stream

    private boolean running() {
        return thread == Thread.currentThread();
    }

    private void loop() {
        int failures = 0;
        boolean ever = false;
        while (running()) {
            if (!allowed) {
                SystemClock.sleep(10);
                continue;
            }
            again = false;
            int images = 0;
            long t = SystemClock.elapsedRealtime();
            try {
                images = play();
            } catch (IOException e) {
                if (running() && !again) {
                    Journal.d("live: " + e);
                }
            } catch (RuntimeException e) {
                Journal.e("live", e);
            } finally {
                synchronized (lock) {
                    drop();
                }
            }
            if (!running() || again || !allowed) {
                failures = 0;
                continue;
            }
            failures = images > 0 ? 1 : failures + 1;
            ever |= images > 0;
            if (!ever && camera.recent() && SystemClock.elapsedRealtime() - t >= START_MS) {
                listener.stuck();
            }
            if (failures > 2) {
                live(false);
            }
            if (images == 0 && failures % 3 == 1) {
                camera.wake();
            }
            if (failures % 5 == 4) {
                camera.check(); // it may have left
            }
            SystemClock.sleep(Math.min(1000, 120 * failures));
        }
        live(false);
    }

    /** Waits as long as the camera takes a photo, then a moment more for the next image. */
    private final class Patient extends FilterInputStream {
        Patient(InputStream in) {
            super(in);
            quietSince = System.nanoTime();
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            while (true) {
                try {
                    int n = super.read(b, off, len);
                    quietSince = System.nanoTime();
                    return n;
                } catch (SocketTimeoutException e) {
                    if (!running() || allowed && System.nanoTime() - quietSince > patience() * 1000000L) {
                        throw e;
                    }
                }
            }
        }
    }

    private int patience() {
        return !camera.recent() ? QUIET_OLD_MS : started ? QUIET_MS : START_MS;
    }

    /**
     * How the images arrive. After a photo, an NX3000 went on in the same connection, but by
     * bursts, with gaps of one or two seconds. The stream is then opened again.
     */
    private final class Flow {
        private static final int WINDOW = 300, GAP_MS = 700, SOON_MS = 1500, WITHIN_MS = 15000, NOTED_MS = 300;

        final Late behind = new Late();
        private final int[] waits = new int[WINDOW];
        private int n, gaps, complete;
        private long last, firstGap;

        void image(boolean alone) {
            complete += alone ? 1 : 0;
            long now = System.nanoTime();
            int ms = (int) ((now - last) / 1000000);
            boolean calm = last > 0 && allowed && (shotAt == 0 || now - shotAt > SOON_MS * 1000000L);
            last = now;
            if (!calm) {
                return;
            }
            waits[n++ % WINDOW] = ms;
            if (ms > NOTED_MS) {
                Journal.d("live: nothing for " + ms + " ms");
            }
            if (n % WINDOW == 0) {
                int[] sorted = waits.clone();
                Arrays.sort(sorted);
                Journal.d("live: received every " + sorted[WINDOW / 2] + " ms, 95% " + sorted[WINDOW * 95 / 100] + ", worst " + sorted[WINDOW - 1]
                        + ", waiting " + behind.average() + " ms, " + complete + " complete");
                complete = 0;
            }
            if (ms < GAP_MS) {
                return;
            }
            if (gaps == 0 || now - firstGap > WITHIN_MS * 1000000L) {
                gaps = 0;
                firstGap = now;
            }
            if (++gaps >= 2 && shotAt > 0 && camera.recent() && camera.phase() == Camera.Phase.READY) {
                Journal.d("live: gaps since the photo, the last one of " + ms + " ms, opened again");
                again = true;
            }
        }
    }

    /** Returns the number of images received before the stream ended. */
    private int play() throws IOException {
        String[] at = camera.stream();
        long t = SystemClock.elapsedRealtime();
        Socket s = Http.open(at[0], Integer.parseInt(at[1]), 500);
        socket = s;
        started = false;
        shotAt = 0;
        int n = 0;
        try {
            s.getOutputStream().write(Http.bytes("GET " + at[2] + " HTTP/1.0\r\nHost: " + at[0] + ":" + at[1] + "\r\n\r\n"));
            InputStream in = new BufferedInputStream(new Patient(s.getInputStream()), 65536);
            String head = Http.readHead(in);
            if (Http.status(head) / 100 != 2) {
                throw new IOException(at[2] + ": HTTP " + Http.status(head));
            }
            AviReader avi = new AviReader(in);
            Flow flow = new Flow();
            for (int len = avi.next(); len >= 0 && running() && !again; len = avi.next()) {
                if (n++ == 0) {
                    Journal.d("live: " + at[2] + ", " + avi.codec() + " " + avi.width() + "x" + avi.height() + ", first image after "
                            + (SystemClock.elapsedRealtime() - t) + " ms, " + units(avi.data(), len));
                    size(avi.width(), avi.height());
                    started = true;
                }
                boolean alone = alone(avi.data(), len);
                flow.image(alone);
                boolean skipping = flow.behind.skips();
                boolean show = flow.behind.take(len, in.available(), alone);
                late = flow.behind.ms();
                if (!show && !skipping) {
                    Journal.d("live: " + late + " ms behind, goes on with the newest image");
                }
                synchronized (lock) {
                    if (!show) {
                        peaking.lost();
                    } else if (surface != null) {
                        image(avi.data(), len, n);
                    }
                }
            }
            return n;
        } finally {
            socket = null;
            s.close();
        }
    }

    /** Whether the image needs no other one. */
    private static boolean alone(byte[] d, int len) {
        return (d[0] & 0xFF) == 0xFF && (d[1] & 0xFF) == 0xD8 || H264.unit(d, len, H264.SPS) != null;
    }

    /** One image of the stream, with the lock. */
    private void image(byte[] d, int len, int n) throws IOException {
        if ((d[0] & 0xFF) == 0xFF && (d[1] & 0xFF) == 0xD8) {
            draw(d, len);
            return;
        }
        byte[] sps = H264.unit(d, len, H264.SPS);
        if (decoder != null && (decoder.failed || decoder.turned != rotation)) {
            if (decoder.failed && nudge != null && !plain && decoder.stopped()) {
                Journal.d("live: goes on without empty images");
                plain = true;
                Ui.options(context).edit().putBoolean(Ui.PLAIN, true).apply();
            }
            drop();
        }
        if (decoder == null) {
            if (sps == null) {
                if (n == 90) {
                    Journal.d("live: no header in 90 images, " + units(d, len));
                }
                return; // a decoder can only start there
            }
            decoder = new Decoder(sps, H264.unit(d, len, H264.PPS));
            nudge = decoder.nudged ? Nudge.of(sps, H264.unit(d, len, H264.PPS)) : null;
        }
        if (!untouched && H264.waits(d, len)) {
            Journal.d("live: some images wait for others");
            untouched = true;
            drop();
            return;
        }
        if (sps != null && !untouched) {
            sps = H264.live(sps, nudge != null);
            d = H264.replace(d, len, sps);
            len = d.length;
        }
        byte[][] empty = nudge == null ? null : nudge.after(d, len);
        peaking.feed(d, len, sps, sps == null ? null : H264.unit(d, len, H264.PPS), width, height, empty);
        decoder.feed(d, len, sps != null);
        for (int i = 0; empty != null && i < empty.length && !decoder.failed; i++) {
            decoder.nudge(empty[i], i);
        }
    }

    static boolean android(String decoder) {
        return Arrays.asList(ANDROID_DECODERS).contains(decoder);
    }

    static ByteBuffer unit(byte[] u) {
        ByteBuffer b = ByteBuffer.allocateDirect(u.length + 4);
        b.putInt(1);
        b.put(u);
        b.flip();
        return b;
    }

    /** With the lock. */
    private void drop() {
        peaking.lost();
        if (decoder != null) {
            decoder.close();
            decoder = null;
        }
    }

    private void size(int w, int h) {
        if (w > 0 && h > 0) {
            width = w;
            height = h;
        }
    }

    /** The kinds of the units of an image, for the journal. */
    private static String units(byte[] d, int len) {
        StringBuilder s = new StringBuilder(len + " bytes, units");
        for (int i = 0; i + 3 < len && s.length() < 80; i++) {
            if (d[i] == 0 && d[i + 1] == 0 && d[i + 2] == 1) {
                s.append(' ').append(d[i + 3] & 0x1F);
            }
        }
        return s.toString();
    }

    // ------------------------------------------------------------------- JPEG streams

    private final Matrix matrix = new Matrix();
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);

    /** The older models send a series of JPEG images. */
    private void draw(byte[] d, int len) {
        Bitmap b = BitmapFactory.decodeByteArray(d, 0, len);
        if (b == null) {
            return;
        }
        size(b.getWidth(), b.getHeight());
        Canvas c = surface.lockCanvas(null);
        try {
            boolean turned = rotation % 180 != 0;
            matrix.reset();
            matrix.postTranslate(-b.getWidth() / 2f, -b.getHeight() / 2f);
            matrix.postRotate(rotation);
            matrix.postScale(c.getWidth() / (float) (turned ? b.getHeight() : b.getWidth()), c.getHeight() / (float) (turned ? b.getWidth() : b.getHeight()));
            matrix.postTranslate(c.getWidth() / 2f, c.getHeight() / 2f);
            c.drawColor(Color.BLACK);
            c.drawBitmap(b, matrix, paint);
        } finally {
            surface.unlockCanvasAndPost(c);
        }
        peaking.feed(b);
        live(true);
    }

    // ------------------------------------------------------------------------ decoder

    private final class Decoder {
        private static final int WINDOW = 60;
        /** Time between two images, for the decoder. The empty ones have a time of their own. */
        private static final long FRAME_US = 33333, EMPTY_US = 11111;
        private static final int SILENT = 30;

        private final MediaCodec codec;
        private final Thread out;
        /** When each image was given to the decoder, by its number. */
        private final long[] given = new long[256];
        private final int[] delays = new int[WINDOW];
        private int fed, measured, stuck;
        private volatile int drawn;
        private volatile boolean closing;
        volatile boolean failed;
        private volatile boolean broke;
        /** The number of the last image that came out. */
        private volatile long last;
        final boolean nudged;
        final int turned = rotation;
        private long since;

        Decoder(byte[] sps, byte[] pps) throws IOException {
            MediaFormat f = MediaFormat.createVideoFormat("video/avc", width, height);
            f.setInteger("rotation-degrees", turned);
            if (Build.VERSION.SDK_INT >= 23) {
                f.setInteger("priority", 0);
            }
            if (Build.VERSION.SDK_INT >= 30) {
                f.setInteger("low-latency", 1);
            }
            MediaCodec m = null;
            if (name != null) {
                try {
                    m = MediaCodec.createByCodecName(name);
                } catch (IOException e) {
                    Journal.d("live: no " + name);
                } catch (IllegalArgumentException e) {
                    Journal.d("live: no " + name);
                }
            }
            codec = m == null ? MediaCodec.createDecoderByType("video/avc") : m;
            nudged = !untouched && !plain && android(codec.getName()) && Nudge.of(sps, pps) != null;
            f.setByteBuffer("csd-0", unit(untouched ? sps : H264.live(sps, nudged)));
            if (pps != null) {
                f.setByteBuffer("csd-1", unit(pps));
            }
            try {
                codec.configure(f, surface, null, 0);
                codec.start();
            } catch (RuntimeException e) {
                codec.release();
                throw e;
            }
            Journal.d("live: decoder " + codec.getName() + ", turned by " + turned + (nudged ? ", with empty images" : ""));
            out = new Thread("live out") {
                @Override
                public void run() {
                    try {
                        output();
                    } catch (RuntimeException e) {
                        if (!closing) {
                            Journal.e("decoder", e);
                            broke = true;
                            failed = true;
                        }
                    }
                }
            };
            out.start();
        }

        /** An image that only makes the ones before it come out. n: which one. */
        void nudge(byte[] d, int n) {
            try {
                int i = codec.dequeueInputBuffer(20000);
                if (i < 0) {
                    return;
                }
                ByteBuffer b = codec.getInputBuffer(i);
                b.clear();
                b.put(d);
                codec.queueInputBuffer(i, 0, d.length, (fed - 1) * FRAME_US + (n + 1) * EMPTY_US, 0);
            } catch (IllegalStateException e) {
                Journal.e("decoder", e);
                broke = true;
                failed = true;
            }
        }

        /** Whether it broke, or images go in and none comes out. */
        boolean stopped() {
            return broke || fed - last > SILENT;
        }

        void feed(byte[] d, int len, boolean key) {
            try {
                int i = -1;
                for (int turn = 0; i < 0 && turn < 25 && running() && !failed; turn++) {
                    i = codec.dequeueInputBuffer(20000);
                }
                if (i < 0) {
                    Journal.d("live: the decoder takes nothing more");
                    failed = true;
                    return;
                }
                ByteBuffer b = codec.getInputBuffer(i);
                b.clear();
                if (b.capacity() < len) {
                    Journal.d("live: image of " + len + " bytes, too large");
                    codec.queueInputBuffer(i, 0, 0, 0, 0);
                    failed = true;
                    return;
                }
                b.put(d, 0, len);
                given[fed & 255] = System.nanoTime();
                codec.queueInputBuffer(i, 0, len, fed * FRAME_US, key ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
                fed++;
                if (nudged && stopped()) {
                    failed = true;
                    return;
                }
                if (fed == 45 && drawn == 0) {
                    Journal.d("live: no image out of " + fed);
                    other(Integer.MAX_VALUE);
                }
            } catch (IllegalStateException e) {
                Journal.e("decoder", e);
                broke = true;
                failed = true;
                if (drawn == 0) {
                    other(Integer.MAX_VALUE);
                }
            }
        }

        private void output() {
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int held = -1;
            while (!closing) {
                // with one image in hand, only look whether a newer one is there
                int i = codec.dequeueOutputBuffer(info, held < 0 ? 100000 : 0);
                if (i >= 0 && nudged && info.presentationTimeUs % FRAME_US != 0) {
                    codec.releaseOutputBuffer(i, false); // an empty one shows the same again
                } else if (i >= 0) {
                    if (held >= 0) {
                        codec.releaseOutputBuffer(held, false);
                    }
                    held = i;
                    long number = (info.presentationTimeUs + FRAME_US / 2) / FRAME_US;
                    last = number;
                    delay((int) ((System.nanoTime() - given[(int) (number & 255)]) / 1000000));
                } else if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat f = codec.getOutputFormat();
                    Journal.d("live: " + f);
                    if (f.containsKey("crop-right") && f.containsKey("crop-bottom")) {
                        size(f.getInteger("crop-right") - f.getInteger("crop-left") + 1, f.getInteger("crop-bottom") - f.getInteger("crop-top") + 1);
                    } else {
                        size(f.getInteger(MediaFormat.KEY_WIDTH), f.getInteger(MediaFormat.KEY_HEIGHT));
                    }
                } else if (held >= 0) {
                    codec.releaseOutputBuffer(held, true);
                    held = -1;
                    drawn++;
                    live(true);
                }
            }
        }

        private void delay(int ms) {
            delays[measured % WINDOW] = ms;
            if (++measured % WINDOW > 0 || failed) {
                return;
            }
            int[] sorted = delays.clone();
            Arrays.sort(sorted);
            int middle = sorted[WINDOW / 2];
            long now = SystemClock.elapsedRealtime();
            if (since > 0 && now > since) {
                stats = width + "x" + height + ", " + Math.round(WINDOW * 1000f / (now - since)) + Ui.tr(" images/s, ", " fps, ") + (middle + late)
                        + Ui.tr(" ms dans le téléphone", " ms in the phone");
                if (measured / WINDOW % 5 == 2) {
                    Journal.d("live: " + stats + ", 95% " + sorted[WINDOW * 95 / 100] + ", worst " + sorted[WINDOW - 1] + ", " + codec.getName());
                }
            }
            since = now;
            restart(middle);
            if (!settled && measured > WINDOW) {
                if (middle > SLOW_MS && firstDelay < 0) {
                    other(middle);
                } else if (firstDelay >= 0 && middle >= firstDelay) {
                    name = null; // the first one was better
                    keep();
                    failed = true;
                } else {
                    keep();
                }
            }
        }

        /** When the decoder keeps many images, or many more than it did before. */
        private void restart(int middle) {
            if (middle < best) {
                best = middle;
                restarts = 0;
            }
            stuck = middle > STUCK_MS || middle > 2 * best + SLOW_MS ? stuck + 1 : 0;
            if (stuck == 3 && settled && restarts < RESTARTS) {
                restarts++;
                Journal.d("live: " + middle + " ms in the decoder, " + best + " at best, starts it again");
                failed = true;
            }
        }

        /** Tries the decoder of Android instead of the one of the phone. */
        private void other(int delay) {
            if (firstDelay >= 0 || codec.getName().equals(ANDROID_DECODERS[0]) || codec.getName().equals(ANDROID_DECODERS[1])) {
                keep();
                return;
            }
            Journal.d("live: " + codec.getName() + " needs " + delay + " ms, trying another decoder");
            firstDelay = delay;
            settled = false;
            name = ANDROID_DECODERS[Build.VERSION.SDK_INT >= 29 ? 1 : 0];
            failed = true;
        }

        private void keep() {
            settled = true;
            Ui.options(context).edit().putString(Ui.DECODER, name == null ? "" : name).apply();
        }

        void close() {
            closing = true;
            try {
                out.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            try {
                codec.stop();
            } catch (IllegalStateException e) {
                Journal.d("decoder: " + e);
            } finally {
                codec.release();
            }
        }
    }
}
