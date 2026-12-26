package io.github.ahhj93.nxmanualremote;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.SoundEffectConstants;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import io.github.ahhj93.nxmanualremote.cam.Camera;
import io.github.ahhj93.nxmanualremote.cam.Setting;
import io.github.ahhj93.nxmanualremote.cam.State;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Everything over and around the live image: settings, exposure, buttons, messages.
 *
 * On its side, the image fills the screen beside the release button, and the settings lie
 * over it. Upright, there is room under the image for everything.
 */
final class FinderView extends View {
    /** Tiles over the live image, then the blocks of the exposure bar and their frame. */
    private static final int GLASS = 0xA0242428;
    private static final int BLOCK = 0xA0000000;
    private static final int EDGE = 0x96C8C8CD;
    private static final int DENSE = 0xD8141416;
    private static final int WHITE = Ui.WHITE, GREY = Ui.GREY, DIM = Ui.DIM, ORANGE = Ui.ORANGE, RED = Ui.RED;

    private static final int COMMIT_MS = 350;
    private static final int DIAL_CLOSE_MS = 6000;
    private static final int REVIEW_MS = 3000;
    private static final int MESSAGE_MS = 3000;
    /** A second touch at the same place, in percent of the photo, means that it is wanted. */
    private static final int SURE_MS = 6000, NEAR = 12;
    private static final int NO_IMAGE_MS = 2500;
    private static final int STUCK_MS = 15000;

    interface Seen {
        /** poor: there is nothing to focus on. */
        void seen(boolean poor);
    }

    interface Host {
        /**
         * Where the whole image of the stream goes, bars included, and the photo in it. Then
         * all is enlarged, and only what stays in the place of the photo is seen.
         */
        void place(RectF stream, RectF photo, Matrix enlarged, int degrees);

        int[] streamSize();

        boolean live();

        String stats();

        void openPhotos();

        /** Whether the photos on the card can be reached from here. */
        boolean hasCard();

        void openCard();

        /** How much is shown of what is in focus. 0: nothing. */
        int peaking();

        void peaking(int level);

        /** Looks at the live view around a place of this view, which takes a moment. */
        void look(float x, float y, Seen then);

        /** Whether the phone knows where it is, for the photos. */
        Locator.Fix fix();
    }

    private final Host host;
    private final float d;
    private Camera cam;
    private State state;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint photo = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Path path = new Path();
    private final Matrix matrix = new Matrix();
    private final RectF tmp = new RectF();
    private final RectF cell = new RectF();

    FinderView(Context c, Host host) {
        super(c);
        this.host = host;
        d = c.getResources().getDisplayMetrics().density;
        stroke.setStyle(Paint.Style.STROKE);
        text.setTextAlign(Paint.Align.CENTER);
        setHapticFeedbackEnabled(true);
    }

    void camera(Camera c) {
        cam = c;
        state = c.state();
        noImage();
        refresh();
    }

    // ---------------------------------------------------------------------- geometry

    private int w, h;
    private boolean land;
    /** The unit of the drawings: about 1 dp on a phone. */
    private float u = 1;
    /** Place for the image, then the photo in it, without the black bars of the stream. */
    private final Rect img = new Rect();
    private final RectF pic = new RectF();
    private final RectF stream = new RectF();
    private int shutterCol, topBar, bar, ctrlTop;
    /** The camera lets the phone choose at least one of the speed, the aperture, the exposure and the ISO. */
    private boolean exposure;
    private int degrees;

    private final RectF shutter = new RectF(), record = new RectF(), thumb = new RectF(), infoButton = new RectF();
    private final RectF zoomIn = new RectF(), zoomOut = new RectF(), dialRect = new RectF(), reviewRect = new RectF(), fixRect = new RectF();
    /** Leads to the photos on the card, beside the focus mode. */
    private final RectF cardButton = new RectF();
    /** What lies over the image when the phone is on its side: 0 all, 1 no settings, 2 nothing. */
    private int info;

    private int px(float v) {
        return Math.round(v * d);
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    @Override
    protected void onSizeChanged(int nw, int nh, int ow, int oh) {
        w = nw;
        h = nh;
        arrange();
    }

    private void arrange() {
        if (w <= 0 || h <= 0 || state == null) {
            return;
        }
        boolean turned = degrees % 180 != 0;
        land = w > h;
        exposure = false;
        for (int i = 1; i < params.length; i++) {
            exposure |= cam.has(params[i].id);
        }
        icons.clear();
        for (Icon i : everyIcon) {
            i.r.setEmpty();
            if (i.id == null || cam.has(i.id)) {
                icons.add(i);
            }
        }
        if (land) {
            u = Math.min(h / 360f, 1.35f * d);
            shutterCol = Math.min(px(84), w / 7);
            bar = exposure ? Math.round(40 * u) : 0;
            img.set(0, 0, w - shutterCol, h);
            ctrlTop = h;
        } else {
            u = Math.min(w / 360f, 1.35f * d);
            topBar = Math.min(px(36), Math.round(h * 0.055f));
            bar = exposure ? Math.round(52 * u) : 0;
            int ctrl = clamp(Math.round(h * 0.125f), px(72), px(104));
            int ih = turned ? Math.min(w * 4 / 3, h - topBar - ctrl - px(196)) : w * 3 / 4;
            img.set(0, topBar, w, topBar + Math.max(ih, px(80)));
            ctrlTop = h - ctrl;
        }
        placeImage(turned);
        for (Param p : params) {
            p.r.setEmpty();
        }
        cardButton.setEmpty();
        if (land) {
            layoutLand();
        } else {
            layoutPort();
        }
        float side = land ? columns() : 4 * u;
        float bottom = land ? h - bar - 2 * u : img.bottom - 3 * u;
        dialRect.set(img.left + side, bottom - 46 * u, img.right - side, bottom);
        reviewRect.set(0, 0, img.right, land ? h : ctrlTop);
        if (strip != null) {
            strip.place();
        }
        invalidate();
    }

    /** The photo as large as it can be, and the stream around it: its bars fall outside. */
    private void placeImage(boolean turned) {
        int[] size = host.streamSize();
        int[] bars = state.bars();
        float bx = bars[0] * size[0] / 640f;
        float by = bars[1] * size[1] / 480f;
        float sw = turned ? size[1] : size[0];
        float sh = turned ? size[0] : size[1];
        if (turned) {
            float b = bx;
            bx = by;
            by = b;
        }
        float k = Math.min(img.width() / (sw - 2 * bx), img.height() / (sh - 2 * by));
        float pw = (sw - 2 * bx) * k;
        float ph = (sh - 2 * by) * k;
        pic.set(img.exactCenterX() - pw / 2, img.exactCenterY() - ph / 2, img.exactCenterX() + pw / 2, img.exactCenterY() + ph / 2);
        stream.set(pic.left - bx * k, pic.top - by * k, pic.right + bx * k, pic.bottom + by * k);
        enlarge();
    }

    // --------------------------------------------------------------------- magnifier

    private static final float MAX_ZOOM = 5, NEARLY = 1.15f;

    /** By how much the image is enlarged, and the middle of what is seen, in parts of the photo. */
    private float zoom = 1, midX = 0.5f, midY = 0.5f;
    /** The same when the image was last enlarged, to come back there. */
    private float keptX = 0.5f, keptY = 0.5f;
    private final Matrix enlarged = new Matrix();
    private boolean dragTold;

    /** Shows the image with this zoom. */
    private void enlarge() {
        float half = 0.5f / zoom;
        midX = Math.max(half, Math.min(1 - half, midX));
        midY = Math.max(half, Math.min(1 - half, midY));
        enlarged.setTranslate(-pic.left - midX * pic.width(), -pic.top - midY * pic.height());
        enlarged.postScale(zoom, zoom);
        enlarged.postTranslate(pic.centerX(), pic.centerY());
        host.place(stream, pic, enlarged, degrees);
        invalidate();
    }

    /** The place in the photo, from 0 to 1, that is under this point of the screen. */
    private float photoX(float x) {
        return midX + (x - pic.centerX()) / pic.width() / zoom;
    }

    private float photoY(float y) {
        return midY + (y - pic.centerY()) / pic.height() / zoom;
    }

    /** What was under the first point goes under the second one. */
    private void magnify(float to, float fromX, float fromY, float toX, float toY) {
        float x = photoX(fromX);
        float y = photoY(fromY);
        zoom = Math.max(1, Math.min(MAX_ZOOM, to));
        midX = x - (toX - pic.centerX()) / pic.width() / zoom;
        midY = y - (toY - pic.centerY()) / pic.height() / zoom;
        enlarge();
    }

    private void wholeImage() {
        if (zoom != 1) {
            keptX = midX;
            keptY = midY;
            zoom = 1;
            enlarge();
        }
    }

    /** Once, twice, four times, and once again. */
    private void nextZoom() {
        if (zoom >= 4) {
            wholeImage();
            return;
        }
        if (zoom == 1) {
            boolean point = !state.manualFocus() && pointed();
            midX = point ? focusX() : keptX;
            midY = point ? focusY() : keptY;
        }
        zoom = zoom < 2 ? 2 : 4;
        enlarge();
        if (!dragTold) {
            dragTold = true;
            say(Ui.tr("Glisse sur l'image pour la déplacer", "Drag the image to move it"));
        }
    }

    /** Where the camera focuses, in the photo as it is shown. */
    private float focusX() {
        float a = cam.focusX() / 100f;
        float b = cam.focusY() / 100f;
        return degrees == 90 ? 1 - b : degrees == 270 ? b : degrees == 180 ? 1 - a : a;
    }

    private float focusY() {
        float a = cam.focusX() / 100f;
        float b = cam.focusY() / 100f;
        return degrees == 90 ? a : degrees == 270 ? 1 - a : degrees == 180 ? 1 - b : b;
    }

    /** Which part of the photo is seen, in a corner. */
    private void drawMap(Canvas c) {
        float mw = 60 * u;
        float mh = mw * pic.height() / pic.width();
        if (mh > 60 * u) {
            mw *= 60 * u / mh;
            mh = 60 * u;
        }
        float left = land ? Math.max(pic.left, img.left + (showSettings() ? columns() : 0)) + 8 * u : pic.left + 8 * u;
        float bottom = (land && showExposure() ? h - bar : pic.bottom) - 8 * u;
        tmp.set(left, bottom - mh, left + mw, bottom);
        box(c, tmp, DENSE, 0);
        frame(c, tmp, 0xB0FFFFFF, 1.1f * u, 0);
        float half = 0.5f / zoom;
        tmp.set(left + (midX - half) * mw, bottom - mh + (midY - half) * mh, left + (midX + half) * mw, bottom - mh + (midY + half) * mh);
        frame(c, tmp, ORANGE, 1.8f * u, 0);
        tmp.set(left + mw + 5 * u, bottom - 20 * u, left + mw + 45 * u, bottom);
        box(c, tmp, DENSE, 3 * u);
        put(c, Choice.times(zoom), tmp.centerX(), tmp.centerY(), 14 * u, WHITE, 36 * u);
    }

    // The fingers on the image: their middle and how far they are from it.
    private boolean dragged;
    private float handX, handY, handSpan;
    private int hands;

    private void hold(MotionEvent e) {
        int gone = e.getActionMasked() == MotionEvent.ACTION_POINTER_UP ? e.getActionIndex() : -1;
        hands = e.getPointerCount() - (gone < 0 ? 0 : 1);
        handX = 0;
        handY = 0;
        handSpan = 0;
        for (int i = 0; i < e.getPointerCount(); i++) {
            handX += i == gone ? 0 : e.getX(i) / hands;
            handY += i == gone ? 0 : e.getY(i) / hands;
        }
        for (int i = 0; i < e.getPointerCount(); i++) {
            handSpan += i == gone ? 0 : (float) Math.hypot(e.getX(i) - handX, e.getY(i) - handY) / hands;
        }
    }

    private void dragImage(MotionEvent e) {
        if (!dragged) {
            if (zoom == 1 || Math.hypot(e.getX() - downX, e.getY() - downY) < 8 * d) {
                return;
            }
            dragged = true;
            closeAll();
            hold(e);
            return;
        }
        float x = handX;
        float y = handY;
        float span = handSpan;
        hold(e);
        magnify(hands > 1 && span > 4 * d ? zoom * handSpan / span : zoom, x, y, handX, handY);
    }

    /** Width of a column of settings over the image, with its margins. */
    private float columns() {
        return 60 * u;
    }

    private boolean showSettings() {
        return !land || info == 0;
    }

    private boolean showExposure() {
        return !land || info < 2;
    }

    private static void square(RectF r, float cx, float cy, float size) {
        r.set(cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2);
    }

    private void top(float y) {
        if (cam.has(Setting.MODE)) {
            params[0].r.set(8 * u, y, 46 * u, y + 28 * u);
        } else {
            params[0].r.set(2 * u, y, 2 * u, y + 28 * u); // only the line of what stands beside it
        }
        if (host.hasCard()) {
            float right = img.right - 47 * u;
            cardButton.set(right - 82 * u, y, right, y + 28 * u);
        }
    }

    /** The exposure bar: speed, aperture, scale and ISO, between x and x + width. */
    private void layoutBar(float x, float width, float top, float bottom) {
        float gap = 4 * u;
        float[] weight = {118, 80, 188, 118};
        float sum = 0;
        for (int i = 0; i < weight.length; i++) {
            weight[i] = cam.has(params[i + 1].id) ? weight[i] : 0;
            sum += weight[i];
        }
        float unit = sum == 0 ? 0 : Math.min((width + gap) / sum, 1.6f * u);
        x += (width + gap - unit * sum) / 2;
        for (int i = 0; i < weight.length; i++) {
            if (weight[i] > 0) {
                params[i + 1].r.set(x, top, x + weight[i] * unit - gap, bottom);
                x += weight[i] * unit;
            }
        }
    }

    private void layoutLand() {
        // settings: two columns over the sides of the image
        float cw = 48 * u;
        float margin = 6 * u;
        float top = 41 * u;
        int half = Math.max(6, (icons.size() + 1) / 2);
        float step = Math.min((h - bar - 2 * u - top) / half, 56 * u);
        for (int i = 0; i < icons.size(); i++) {
            if (!showSettings()) {
                icons.get(i).r.setEmpty();
                continue;
            }
            float x = i < half ? margin : img.right - margin - cw;
            float y = top + i % half * step;
            icons.get(i).r.set(x, y, x + cw, y + step - 5 * u);
        }
        // exposure: the mode at the top, the rest at the bottom
        if (showExposure()) {
            top(6 * u);
            layoutBar(6 * u, img.right - 12 * u, h - bar + 2 * u, h - 4 * u);
        }
        // beside the image: photos, information, release button, movie
        float gap = px(3);
        float cx = img.right + shutterCol / 2f;
        float big = Math.min(px(72), shutterCol - 2 * gap);
        square(shutter, cx, h / 2f, big);
        float free = (h - big) / 2;
        float small = Math.min(px(52), free * 0.4f);
        square(thumb, cx, free * 0.28f, small);
        float iy = free * 0.72f;
        float ih = Math.min(px(30), free / 4);
        infoButton.set(cx - big / 3, iy - ih / 2, cx + big / 3, iy + ih / 2);
        square(record, cx, h - free / 2, small);
        if (zooms()) {
            float x = columns() + 4 * u;
            float zy = (top + h - bar) / 2;
            zoomIn.set(x, zy - 50 * u, x + 44 * u, zy - 2 * u);
            zoomOut.set(x, zy + 2 * u, x + 44 * u, zy + 50 * u);
        } else {
            zoomIn.setEmpty();
            zoomOut.setEmpty();
        }
    }

    private void layoutPort() {
        float gap = px(3);
        float my = (topBar - 28 * u) / 2f;
        top(my);
        layoutBar(4 * u, w - 8 * u, img.bottom + 4 * u, img.bottom + bar);

        float top = img.bottom + bar + gap;
        int n = icons.size();
        int cols = ctrlTop - top < px(180) ? Math.max(6, (n + 1) / 2) : Math.max(4, (n + 2) / 3);
        int rows = (n + cols - 1) / cols;
        float unit = Math.min((ctrlTop - top) / rows, 76 * u);
        float y0 = top + (ctrlTop - top - unit * rows) / 2f;
        float cw = (w - 2f * gap) / cols;
        float half = gap / 2f + 0.5f * u;
        for (int i = 0; i < n; i++) {
            float x = gap + i % cols * cw;
            float y = y0 + i / cols * unit;
            icons.get(i).r.set(x + half, y + half, x + cw - half, y + unit - half);
        }
        int ch = h - ctrlTop;
        float cy = ctrlTop + ch / 2f;
        square(shutter, w / 2f, cy, Math.min(px(76), ch - px(10)));
        float small = Math.min(px(54), ch - px(16));
        square(thumb, w * 0.17f, cy, small);
        square(record, w * 0.83f, cy, small);
        infoButton.setEmpty();
        if (zooms()) {
            float y = pic.top + 8 * u;
            zoomOut.set(img.exactCenterX() - 48 * u, y, img.exactCenterX() - 2 * u, y + 40 * u);
            zoomIn.set(img.exactCenterX() + 2 * u, y, img.exactCenterX() + 48 * u, y + 40 * u);
        } else {
            zoomIn.setEmpty();
            zoomOut.setEmpty();
        }
    }

    private boolean zooms() {
        return cam.zooms();
    }

    /** Whether a finger can choose where to focus. */
    private boolean pointed() {
        return cam.can("touchAF") || cam.can("touchAFPoint");
    }

    // ------------------------------------------------------------------------- state

    private static final class Param {
        final Setting id;
        final RectF r = new RectF();

        Param(Setting id) {
            this.id = id;
        }
    }

    private static final class Icon {
        /** null for what the app does itself. */
        final Setting id;
        /** Then its option. */
        final String option;
        final String label;
        final RectF r = new RectF();

        Icon(Setting id, String label) {
            this.id = id;
            this.option = "";
            this.label = label;
        }

        Icon(String option, String label) {
            this.id = null;
            this.option = option;
            this.label = label;
        }
    }

    private final Param[] params = {new Param(Setting.MODE), new Param(Setting.SHUTTER), new Param(Setting.APERTURE),
        new Param(Setting.EV), new Param(Setting.ISO)};

    /** Upright: three rows. On its side: the first half on the left, the others on the right. */
    private final List<Icon> icons = new ArrayList<Icon>();
    private final Icon[] everyIcon = {
        new Icon(Setting.AREA, Ui.tr("Zone AF", "AF area")),
        new Icon(Setting.TOUCH, Ui.tr("AF tactile", "Touch AF")),
        new Icon(Ui.PEAKING, "Peaking"),
        new Icon(Ui.MAGNIFIER, Ui.tr("Loupe", "Magnify")),
        new Icon(Setting.DRIVE, Ui.tr("Acquisition", "Drive")),
        new Icon(Setting.METERING, Ui.tr("Mesure", "Metering")),
        new Icon(Setting.QUALITY, Ui.tr("Qualité", "Quality")),
        new Icon(Setting.SIZE, Ui.tr("Taille", "Size")),
        new Icon(Setting.WB, Ui.tr("Bal. blancs", "White bal.")),
        new Icon(Setting.FLASH, "Flash"),
        new Icon(Setting.MOVIE, Ui.tr("Vidéo", "Movie")),
        new Icon(Setting.STREAM, Ui.tr("Flux", "Stream")),
        new Icon(Setting.STORAGE, Ui.tr("Stockage", "Storage")),
        new Icon(Ui.REVIEW, Ui.tr("Aperçu", "Review")),
    };

    private int[] bars = {0, 0};
    private boolean zoomed;
    private Camera.Focus lastFocus = Camera.Focus.NONE;
    private long focusShownUntil;
    private long noImageSince;

    private void noImage() {
        noImageSince = SystemClock.elapsedRealtime();
        postInvalidateDelayed(NO_IMAGE_MS + 50);
        postInvalidateDelayed(STUCK_MS + 50);
    }

    /** The camera, the live view or an option changed. */
    void refresh() {
        if (cam == null) {
            return;
        }
        char side = state.rotation();
        int turn = side == 'L' ? 270 : side == 'R' ? 90 : side == 'U' ? 180 : 0;
        int[] b = state.bars();
        if (turn != degrees || b[0] != bars[0] || b[1] != bars[1] || zooms() != zoomed) {
            if (turn != degrees) {
                zoom = 1;
                keptX = 0.5f;
                keptY = 0.5f;
            }
            degrees = turn;
            bars = b;
            zoomed = zooms();
            arrange();
        }
        Camera.Focus f = cam.focus();
        if (f != lastFocus) {
            if (f == Camera.Focus.GOOD) {
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            }
            lastFocus = f;
            focusShownUntil = SystemClock.elapsedRealtime() + 2000;
            postInvalidateDelayed(2050);
        }
        if (cam.phase() != Camera.Phase.READY) {
            closeDial();
        }
        if (strip != null && !(usable(strip.icon) && available(strip.icon))) {
            strip = null;
        }
        if (host.live()) {
            noImageSince = 0;
        } else if (noImageSince == 0) {
            noImage();
        }
        syncDial();
        removeCallbacks(second);
        if (cam.phase() == Camera.Phase.RECORDING) {
            postDelayed(second, 250);
        }
        invalidate();
    }

    /** The size of the images of the stream is known, or changed. */
    void resized() {
        arrange();
    }

    private final Runnable second = new Runnable() {
        @Override
        public void run() {
            invalidate();
            postDelayed(this, 250);
        }
    };

    private boolean idle() {
        return cam != null && cam.phase() == Camera.Phase.READY;
    }

    private boolean editable(Setting s) {
        return idle() && state.available(s);
    }

    /** Taking a photo is short: nothing is greyed for it. */
    private boolean calm() {
        Camera.Phase p = cam.phase();
        return p == Camera.Phase.READY || p == Camera.Phase.FOCUSING || p == Camera.Phase.FOCUSED || p == Camera.Phase.SHOOTING;
    }

    /** What helps to focus also works during a movie: the camera has nothing to do with it. */
    private boolean usable(Icon i) {
        return idle() || cam.phase() == Camera.Phase.RECORDING && (i.option.equals(Ui.PEAKING) || i.option.equals(Ui.MAGNIFIER));
    }

    private boolean available(Icon i) {
        return i.id == null || state.available(i.id);
    }

    /** The back key: closes what is open. False when nothing was. */
    boolean back() {
        if (review != null) {
            closeReview();
        } else if (strip != null) {
            strip = null;
            invalidate();
        } else if (dialId != null) {
            closeDial();
        } else if (zoom > 1) {
            wholeImage();
        } else {
            return false;
        }
        return true;
    }

    // ------------------------------------------------------------------------ labels

    static String apertureLabel(String v) {
        String s = v.trim();
        if (s.length() == 0) {
            return "F––";
        }
        if (s.startsWith("f") || s.startsWith("F")) {
            s = s.substring(1).trim();
            if (s.startsWith("/")) {
                s = s.substring(1).trim();
            }
        }
        return "F" + s;
    }

    static String label(Setting id, String v) {
        String s = v == null ? "" : v.trim();
        switch (id) {
            case MODE: return s.length() == 0 ? "–" : s.toUpperCase(Locale.ENGLISH);
            case APERTURE: return apertureLabel(s);
            case ISO: return s.length() == 0 ? "––" : s.toUpperCase(Locale.ENGLISH).replace("ISO", "").trim();
            case SHUTTER: return s.length() == 0 ? "––" : s.matches("[0-9.]+") ? s + "\"" : s;
            default: return s.length() == 0 ? "––" : s;
        }
    }

    /** "+0.3", "-1", "+1 1/3", "2/3EV"... NaN when it is not a number. */
    static float parseEv(String v) {
        String s = v.toUpperCase(Locale.ENGLISH).replace("EV", "").replace('(', ' ').replace(')', ' ')
                .replace(',', '.').replace('−', '-').trim();
        if (s.length() == 0) {
            return Float.NaN;
        }
        float sign = s.charAt(0) == '-' ? -1f : 1f;
        if (s.charAt(0) == '-' || s.charAt(0) == '+' || s.charAt(0) == '±') {
            s = s.substring(1).trim();
        }
        try {
            float sum = 0f;
            for (String part : s.split("\\s+")) {
                int slash = part.indexOf('/');
                if (slash > 0) {
                    sum += Float.parseFloat(part.substring(0, slash)) / Float.parseFloat(part.substring(slash + 1));
                } else {
                    sum += Float.parseFloat(part);
                }
            }
            return Float.isInfinite(sum) ? Float.NaN : sign * sum;
        } catch (NumberFormatException e) {
            return Float.NaN;
        }
    }

    private static String time(int seconds) {
        return seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
    }

    // ---------------------------------------------------------------------- messages

    private String message = "";
    /** Where and when a touch only warned that there is nothing to focus on. */
    private int warnedX, warnedY, looks;
    private long warnedAt;
    private final Runnable forget = new Runnable() {
        @Override
        public void run() {
            message = "";
            invalidate();
        }
    };

    void say(String s) {
        message = s;
        removeCallbacks(forget);
        postDelayed(forget, MESSAGE_MS);
        invalidate();
    }

    void failed(Camera.Problem p) {
        switch (p) {
            case FOCUS:
                say(Ui.tr("Mise au point impossible", "Could not focus"));
                break;
            case SHOT:
                say(Ui.tr("L'appareil n'a pas pris la photo", "The camera did not take the photo"));
                break;
            case MOVIE:
                say(Ui.tr("L'appareil a refusé la vidéo", "The camera refused the movie"));
                break;
            case RAW_NOT_SENT:
                if (!rawTold && Ui.on(getContext(), Ui.REVIEW)) {
                    rawTold = true;
                    noPhoto(true);
                }
                break;
            case NO_PHOTO:
                noPhoto(false);
                break;
            case NO_ANSWER:
                say(Ui.tr("L'appareil ne répond pas", "The camera does not answer"));
                break;
            default:
                say(Ui.tr("L'appareil a refusé ce réglage", "The camera refused this setting"));
                break;
        }
        syncDial();
    }

    // ------------------------------------------------------------------------ review

    /** The photo just taken. It leaves the release button free, so that shooting can go on. */
    private Link.Review review;
    private boolean reviewHeld, reviewDown, rawReason, rawTold;
    private Bitmap last;
    private final Runnable endReview = new Runnable() {
        @Override
        public void run() {
            if (!reviewHeld && !reviewDown) {
                closeReview();
            }
        }
    };
    private final Runnable holdReview = new Runnable() {
        @Override
        public void run() {
            if (review != null && reviewDown) {
                reviewDown = false;
                reviewHeld = true;
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                invalidate();
            }
        }
    };

    void photo(Link.Review r) {
        if (r.bitmap != null) {
            last = small(r.bitmap);
        }
        if (Ui.on(getContext(), Ui.REVIEW)) {
            open(r, REVIEW_MS);
        } else {
            invalidate();
        }
    }

    void thumbnail(Bitmap b) {
        last = b;
        invalidate();
    }

    private void noPhoto(boolean raw) {
        rawReason = raw;
        open(new Link.Review(), 8000);
    }

    private void open(Link.Review r, int ms) {
        review = r;
        reviewHeld = false;
        reviewDown = false;
        removeCallbacks(endReview);
        postDelayed(endReview, ms);
        invalidate();
    }

    private void closeReview() {
        review = null;
        reviewDown = false;
        removeCallbacks(holdReview);
        removeCallbacks(endReview);
        invalidate();
    }

    private static Bitmap small(Bitmap b) {
        int side = Math.min(b.getWidth(), b.getHeight());
        Matrix m = new Matrix();
        float k = Math.min(1f, 200f / side);
        m.setScale(k, k);
        return Bitmap.createBitmap(b, (b.getWidth() - side) / 2, (b.getHeight() - side) / 2, side, side, m, true);
    }

    /** "RAW + JPEG", as this camera writes it, or null. */
    private String rawAndJpeg() {
        for (String v : state.values(Setting.QUALITY)) {
            if (v.toUpperCase(Locale.ENGLISH).startsWith("RAW") && v.contains("+")) {
                return v;
            }
        }
        return null;
    }

    private void line(Canvas c, String s, Typeface face, int color, float size, float y) {
        text.setColor(color);
        textFit(s, face, size * u, reviewRect.width() * 0.94f);
        centred(c, s, reviewRect.centerX(), y);
    }

    private void drawNoPhoto(Canvas c) {
        float y = reviewRect.centerY();
        line(c, Ui.tr("Aperçu impossible", "No preview"), Ui.BOLD, WHITE, 20f, y - 64f * u);
        line(c, rawReason ? Ui.tr("L'appareil photo n'envoie pas les fichiers RAW au téléphone", "The camera does not send RAW files to the phone")
                : Ui.tr("La photo est sur la carte, mais elle n'est pas arrivée", "The photo is on the card, but it did not arrive"),
                Ui.REGULAR, GREY, 15f, y - 34f * u);
        fixRect.setEmpty();
        if (rawReason && rawAndJpeg() != null) {
            float half = Math.min(130f * u, reviewRect.width() * 0.46f);
            fixRect.set(reviewRect.centerX() - half, y - 12f * u, reviewRect.centerX() + half, y + 36f * u);
            box(c, fixRect, ORANGE, 6f * u);
            line(c, Ui.tr("Passer en RAW + JPEG", "Switch to RAW + JPEG"), Ui.BOLD, Ui.BLACK, 16f, fixRect.centerY());
        }
        line(c, Ui.tr("Appuie pour fermer", "Tap to close"), Ui.REGULAR, GREY, 13f, y + 62f * u);
    }

    /** What the photo says, or else the settings, but nothing that is not sure. */
    private String exposureOf(Link.Review r) {
        String shutter = r.shutter.length() > 0 ? r.shutter : setting(Setting.SHUTTER);
        String aperture = r.aperture.length() > 0 ? r.aperture : setting(Setting.APERTURE);
        String iso = r.iso.length() > 0 ? r.iso : setting(Setting.ISO);
        String s = (shutter.length() > 0 ? label(Setting.SHUTTER, shutter) + "   " : "")
                + (aperture.length() > 0 ? apertureLabel(aperture) + "   " : "")
                + (iso.length() > 0 ? "ISO " + label(Setting.ISO, iso) : "");
        return s.length() == 0 ? r.name : s.trim();
    }

    private String setting(Setting s) {
        return exposure && state.known(s) ? state.current(s) : "";
    }

    private void drawReview(Canvas c) {
        RectF r = reviewRect;
        fill.setColor(Ui.BLACK);
        c.drawRect(r, fill);
        if (review.bitmap == null) {
            drawNoPhoto(c);
            return;
        }
        float bw = review.bitmap.getWidth();
        float bh = review.bitmap.getHeight();
        float line = 34f * u;
        float k = Math.min(r.width() / bw, (land ? r.height() : r.height() - line) / bh);
        float cy = land ? r.centerY() : r.centerY() - line / 2f;
        matrix.setScale(k, k);
        matrix.postTranslate(r.centerX() - bw * k / 2f, cy - bh * k / 2f);
        c.drawBitmap(review.bitmap, matrix, photo);

        // settings of the photo: over it on its side, below it upright
        float bottom = land ? r.bottom : Math.min(r.bottom, cy + bh * k / 2f + line);
        fill.setColor(0x99000000);
        c.drawRect(r.left, bottom - line, r.right, bottom, fill);
        String s = exposureOf(review);
        s += review.small ? "   " + Ui.tr("copie réduite", "small copy") : "";
        s += review.place ? "   GPS" : "";
        s += review.notSaved != null ? "   " + Ui.tr("pas enregistrée", "not saved") : review.saved != null ? "   " + Ui.tr("enregistrée", "saved") : "";
        text.setColor(review.notSaved != null ? ORANGE : WHITE);
        textFit(s, Ui.BOLD, 17f * u, r.width() * 0.9f);
        centred(c, s, r.centerX(), bottom - line / 2f);
        if (reviewHeld) {
            line(c, Ui.tr("Appuie pour fermer", "Tap to close"), Ui.REGULAR, ORANGE, 13f, r.top + 18f * u);
        }
    }

    // ----------------------------------------------------------------------- drawing

    private float textFit(String s, Typeface face, float size, float maxWidth) {
        text.setTypeface(face);
        text.setTextSize(size);
        float width = text.measureText(s);
        if (width > maxWidth && width > 0) {
            size = size * maxWidth / width;
            text.setTextSize(size);
        }
        return size;
    }

    /** Text centred on (cx, cy), the same way whatever its letters are. */
    private void centred(Canvas c, String s, float cx, float cy) {
        c.drawText(s, cx, cy - (text.ascent() + text.descent()) / 2f, text);
    }

    private void put(Canvas c, String s, float cx, float cy, float size, int color, float maxWidth) {
        text.setColor(color);
        textFit(s, Ui.BOLD, size, maxWidth);
        centred(c, s, cx, cy);
    }

    private void box(Canvas c, RectF r, int color, float radius) {
        fill.setColor(color);
        c.drawRoundRect(r, radius, radius, fill);
    }

    private void frame(Canvas c, RectF r, int color, float width, float radius) {
        stroke.setColor(color);
        stroke.setStrokeWidth(width);
        c.drawRoundRect(r, radius, radius, stroke);
    }

    /** Points to the right, turned by deg clockwise. */
    private void triangle(Canvas c, float cx, float cy, float size, float deg, int color) {
        path.reset();
        path.moveTo(cx + size * 0.6f, cy);
        path.lineTo(cx - size * 0.4f, cy - size * 0.6f);
        path.lineTo(cx - size * 0.4f, cy + size * 0.6f);
        path.close();
        c.save();
        c.rotate(deg, cx, cy);
        fill.setColor(color);
        c.drawPath(path, fill);
        c.restore();
    }

    @Override
    protected void onDraw(Canvas c) {
        if (cam == null || w == 0) {
            return;
        }
        // everything around the photo is black: the bars of the stream are under it
        fill.setColor(Ui.BLACK);
        c.drawRect(0, 0, w, pic.top, fill);
        c.drawRect(0, pic.bottom, w, h, fill);
        c.drawRect(0, pic.top, pic.left, pic.bottom, fill);
        c.drawRect(pic.right, pic.top, w, pic.bottom, fill);

        c.save();
        c.clipRect(pic);
        drawImageMarks(c);
        c.restore();
        if (zoom > 1) {
            drawMap(c);
        }
        if (land && strip != null) {
            fill.setColor(0x50000000);
            c.drawRect(img, fill);
        }
        if (showExposure()) {
            drawTop(c);
            if (!land || strip == null) {
                drawBar(c);
            }
        } else if (cam.phase() == Camera.Phase.RECORDING) {
            drawRecording(c, 8 * u, 20 * u);
        }
        for (Icon i : icons) {
            if (!i.r.isEmpty()) {
                drawIcon(c, i);
            }
        }
        drawButtons(c);
        if (dialId != null) {
            drawDial(c);
        }
        if (strip != null) {
            strip.draw(c);
        }
        drawMessages(c);
        if (review != null) {
            drawReview(c);
        }
    }

    // ----------------------------------------------------------------- on the image

    /** Thirds and focus frame. */
    private void drawImageMarks(Canvas c) {
        if (Ui.on(getContext(), Ui.GRID) && zoom == 1) {
            stroke.setColor(0x70FFFFFF);
            stroke.setStrokeWidth(Math.max(1f, 0.7f * u));
            for (int i = 1; i < 3; i++) {
                float x = pic.left + pic.width() * i / 3f;
                float y = pic.top + pic.height() * i / 3f;
                c.drawLine(x, pic.top, x, pic.bottom, stroke);
                c.drawLine(pic.left, y, pic.right, y, stroke);
            }
        }
        if (state.manualFocus() || !host.live()) {
            return;
        }
        Camera.Focus f = cam.focus();
        boolean multi = !pointed() || state.current(Setting.AREA).toUpperCase(Locale.ENGLISH).startsWith("MULTI");
        boolean recent = SystemClock.elapsedRealtime() < focusShownUntil || cam.phase() == Camera.Phase.FOCUSED;
        int color = f == Camera.Focus.BUSY ? ORANGE : f == Camera.Focus.GOOD && recent ? Ui.GREEN : f == Camera.Focus.BAD && recent ? RED : 0xB0FFFFFF;
        float hw = 24 * u;
        float hh = 18 * u;
        float cx, cy;
        if (multi) {
            if (color == 0xB0FFFFFF) {
                return;
            }
            cx = pic.centerX();
            cy = pic.centerY();
            hw = pic.width() * 0.3f;
            hh = pic.height() * 0.3f;
        } else {
            if (degrees % 180 != 0) {
                float t = hw;
                hw = hh;
                hh = t;
            }
            cx = Math.max(pic.left + hw, Math.min(pic.right - hw, pic.left + focusX() * pic.width()));
            cy = Math.max(pic.top + hh, Math.min(pic.bottom - hh, pic.top + focusY() * pic.height()));
        }
        tmp.set(cx - hw, cy - hh, cx + hw, cy + hh);
        enlarged.mapRect(tmp);
        cx = tmp.centerX();
        cy = tmp.centerY();
        hw = tmp.width() / 2;
        hh = tmp.height() / 2;
        // a dark line under it keeps it visible on a bright image
        for (int pass = 0; pass < 2; pass++) {
            stroke.setColor(pass == 0 ? 0x80000000 : color);
            stroke.setStrokeWidth((pass == 0 ? 3.4f : 1.8f) * u);
            float s = Math.min(Math.min(hw, hh) * 0.55f, 16 * u);
            for (int i = 0; i < 4; i++) {
                float sx = i % 2 == 0 ? -1 : 1;
                float sy = i < 2 ? -1 : 1;
                path.rewind();
                path.moveTo(cx + sx * hw, cy + sy * (hh - s));
                path.lineTo(cx + sx * hw, cy + sy * hh);
                path.lineTo(cx + sx * (hw - s), cy + sy * hh);
                c.drawPath(path, stroke);
            }
        }
    }

    private void drawMessages(Canvas c) {
        String s = message;
        if (cam.phase() == Camera.Phase.COUNTDOWN) {
            tmp.set(img.exactCenterX() - 52 * u, pic.centerY() - 52 * u, img.exactCenterX() + 52 * u, pic.centerY() + 52 * u);
            box(c, tmp, DENSE, 52 * u);
            frame(c, tmp, ORANGE, 3 * u, 52 * u);
            put(c, String.valueOf(cam.countdown()), img.exactCenterX(), pic.centerY(), 60 * u, WHITE, 90 * u);
            s = Ui.tr("Appuie sur le déclencheur pour annuler", "Press the release button to cancel");
        } else if (s.length() == 0 && noImageSince > 0 && SystemClock.elapsedRealtime() - noImageSince > NO_IMAGE_MS && review == null
                && (idle() || cam.phase() == Camera.Phase.RECORDING)) {
            s = SystemClock.elapsedRealtime() - noImageSince > STUCK_MS ? Ui.tr("Pas d'image : relance le Wi-Fi de l'appareil", "No image: start the Wi-Fi of the camera again")
                    : Ui.tr("En attente de l'image…", "Waiting for the image…");
        }
        if (s.length() == 0) {
            return;
        }
        textFit(s, Ui.REGULAR, 15 * u, img.width() - (land ? 2 * columns() + 30 * u : 40 * u));
        float half = text.measureText(s) / 2 + 12 * u;
        float cy = land ? 56 * u : pic.top + 24 * u;
        tmp.set(img.exactCenterX() - half, cy - 15 * u, img.exactCenterX() + half, cy + 15 * u);
        box(c, tmp, DENSE, 15 * u);
        text.setColor(WHITE);
        centred(c, s, img.exactCenterX(), cy);
    }

    // ---------------------------------------------------------------------- exposure

    private int color(Param p) {
        // a value that the camera sets itself is greyed, but must stay readable over the image
        return dialId == p.id || pressed == p ? ORANGE : calm() && state.available(p.id) ? WHITE : land ? 0xFFC0C0C6 : GREY;
    }

    /** Mode, photos left or movie time, focus. */
    private void drawTop(Canvas c) {
        RectF m = params[0].r;
        float cy = m.centerY();
        int glass = land ? GLASS : Ui.TILE;
        float left = m.right + 6 * u;
        if (!m.isEmpty()) {
            int color = color(params[0]);
            box(c, m, glass, 3 * u);
            frame(c, m, color, 1.4f * u, 3 * u);
            put(c, label(Setting.MODE, cam.value(Setting.MODE)), m.centerX(), cy, 19 * u, color, m.width() - 6 * u);
        }
        if (cam.phase() == Camera.Phase.RECORDING) {
            drawRecording(c, left, cy);
        } else if (state.shots() >= 0) {
            String n = "[" + state.shots() + "]";
            text.setTypeface(Ui.REGULAR);
            text.setTextSize(15 * u);
            tmp.set(left, m.top + 2 * u, left + 16 * u + text.measureText(n), m.bottom - 2 * u);
            box(c, tmp, glass, 3 * u);
            text.setColor(WHITE);
            centred(c, n, tmp.centerX(), cy);
            left = tmp.right + 6 * u;
        }
        if (host.fix() != Locator.Fix.OFF && cam.phase() != Camera.Phase.RECORDING) {
            // grey: it does not know yet where it is
            tmp.set(left, m.top + 2 * u, left + 40 * u, m.bottom - 2 * u);
            box(c, tmp, glass, 3 * u);
            put(c, "GPS", tmp.centerX(), cy, 14 * u, host.fix() == Locator.Fix.KNOWN ? WHITE : DIM, 34 * u);
        }
        float right = img.right - 6 * u;
        tmp.set(right - 34 * u, m.top + 2 * u, right, m.bottom - 2 * u);
        box(c, tmp, glass, 3 * u);
        put(c, state.manualFocus() ? "MF" : "AF", tmp.centerX(), cy, 15 * u, state.manualFocus() ? ORANGE : WHITE, 30 * u);
        if (!cardButton.isEmpty() && cam.phase() != Camera.Phase.RECORDING) {
            RectF b = cardButton;
            int color = !calm() ? DIM : touched == b ? ORANGE : WHITE;
            box(c, b, touched == b ? Ui.PRESSED : glass, 3 * u);
            frame(c, b, touched == b ? ORANGE : land ? EDGE : Ui.LINE, 1.2f * u, 3 * u);
            Glyph.draw(c, Glyph.CARD, "", b.left + 15 * u, cy, 19 * u, color);
            put(c, "Photos", b.left + 53 * u, cy, 14 * u, color, 52 * u);
        }
    }

    private void drawRecording(Canvas c, float left, float cy) {
        String s = time(cam.recorded()) + (state.movieSeconds() > 0 ? " / " + time(state.movieSeconds()) : "");
        text.setTypeface(Ui.BOLD);
        text.setTextSize(16 * u);
        tmp.set(left, cy - 13 * u, left + 34 * u + text.measureText(s), cy + 13 * u);
        box(c, tmp, DENSE, 3 * u);
        if (SystemClock.elapsedRealtime() / 500 % 2 == 0) {
            fill.setColor(RED);
            c.drawCircle(left + 13 * u, cy, 5.5f * u, fill);
        }
        text.setColor(WHITE);
        centred(c, s, tmp.centerX() + 9 * u, cy);
    }

    /** The camera chooses it and does not say what. */
    private boolean secret(Setting s) {
        return (s == Setting.SHUTTER || s == Setting.APERTURE || s == Setting.ISO) && !state.available(s) && !state.known(s)
                && cam.value(Setting.MODE).length() > 0;
    }

    private void drawBar(Canvas c) {
        for (int i = 1; i < params.length; i++) {
            Param p = params[i];
            RectF r = p.r;
            if (r.isEmpty()) {
                continue;
            }
            boolean sel = dialId == p.id || pressed == p;
            int color = color(p);
            box(c, r, land ? BLOCK : Ui.TILE, 4 * u);
            frame(c, r, sel ? ORANGE : land ? EDGE : Ui.LINE, (sel ? 2f : 1.1f) * u, 4 * u);
            if (p.id == Setting.EV) {
                // in M the scale is the exposure level indicator, so it stays bright
                drawScale(c, r, !sel && cam.value(Setting.MODE).equalsIgnoreCase("M") ? WHITE : color);
            } else if (p.id == Setting.ISO) {
                drawIso(c, r, color);
            } else {
                boolean secret = secret(p.id);
                put(c, secret ? "AUTO" : label(p.id, cam.value(p.id)), r.centerX(), r.centerY(), (secret ? 17 : 23) * u, color, r.width() - 10 * u);
            }
        }
    }

    private void drawIso(Canvas c, RectF r, int color) {
        float left = r.left + 6 * u;
        tmp.set(left, r.centerY() - 6.5f * u, left + 23 * u, r.centerY() + 6.5f * u);
        box(c, tmp, color, 2 * u);
        put(c, "ISO", tmp.centerX(), tmp.centerY(), 11 * u, Ui.BLACK, 21 * u);
        boolean secret = secret(Setting.ISO);
        put(c, secret ? "AUTO" : label(Setting.ISO, cam.value(Setting.ISO)), (tmp.right + r.right) / 2f, r.centerY(), (secret ? 17 : 23) * u, color,
                r.right - tmp.right - 8 * u);
    }

    /** "-3..2..1..0..1..2..3+" and the marker underneath. */
    private void drawScale(Canvas c, RectF r, int color) {
        boolean mark = calm() && state.available(Setting.EV);
        float left = r.left + 5 * u;
        float right = r.right - (mark ? 24 : 5) * u;
        float mid = (left + right) / 2f;
        float unit = Math.min((right - left) / 7.2f, 30 * u);
        float cy = r.centerY();
        float y = cy - 6 * u;
        text.setTypeface(Ui.BOLD);
        for (int i = -9; i <= 9; i++) {
            float x = mid + unit * i / 3f;
            if (i == 0) {
                triangle(c, x, y, 9 * u, 90f, color);
            } else if (i % 3 == 0) {
                put(c, String.valueOf(Math.abs(i / 3)), x, y, 14 * u, color, unit * 0.7f);
            } else {
                fill.setColor(color);
                c.drawRect(x - 0.8f * u, y + 3 * u, x + 0.8f * u, y + 4.6f * u, fill);
            }
        }
        put(c, "−", mid - unit * 3.42f, y - 3 * u, 10 * u, color, unit);
        put(c, "+", mid + unit * 3.42f, y - 3 * u, 10 * u, color, unit);
        if (mark) {
            drawCompensation(c, r.right - 14 * u, y, 6 * u, color);
        }
        float v = parseEv(cam.value(Setting.EV));
        if (Float.isNaN(v)) {
            return;
        }
        if (Math.abs(v) > 3.05f) {
            // off the scale: arrow at the end
            triangle(c, mid + unit * (v > 0 ? 3.2f : -3.2f), cy + 9 * u, 9 * u, v > 0 ? 0f : 180f, ORANGE);
        } else {
            float x = mid + unit * v;
            tmp.set(x - 1.8f * u, cy + 4 * u, x + 1.8f * u, Math.min(cy + 14 * u, r.bottom - 2.5f * u));
            box(c, tmp, ORANGE, 0.8f * u);
        }
    }

    /** The +/- symbol of exposure compensation. */
    private void drawCompensation(Canvas c, float cx, float cy, float k, int color) {
        tmp.set(cx - k, cy - k, cx + k, cy + k);
        box(c, tmp, color, k * 0.2f);
        stroke.setColor(Ui.BLACK);
        stroke.setStrokeWidth(k * 0.17f);
        c.drawLine(cx - k * 0.75f, cy + k * 0.75f, cx + k * 0.75f, cy - k * 0.75f, stroke);
        c.drawLine(cx - k * 0.72f, cy - k * 0.38f, cx - k * 0.08f, cy - k * 0.38f, stroke);
        c.drawLine(cx - k * 0.4f, cy - k * 0.7f, cx - k * 0.4f, cy - k * 0.06f, stroke);
        c.drawLine(cx + k * 0.1f, cy + k * 0.45f, cx + k * 0.7f, cy + k * 0.45f, stroke);
    }

    // ------------------------------------------------------------- tiles and buttons

    /** A drawing, or one or two lines of text. */
    private void drawChoice(Canvas c, Choice v, float cx, float cy, float width, int color) {
        if (v.icon != Glyph.NONE) {
            Glyph.draw(c, v.icon, v.tag, cx, cy, Math.min(25 * u, width), color);
            return;
        }
        int cut = v.text.indexOf('\n');
        if (cut < 0) {
            put(c, v.text, cx, cy, 15 * u, color, width - 6 * u);
        } else {
            put(c, v.text.substring(0, cut), cx, cy - 7 * u, 13 * u, color, width - 6 * u);
            put(c, v.text.substring(cut + 1), cx, cy + 7 * u, 13 * u, color, width - 6 * u);
        }
    }

    private void drawIcon(Canvas c, Icon i) {
        boolean off = i.option.equals(Ui.PEAKING) ? host.peaking() == 0 : i.option.equals(Ui.REVIEW) && !Ui.on(getContext(), Ui.REVIEW);
        Choice v = i.option.equals(Ui.PEAKING) ? Choice.icon(off ? Glyph.PEAKING_OFF : Glyph.PEAKING, i.label)
                : i.option.equals(Ui.MAGNIFIER) ? Choice.magnifier(zoom)
                : i.option.equals(Ui.REVIEW) ? Choice.icon(off ? Glyph.PHOTO_OFF : Glyph.PHOTO, i.label) : Choice.of(i.id, cam.value(i.id));
        boolean on = (calm() || usable(i)) && available(i);
        boolean open = strip != null && strip.icon == i || i.option.equals(Ui.MAGNIFIER) && zoom > 1;
        boolean label = !land && i.r.height() >= 46 * u && i.r.width() >= 44 * u;
        box(c, i.r, touched == i ? Ui.PRESSED : land ? GLASS : Ui.TILE, 4 * u);
        drawChoice(c, v, i.r.centerX(), i.r.centerY() - (label ? 7 * u : 0), i.r.width(), open ? ORANGE : !on || off ? DIM : WHITE);
        if (label) {
            text.setColor(on ? GREY : DIM);
            textFit(i.label, Ui.REGULAR, 11f * u, i.r.width() * 0.94f);
            c.drawText(i.label, i.r.centerX(), i.r.bottom - 6 * u, text);
        }
        if (open) {
            tmp.set(i.r);
            tmp.inset(u, u);
            frame(c, tmp, ORANGE, 2.2f * u, 4 * u);
        }
    }

    private void ring(Canvas c, RectF r, int color) {
        stroke.setColor(color);
        stroke.setStrokeWidth(3f * d);
        c.drawCircle(r.centerX(), r.centerY(), r.width() / 2f - 2f * d, stroke);
    }

    private void drawButtons(Canvas c) {
        Camera.Phase p = cam.phase();
        boolean recording = p == Camera.Phase.RECORDING;
        boolean down = touched == shutter;
        float in = shutter.width() / 2f - (down ? 9f : 7f) * d;
        if (recording) {
            // the release button ends the movie
            ring(c, shutter, down ? ORANGE : WHITE);
            square(tmp, shutter.centerX(), shutter.centerY(), in * 1.04f);
            box(c, tmp, RED, 3 * d);
        } else {
            boolean on = p != Camera.Phase.SHOOTING;
            ring(c, shutter, !on ? DIM : down || p != Camera.Phase.READY ? ORANGE : WHITE);
            fill.setColor(!on ? 0xFF3A3A3F : down || p == Camera.Phase.BURST ? ORANGE : 0xFFE9E9EC);
            c.drawCircle(shutter.centerX(), shutter.centerY(), in, fill);
        }
        if (cam.can("StartRecord") && !recording) {
            ring(c, record, !calm() ? DIM : touched == record ? ORANGE : WHITE);
            fill.setColor(calm() ? RED : 0xFF5A2A28);
            c.drawCircle(record.centerX(), record.centerY(), (record.width() / 2f - 7f * d) * 0.72f, fill);
        }
        tmp.set(thumb);
        if (last != null) {
            c.drawBitmap(last, null, tmp, photo);
        } else {
            box(c, tmp, Ui.TILE, 3 * u);
            Glyph.draw(c, Glyph.PHOTO, "", tmp.centerX(), tmp.centerY(), tmp.width() * 0.55f, GREY);
        }
        frame(c, tmp, touched == thumb ? ORANGE : Ui.LINE, 1.2f * u, last != null ? 0 : 3 * u);
        if (land) {
            box(c, infoButton, touched == infoButton ? Ui.PRESSED : Ui.TILE, 4 * u);
            frame(c, infoButton, Ui.LINE, u, 4 * u);
            put(c, "INFO", infoButton.centerX(), infoButton.centerY(), 12 * u, info == 0 ? WHITE : ORANGE, infoButton.width() - 4 * u);
        }
        if (!zoomIn.isEmpty()) {
            for (RectF z : new RectF[] {zoomIn, zoomOut}) {
                box(c, z, touched == z ? Ui.PRESSED : DENSE, 4 * u);
                frame(c, z, touched == z ? ORANGE : EDGE, u, 4 * u);
                put(c, z == zoomIn ? "T" : "W", z.centerX(), z.centerY(), 18 * u, WHITE, z.width());
            }
        }
    }

    // -------------------------------------------------------------------------- dial

    private Setting dialId;
    private List<String> dialItems = Collections.emptyList();
    private float dialPos;
    private int dialTick, dialTarget;
    private boolean dialDrag, dialMoved, dialPending;
    private float downX, downY, lastX;
    private VelocityTracker tracker;
    private ValueAnimator anim;
    private final Runnable commit = new Runnable() {
        @Override
        public void run() {
            commitDial();
        }
    };
    private final Runnable autoClose = new Runnable() {
        @Override
        public void run() {
            closeDial();
        }
    };

    /** An odd number of values fits exactly between the arrows, so none is cut in half. */
    private float spacing() {
        float free = dialRect.width() - 2 * arrow();
        int n = (int) (free / (56 * u));
        n = n % 2 == 0 ? n - 1 : n;
        return free / Math.max(3, n);
    }

    private float arrow() {
        return 32 * u;
    }

    /** The values move under a frame that stays in the middle. */
    private void drawDial(Canvas c) {
        RectF r = dialRect;
        box(c, r, land ? 0xB4000000 : 0xD20C0C0E, 5 * u);
        float cx = r.centerX();
        float cy = r.centerY();
        float sp = spacing();
        float left = r.left + arrow();
        float right = r.right - arrow();
        int n = dialItems.size();
        int near = Math.round(dialPos);
        c.save();
        c.clipRect(left, r.top, right, r.bottom);
        for (int i = 0; i < n; i++) {
            float x = cx + (i - dialPos) * sp;
            if (x < left - sp || x > right + sp) {
                continue;
            }
            float dist = Math.min(1f, Math.abs(i - dialPos));
            String s = label(dialId, dialItems.get(i));
            text.setColor(i == near ? ORANGE : WHITE);
            textFit(s, i == near ? Ui.BOLD : Ui.REGULAR, (21f - 5f * dist) * u, sp - 8 * u);
            centred(c, s, x, cy);
        }
        c.restore();
        tmp.set(cx - sp / 2f + u, r.top + 5 * u, cx + sp / 2f - u, r.bottom - 5 * u);
        frame(c, tmp, ORANGE, 1.8f * u, 4 * u);
        frame(c, r, EDGE, 1.1f * u, 5 * u);
        triangle(c, r.left + arrow() / 2f, cy, 12 * u, 180f, near > 0 ? ORANGE : DIM);
        triangle(c, r.right - arrow() / 2f, cy, 12 * u, 0f, near < n - 1 ? ORANGE : DIM);
    }

    private void openDial(Setting id) {
        closeDial();
        List<String> values = state.values(id);
        if (values.isEmpty()) {
            return;
        }
        dialId = id;
        dialItems = values;
        dialPos = Math.max(0, values.indexOf(cam.value(id)));
        dialTick = Math.round(dialPos);
        keepDial();
        invalidate();
    }

    private void closeDial() {
        if (dialId == null) {
            return;
        }
        stopAnim();
        removeCallbacks(autoClose);
        commitDial();
        dialDrag = false;
        dialId = null;
        invalidate();
    }

    private void keepDial() {
        removeCallbacks(autoClose);
        postDelayed(autoClose, DIAL_CLOSE_MS);
    }

    /** Follow the camera: a value it refused or corrected snaps back here. */
    private void syncDial() {
        if (dialId == null || dialDrag || dialPending || anim != null) {
            return;
        }
        if (!editable(dialId)) {
            closeDial();
            return;
        }
        dialItems = state.values(dialId);
        int i = Math.max(0, dialItems.indexOf(cam.value(dialId)));
        if (i != dialPos) {
            dialPos = i;
            dialTick = i;
            invalidate();
        }
    }

    private void setDialPos(float p) {
        dialPos = Math.max(0f, Math.min(dialItems.size() - 1, p));
        int t = Math.round(dialPos);
        if (t != dialTick) {
            dialTick = t;
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        }
        invalidate();
    }

    private void stopAnim() {
        if (anim != null) {
            ValueAnimator old = anim;
            anim = null;
            old.cancel();
        }
    }

    private void settle(int target) {
        stopAnim();
        target = clamp(target, 0, dialItems.size() - 1);
        dialPending = true;
        dialTarget = target;
        final ValueAnimator va = ValueAnimator.ofFloat(dialPos, target);
        va.setDuration(clamp(Math.round(120 + 40 * Math.abs(target - dialPos)), 120, 420));
        va.setInterpolator(new DecelerateInterpolator());
        va.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator v) {
                if (anim == va) {
                    setDialPos(((Float) v.getAnimatedValue()).floatValue());
                }
            }
        });
        final int end = target;
        va.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator x) {
                if (anim == va) {
                    anim = null;
                    setDialPos(end);
                    removeCallbacks(commit);
                    postDelayed(commit, COMMIT_MS);
                }
            }
        });
        anim = va;
        va.start();
    }

    private void commitDial() {
        removeCallbacks(commit);
        if (dialId == null || !dialPending || dialItems.isEmpty()) {
            return;
        }
        dialPending = false;
        String v = dialItems.get(clamp(dialTarget, 0, dialItems.size() - 1));
        if (idle() && !v.equals(cam.value(dialId))) {
            cam.set(dialId, v);
        }
    }

    // ------------------------------------------------------------------------- strip

    private Strip strip;

    /** The values of a tile, over the bottom of the screen. */
    private final class Strip {
        final Icon icon;
        final List<String> values;
        final List<Choice> choices = new ArrayList<Choice>();
        final RectF r = new RectF();
        private int cols = 1;
        private float cw, ch;
        private int down = -1;

        Strip(Icon icon) {
            this.icon = icon;
            values = icon.id == null ? Arrays.asList("0", "1", "2", "3") : state.values(icon.id);
            for (String v : values) {
                choices.add(icon.id == null ? Choice.peaking(Integer.parseInt(v)) : Choice.of(icon.id, v));
            }
            place();
        }

        private String value() {
            return icon.id == null ? String.valueOf(host.peaking()) : cam.value(icon.id);
        }

        private void choose(String v) {
            if (icon.id == null) {
                host.peaking(Integer.parseInt(v));
                return;
            }
            if (!v.equals(value())) {
                cam.set(icon.id, v);
            }
            if (icon.id == Setting.STREAM) {
                Ui.options(getContext()).edit().putString("stream", v).apply();
            }
        }

        void place() {
            float left = land ? columns() : 4 * u;
            float right = land ? img.right - columns() : w - 4 * u;
            int n = Math.max(1, choices.size());
            int fit = Math.max(1, (int) ((right - left - 8 * u) / (54 * u)));
            int rows = (n + fit - 1) / fit;
            cols = (n + rows - 1) / rows;
            cw = Math.min(78 * u, (right - left - 8 * u) / cols);
            ch = 48 * u;
            float bottom = h - 4 * u;
            r.set(left, bottom - 34 * u - rows * ch, right, bottom);
        }

        private void cell(int i, RectF out) {
            float x = r.centerX() - cols * cw / 2f + i % cols * cw;
            float y = r.top + 30 * u + i / cols * ch;
            out.set(x + 2 * u, y + 2 * u, x + cw - 2 * u, y + ch - 2 * u);
        }

        private int at(float x, float y) {
            for (int i = 0; i < choices.size(); i++) {
                cell(i, cell);
                cell.inset(-2 * u, -2 * u);
                if (cell.contains(x, y)) {
                    return i;
                }
            }
            return -1;
        }

        void draw(Canvas c) {
            box(c, r, land ? 0xEE121214 : 0xFF121214, 5 * u);
            frame(c, r, EDGE, 1.1f * u, 5 * u);
            int chosen = values.indexOf(value());
            float y = r.top + 16 * u;
            text.setTextAlign(Paint.Align.LEFT);
            text.setColor(GREY);
            textFit(icon.label, Ui.REGULAR, 14 * u, r.width() * 0.4f);
            centred(c, icon.label, r.left + 12 * u, y);
            float x = r.left + 22 * u + text.measureText(icon.label);
            if (chosen >= 0) {
                text.setColor(WHITE);
                String name = choices.get(chosen).name;
                textFit(name, Ui.BOLD, 15 * u, r.right - 44 * u - x);
                centred(c, name, x, y);
            }
            text.setTextAlign(Paint.Align.CENTER);
            stroke.setColor(GREY);
            stroke.setStrokeWidth(1.8f * u);
            float k = 5 * u;
            float cx = r.right - 18 * u;
            c.drawLine(cx - k, y - k, cx + k, y + k, stroke);
            c.drawLine(cx - k, y + k, cx + k, y - k, stroke);

            for (int i = 0; i < choices.size(); i++) {
                cell(i, cell);
                boolean on = i == chosen;
                box(c, cell, on || i == down ? Ui.PRESSED : 0xFF26262A, 4 * u);
                if (on) {
                    frame(c, cell, ORANGE, 2.2f * u, 4 * u);
                }
                drawChoice(c, choices.get(i), cell.centerX(), cell.centerY(), cell.width(), WHITE);
            }
        }

        void touch(int action, float x, float y) {
            if (action == MotionEvent.ACTION_DOWN) {
                down = at(x, y);
                if (x > r.right - 44 * u && y < r.top + 32 * u) {
                    strip = null;
                }
            } else if (action == MotionEvent.ACTION_UP) {
                int i = down;
                down = -1;
                if (i >= 0 && i == at(x, y) && usable(icon)) {
                    playSoundEffect(SoundEffectConstants.CLICK);
                    choose(values.get(i));
                    strip = null;
                }
            } else if (action == MotionEvent.ACTION_CANCEL) {
                down = -1;
            }
            invalidate();
        }
    }

    // ------------------------------------------------------------------------- touch

    /** The button, the tile or the area under the finger. */
    private Object touched;
    private Param pressed;
    private boolean longDone;
    private static final Object STRIP = new Object(), DIAL = new Object(), REVIEW = new Object(), IMAGE = new Object();
    private final Runnable longPress = new Runnable() {
        @Override
        public void run() {
            if (touched instanceof Icon && ((Icon) touched).id == Setting.STREAM) {
                longDone = true;
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                String s = host.stats();
                say(s.length() == 0 ? Ui.tr("Pas encore de mesure", "No figures yet") : s);
            }
        }
    };

    private boolean near(RectF r, float x, float y, float more) {
        return !r.isEmpty() && x >= r.left - more && x < r.right + more && y >= r.top - more && y < r.bottom + more;
    }

    /** What is there, from the top to the bottom. */
    private Object at(float x, float y) {
        if (review != null && reviewRect.contains(x, y)) {
            return REVIEW;
        }
        if (strip != null && strip.r.contains(x, y)) {
            return STRIP;
        }
        if (dialId != null && dialRect.contains(x, y)) {
            return DIAL;
        }
        for (RectF b : new RectF[] {shutter, record, thumb, cardButton, infoButton, zoomIn, zoomOut}) {
            if (near(b, x, y, b == shutter || b == record || b == thumb || b == cardButton ? 6 * d : 2 * d)) {
                return b;
            }
        }
        for (Icon i : icons) {
            if (near(i.r, x, y, 2 * u)) {
                return i;
            }
        }
        for (Param p : params) {
            if ((!land || strip == null) && near(p.r, x, y, p.id == Setting.MODE ? 7 * u : 2 * u)) {
                return p;
            }
        }
        return pic.contains(x, y) ? IMAGE : null;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (cam == null) {
            return false;
        }
        float x = e.getX();
        float y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                down(e, x, y);
                break;
            case MotionEvent.ACTION_MOVE:
                if (touched == DIAL && dialDrag) {
                    drag(e, x);
                } else if (touched == IMAGE) {
                    dragImage(e);
                }
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_POINTER_UP:
                if (touched == IMAGE) {
                    dragged = true;
                    hold(e);
                }
                break;
            case MotionEvent.ACTION_UP:
                up(e, x, y, true);
                break;
            case MotionEvent.ACTION_CANCEL:
                up(e, x, y, false);
                break;
            default:
                break;
        }
        invalidate();
        return true;
    }

    private void down(MotionEvent e, float x, float y) {
        touched = at(x, y);
        longDone = false;
        dragged = false;
        downX = x;
        downY = y;
        if (review != null && touched != REVIEW) {
            closeReview();
        }
        if (touched == REVIEW) {
            reviewDown = true;
            postDelayed(holdReview, ViewConfiguration.getLongPressTimeout());
        } else if (touched == STRIP) {
            strip.touch(MotionEvent.ACTION_DOWN, x, y);
        } else if (touched == DIAL) {
            keepDial();
            stopAnim();
            removeCallbacks(commit);
            dialDrag = true;
            dialMoved = false;
            lastX = x;
            tracker = VelocityTracker.obtain();
            tracker.addMovement(e);
        } else if (touched == shutter) {
            press();
        } else if (touched == zoomIn || touched == zoomOut) {
            cam.zoom(touched == zoomIn, true);
        } else if (touched instanceof Param) {
            pressed = editable(((Param) touched).id) ? (Param) touched : null;
        } else if (touched instanceof Icon) {
            postDelayed(longPress, ViewConfiguration.getLongPressTimeout());
        }
    }

    private void drag(MotionEvent e, float x) {
        tracker.addMovement(e);
        if (!dialMoved && Math.abs(x - downX) > 8f * d) {
            dialMoved = true;
            lastX = x;
        }
        if (dialMoved) {
            setDialPos(dialPos - (x - lastX) / spacing());
            lastX = x;
        }
    }

    private void up(MotionEvent e, float x, float y, boolean done) {
        Object t = touched;
        boolean same = done && t != null && at(x, y) == t;
        touched = null;
        pressed = null;
        removeCallbacks(longPress);
        if (t == REVIEW) {
            removeCallbacks(holdReview);
            if (reviewDown && done) {
                boolean fix = review != null && review.bitmap == null && fixRect.contains(x, y);
                closeReview();
                if (fix && rawAndJpeg() != null) {
                    cam.set(Setting.QUALITY, rawAndJpeg());
                }
            }
            reviewDown = false;
        } else if (t == STRIP) {
            if (strip != null) {
                strip.touch(done ? MotionEvent.ACTION_UP : MotionEvent.ACTION_CANCEL, x, y);
            }
        } else if (t == DIAL) {
            endDrag(e, x, done);
        } else if (t == shutter) {
            letGo(done && near(shutter, x, y, 40 * d));
        } else if (t == zoomIn || t == zoomOut) {
            cam.zoom(t == zoomIn, false);
        } else if (t == IMAGE && dragged) {
            if (zoom < NEARLY) {
                wholeImage();
            }
        } else if (longDone || !same) {
            return;
        } else if (t == record) {
            closeAll();
            if (idle()) {
                playSoundEffect(SoundEffectConstants.CLICK);
                cam.movie();
            }
        } else if (t == thumb) {
            if (idle()) {
                host.openPhotos();
            }
        } else if (t == cardButton) {
            if (idle()) {
                playSoundEffect(SoundEffectConstants.CLICK);
                closeAll();
                host.openCard();
            }
        } else if (t == infoButton) {
            closeAll();
            info = (info + 1) % 3;
            arrange();
        } else if (t instanceof Icon) {
            touchIcon((Icon) t);
        } else if (t instanceof Param) {
            Param p = (Param) t;
            strip = null;
            if (dialId == p.id) {
                closeDial();
            } else {
                closeDial();
                if (editable(p.id)) {
                    playSoundEffect(SoundEffectConstants.CLICK);
                    openDial(p.id);
                }
            }
        } else if (t == IMAGE) {
            if (strip != null || dialId != null) {
                closeAll(); // a tap elsewhere only closes what is open
            } else {
                touchImage(x, y);
            }
        }
    }

    private void closeAll() {
        strip = null;
        closeDial();
    }

    private void endDrag(MotionEvent e, float x, boolean done) {
        if (!dialDrag) {
            return;
        }
        dialDrag = false;
        keepDial();
        int now = Math.round(dialPos);
        if (!done) {
            settle(now);
        } else if (dialMoved) {
            tracker.addMovement(e);
            tracker.computeCurrentVelocity(1000);
            settle(Math.round(dialPos - tracker.getXVelocity() * 0.12f / spacing()));
        } else if (x < dialRect.left + arrow()) {
            settle(now - 1);
        } else if (x > dialRect.right - arrow()) {
            settle(now + 1);
        } else {
            settle(Math.round(dialPos + (x - dialRect.centerX()) / spacing()));
        }
        tracker.recycle();
        tracker = null;
    }

    private void touchIcon(Icon i) {
        boolean was = strip != null && strip.icon == i;
        closeAll();
        if (!usable(i)) {
            return;
        }
        playSoundEffect(SoundEffectConstants.CLICK);
        if (i.option.equals(Ui.REVIEW)) {
            boolean on = !Ui.on(getContext(), Ui.REVIEW);
            Ui.turn(getContext(), Ui.REVIEW, on);
            say(on ? Ui.tr("Aperçu après la photo : activé", "Photo review: on") : Ui.tr("Aperçu après la photo : désactivé", "Photo review: off"));
        } else if (i.option.equals(Ui.MAGNIFIER)) {
            nextZoom();
        } else if (!was && available(i)) {
            strip = new Strip(i);
        } else if (!was && i.id == Setting.FLASH && state.noFlash()) {
            say(Ui.tr("Pas de flash sur l'appareil photo", "No flash on the camera"));
        } else if (!was) {
            say(i.label + " : " + Ui.tr("pas disponible maintenant", "not available now"));
        }
    }

    private void touchImage(float x, float y) {
        float a = photoX(x);
        float b = photoY(y);
        // back to the image as the camera sees it
        float fx = degrees == 90 ? b : degrees == 270 ? 1 - b : degrees == 180 ? 1 - a : a;
        float fy = degrees == 90 ? 1 - a : degrees == 270 ? a : degrees == 180 ? 1 - b : b;
        int px = clamp((int) (fx * 100), 0, 99);
        int py = clamp((int) (fy * 100), 0, 99);
        if (!idle()) {
            return;
        }
        if (state.manualFocus()) {
            // the lens is turned by hand: a closer look is what helps
            if (zoom > 1) {
                wholeImage();
            } else {
                magnify(2, x, y, x, y);
            }
            return;
        }
        if (!pointed()) {
            say(Ui.tr("Cet appareil choisit lui-même où faire la mise au point", "This camera chooses where to focus by itself"));
            return;
        }
        String option = cam.value(Setting.TOUCH).toUpperCase(Locale.ENGLISH);
        if (option.equals("OFF")) {
            say(Ui.tr("L'AF tactile est désactivé", "Touch AF is off"));
        } else if (option.contains("SHOT")) {
            cam.focusPoint(px, py);
            press();
            letGo(true);
        } else {
            focus(px, py, x, y, degrees == 0);
        }
    }

    /**
     * An NX3000 sometimes closes the link while it focuses, the more so the longer it takes.
     * Where there is nothing to see it searches for long, and in vain. So the first touch
     * there only warns.
     */
    private void focus(final int px, final int py, float x, float y, boolean upright) {
        final Camera on = cam;
        boolean again = SystemClock.elapsedRealtime() - warnedAt < SURE_MS && Math.abs(px - warnedX) < NEAR && Math.abs(py - warnedY) < NEAR;
        if (warnedAt > 0) {
            warnedAt = 0;
            message = "";
        }
        final int look = ++looks;
        if (again || !upright || cam.value(Setting.TOUCH).toUpperCase(Locale.ENGLISH).replace(" ", "").equals("AFPOINT")) {
            on.focusAt(px, py);
            return;
        }
        host.look(x, y, new Seen() {
            @Override
            public void seen(boolean poor) {
                if (look != looks || on != cam) {
                    return; // another place was touched since
                }
                if (poor) {
                    warnedAt = SystemClock.elapsedRealtime();
                    on.focusPoint(px, py); // shows where
                    warnedX = px;
                    warnedY = py;
                    say(Ui.tr("Trop sombre ou trop uni ici. Retouche pour essayer quand même.", "Too dark or too plain here. Touch again to try anyway."));
                } else {
                    on.focusAt(px, py);
                }
            }
        });
    }

    // ---------------------------------------------------------------- release button

    /** Also for the volume keys. */
    void press() {
        if (cam == null) {
            return;
        }
        closeReview();
        closeAll();
        if (cam.phase() == Camera.Phase.RECORDING) {
            cam.movie();
            return;
        }
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        wholeImage(); // as it will be in the photo
        cam.wantPhotos(Ui.on(getContext(), Ui.REVIEW) || Link.keeps(cam));
        cam.press();
        refresh();
    }

    void letGo(boolean shoot) {
        if (cam != null) {
            cam.release(shoot);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(second);
        removeCallbacks(commit);
        removeCallbacks(autoClose);
        removeCallbacks(forget);
        removeCallbacks(holdReview);
        removeCallbacks(endReview);
        removeCallbacks(longPress);
        stopAnim();
        super.onDetachedFromWindow();
    }
}
