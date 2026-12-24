package com.samsungimaging.connectionmanager.app.pullservice.demo.rvf;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.util.Log;
import android.view.SurfaceHolder;
import android.view.View;
import com.samsungimaging.connectionmanager.app.pullservice.controller.DeviceController;
import java.lang.ref.WeakReference;
import java.util.Locale;

/**
 * Draws the live view with less work and in better colours.
 *
 * The original code enlarges every frame to the size of the screen in software, in
 * two copies, on a 16-bit surface. Here the surface has the size of the video and the
 * display hardware enlarges it.
 */
public final class LiveView {
    /** Results of draw(), returned as they are by FFmpegScreen.drawScreen(). */
    private static final int DRAWN = 0, NO_SURFACE = -1;
    /** The original code must draw this frame. */
    private static final int NOT_MINE = 1;

    private static final long STATS_NS = 5000000000L;
    private static final String PREFS = "nxmr";
    private static final String LOW = "stream_low";

    private static volatile LiveShutter screen;
    private static volatile View area;

    // player thread only
    private static final Matrix matrix = new Matrix();
    private static final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private static SurfaceHolder asked;
    private static int askedW, askedH;
    private static long askedAt;
    private static int frames;
    private static long spent, statsAt;

    /** Frames the player gave up to stay on time, counted from its log. */
    static volatile int late;
    private static volatile String stats = "";
    private static volatile String report = "";

    private LiveView() {
    }

    // ------------------------------------------------------------------ for ReflexHud

    /** For each new layout, before its surface exists. */
    static void attach(LiveShutter a) {
        screen = a;
        area = a.rvf_live_shutter;
        a.rvf_surface.getHolder().setFormat(PixelFormat.RGBX_8888);
    }

    static void detach() {
        area = null;
        screen = null;
    }

    /** Frame rate, size and delay, for the long press on the stream tile. */
    static String stats() {
        return stats.length() == 0 ? stats : stats + LiveDelay.text();
    }

    /** The same with everything else that was measured, to be copied. */
    static String report() {
        return report;
    }

    // ----------------------------------------------------------------------- drawing

    /**
     * At the start of FFmpegScreen.drawScreen(), on the player thread. pos and size say
     * where the frame goes in the live view area, in pixels of the screen.
     */
    public static int draw(SurfaceHolder holder, Bitmap frame, int rotation, int[] pos, int[] size) {
        View v = area;
        if (v == null || holder == null || frame == null || pos == null || size == null || size[0] <= 0 || size[1] <= 0) {
            return NOT_MINE;
        }
        int vw = v.getWidth();
        int vh = v.getHeight();
        if (vw <= 0 || vh <= 0) {
            return NOT_MINE;
        }
        long t = System.nanoTime();
        boolean turned = rotation % 180 != 0;
        float fw = turned ? frame.getHeight() : frame.getWidth();
        float fh = turned ? frame.getWidth() : frame.getHeight();
        int[] buffer = bufferFor(fw, fh, vw, vh, size);
        fitSurface(holder, buffer[0], buffer[1], t);

        synchronized (holder) {
            Canvas c = holder.lockCanvas();
            if (c == null) {
                return NO_SURFACE;
            }
            try {
                place(matrix, frame.getWidth(), frame.getHeight(), fw, fh, rotation, pos, size,
                        c.getWidth() / (float) vw, c.getHeight() / (float) vh);
                c.drawColor(Color.BLACK);
                if (frame.hasAlpha()) {
                    frame.setHasAlpha(false);
                }
                c.drawBitmap(frame, matrix, paint);
            } finally {
                holder.unlockCanvasAndPost(c);
            }
        }
        count(frame, buffer, t);
        return DRAWN;
    }

    /**
     * Size of the surface that shows the frame pixel for pixel, never larger than the
     * area. The two directions differ: a 3:2 picture comes squeezed in a 4:3 frame.
     */
    static int[] bufferFor(float fw, float fh, int vw, int vh, int[] size) {
        return new int[] {Math.max(1, Math.round(vw * Math.min(1f, fw / size[0]))),
            Math.max(1, Math.round(vh * Math.min(1f, fh / size[1])))};
    }

    static void place(Matrix m, int bw, int bh, float fw, float fh, int rotation, int[] pos, int[] size, float kx, float ky) {
        m.reset();
        m.postTranslate(-bw / 2f, -bh / 2f);
        m.postRotate(rotation);
        m.postScale(size[0] * kx / fw, size[1] * ky / fh);
        m.postTranslate((pos[0] + size[0] / 2f) * kx, (pos[1] + size[1] / 2f) * ky);
    }

    private static void fitSurface(final SurfaceHolder holder, final int w, final int h, long now) {
        Rect r = holder.getSurfaceFrame();
        if (r.width() == w && r.height() == h) {
            return;
        }
        if (holder == asked && w == askedW && h == askedH && now - askedAt < 1000000000L) {
            return; // on its way
        }
        LiveShutter a = screen;
        if (a == null) {
            return;
        }
        asked = holder;
        askedW = w;
        askedH = h;
        askedAt = now;
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                holder.setFixedSize(w, h);
            }
        });
    }

    private static void count(Bitmap frame, int[] buffer, long start) {
        long now = System.nanoTime();
        frames++;
        spent += now - start;
        if (statsAt == 0 || now - statsAt > 3 * STATS_NS) {
            // first frame, or back from a pause
            statsAt = now;
            frames = 0;
            spent = 0;
            late = 0;
        } else if (now - statsAt > STATS_NS && frames > 0) {
            float fps = frames * 1e9f / (now - statsAt);
            stats = frame.getWidth() + "x" + frame.getHeight() + ", " + Math.round(fps) + " fps";
            report = "live: " + stats + ", draw " + spent / frames / 100000 / 10f + " ms, late " + late + ", "
                    + frame.getConfig() + ", surface " + buffer[0] + "x" + buffer[1] + ", "
                    + Runtime.getRuntime().availableProcessors() + " cores, " + LiveDelay.details();
            Log.i(Journal.TAG, report);
            statsAt = now;
            frames = 0;
            spent = 0;
            late = 0;
        }
    }

    // ------------------------------------------------------------------------ quality

    private static WeakReference<LiveShutter> session = new WeakReference<LiveShutter>(null);
    private static boolean checked;
    private static long waitUntil;
    private static String seen = "";

    /**
     * Regularly, on the main thread. Asks once for the 640x480 stream when the camera
     * starts with the small one, unless the user chose the small one.
     */
    static void quality(LiveShutter a, boolean idle) {
        if (session.get() != a) {
            session = new WeakReference<LiveShutter>(a);
            checked = false;
            waitUntil = 0;
        }
        if (!a.isInitializedCamera) {
            return;
        }
        DeviceController dc = a.getDeviceController();
        String now = String.valueOf(dc.getCurrentStreamQuality()).toLowerCase(Locale.ENGLISH);
        SharedPreferences p = a.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!checked) {
            if (!idle) {
                return;
            }
            checked = true;
            seen = now;
            Log.i(Journal.TAG, "live: quality " + now + " of " + dc.getStreamQualityMenuItems() + ", " + dc.getCurrentStreamUrl());
            if (now.equals("low") && !p.getBoolean(LOW, false) && dc.getStreamQualityMenuItems().contains("high")) {
                waitUntil = System.currentTimeMillis() + 15000;
                a.doAction(18, "high"); // same as choosing it in the list
            }
        } else if (waitUntil != 0) {
            if (now.equals("high") || System.currentTimeMillis() > waitUntil) {
                waitUntil = 0;
                seen = now;
            }
        } else if (!now.equals(seen)) {
            seen = now;
            p.edit().putBoolean(LOW, now.equals("low")).commit();
        }
    }
}
