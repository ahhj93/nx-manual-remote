package com.samsungimaging.connectionmanager.app.pullservice.demo.rvf;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.RelativeLayout;
import android.widget.TextView;
import android.widget.Toast;
import com.samsungimaging.connectionmanager.app.pullservice.controller.DeviceController;
import com.samsungimaging.connectionmanager.app.pullservice.demo.rvf.dialog.CustomDialogWheelMenu;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Locale;

/**
 * DSLR style manual-exposure screen for the Remote Viewfinder.
 *
 * It sits on top of the original activity: the camera protocol, shutter, AF and
 * recording logic are untouched. The original buttons are moved in here and the
 * exposure wheels are replaced by one touch dial.
 */
public final class ReflexHud extends ViewGroup implements View.OnClickListener {

    // ids understood by LiveShutter.doAction()
    static final int TV = 21, AV = 22, EV = 23, ISO = 24, MODE = 32, QUALITY = 33;

    static final int BLACK = 0xFF000000;
    static final int TILE = 0xFF1B1B1E;
    static final int LINE = 0xFF4C4C52;
    static final int FAINT = 0xFF26262A;
    static final int WHITE = 0xFFF4F4F4;
    static final int GREY = 0xFF9C9CA3;
    static final int DIM = 0xFF62626A;
    static final int ORANGE = 0xFFF08A1D;
    static final int RED = 0xFFE5322D;

    static final Typeface BOLD = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    static final Typeface REGULAR = Typeface.create("sans-serif-condensed", Typeface.NORMAL);

    private static final int TICK_MS = 300;
    private static final int COMMIT_MS = 350;
    private static final int DIAL_CLOSE_MS = 6000;

    /** Real content size once measured: [0] portrait w,h  [1] landscape w,h. */
    private static final int[][] sActual = new int[2][];

    // ------------------------------------------------------------------ geometry

    static final class Geo {
        final int type, w, h;
        final boolean land;
        final Rect img = new Rect();
        int bar, cell, shutterCol, strip, panelTop, ctrlTop;

        Geo(int type, int w, int h, float d) {
            this.type = type;
            this.w = w;
            this.h = h;
            this.land = type >= 3;
            if (land) {
                bar = clamp(Math.round(h * 0.155f), dp(d, 44), dp(d, 68));
                shutterCol = Math.min(dp(d, 84), w / 7);
                cell = clamp(Math.round((w - (h - bar) * 1.5f - shutterCol) / 2f), dp(d, 54), dp(d, 84));
                cell = Math.min(cell, w / 9);
                img.set(cell, 0, w - cell - shutterCol, h - bar);
            } else {
                strip = Math.min(dp(d, 36), Math.round(h * 0.055f));
                int ctrl = clamp(Math.round(h * 0.125f), dp(d, 72), dp(d, 104));
                int imgH = type == 1 ? w * 3 / 4 : Math.min(w * 4 / 3, h - strip - ctrl - dp(d, 196));
                imgH = Math.max(imgH, dp(d, 80));
                img.set(0, strip, w, strip + imgH);
                panelTop = img.bottom;
                ctrlTop = h - ctrl;
            }
        }
    }

    static int dp(float d, int v) {
        return Math.round(d * v);
    }

    static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    // -------------------------------------------------------- hooks from LiveShutter

    /** Set when the interface failed: the original screen is used until the app restarts. */
    private static boolean disabled;

    static boolean supported(LiveShutter a) {
        if (disabled) {
            return false;
        }
        DeviceController dc = a.getDeviceController();
        return dc != null && RVFFunctionManager.isSupportedSmartPanel(dc.getVersionPrefix(), dc.getVersion());
    }

    private static int[] sizeFor(LiveShutter a, boolean land) {
        int[] s = sActual[land ? 1 : 0];
        if (s != null) {
            return s;
        }
        int lng = Math.max(a.surfaceViewWidth, a.surfaceViewHeight);
        int sht = Math.min(a.surfaceViewWidth, a.surfaceViewHeight);
        return land ? new int[] {lng, sht} : new int[] {sht, lng};
    }

    /** End of screenConfigChange(): fit the live image in the area left free by the interface. */
    public static void adjust(LiveShutter a) {
        if (!supported(a)) {
            return;
        }
        float d = a.getResources().getDisplayMetrics().density;
        for (int i = 0; i < 4; i++) {
            int[] size = a.screenSize[i];
            int[] pos = a.screenPositoin[i];
            if (size == null || pos == null || size[0] <= 0 || size[1] <= 0) {
                continue;
            }
            int[] s = sizeFor(a, i >= 2);
            if (s[0] <= 0 || s[1] <= 0) {
                continue;
            }
            Geo g = new Geo(i + 1, s[0], s[1], d);
            float ratio = size[0] / (float) size[1];
            int bw = g.img.width();
            int bh = g.img.height();
            int iw = bw;
            int ih = Math.round(bw / ratio);
            if (ih > bh) {
                ih = bh;
                iw = Math.min(bw, Math.round(bh * ratio));
            }
            size[0] = Math.max(1, iw);
            size[1] = Math.max(1, ih);
            pos[0] = (bw - iw) / 2;
            pos[1] = (bh - ih) / 2;
        }
    }

    /** End of initLayout(): put the interface over the freshly inflated layout. */
    public static void attach(LiveShutter a) {
        try {
            attachTo(a);
        } catch (RuntimeException e) {
            fail(a, "attach", e);
        }
    }

    /**
     * A problem in the interface must not cut the connection with the camera:
     * go back to the original screen and keep streaming.
     */
    private static void fail(final LiveShutter a, String where, Throwable e) {
        Log.e(Journal.TAG, "interface failed in " + where, e);
        if (disabled) {
            return;
        }
        disabled = true;
        LiveView.detach();
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                if (!a.isFinishing()) {
                    a.hudReload();
                    a.hudCheck();
                }
            }
        });
    }

    private static void attachTo(LiveShutter a) {
        if (!supported(a) || a.rvf_live_shutter == null) {
            return;
        }
        if (!(a.rvf_live_shutter.getParent() instanceof RelativeLayout)) {
            return;
        }
        RelativeLayout root = (RelativeLayout) a.rvf_live_shutter.getParent();
        ReflexHud hud = null;
        for (int i = 0; i < root.getChildCount(); i++) {
            if (root.getChildAt(i) instanceof ReflexHud) {
                hud = (ReflexHud) root.getChildAt(i);
            }
        }
        if (hud == null) {
            hud = new ReflexHud(a);
            hud.takeOver(root);
            Review.attach(a);
            Log.i(Journal.TAG, "interface attached, type " + hud.g.type + ", " + hud.g.w + "x" + hud.g.h
                    + ", image " + hud.g.img.width() + "x" + hud.g.img.height());
        }
        // A rotation with a list open makes the original code re-open its own panel.
        if (a.mSmartPanelVisibility == View.VISIBLE) {
            a.hudPanel(View.GONE);
            if (a.mShotStateEx != 7) {
                a.hudOsd(View.VISIBLE);
            }
        }
        hud.refresh();
    }

    /** End of CustomDialogListMenu.onCreate(): same colours for the pick lists. */
    public static void styleDialog(Dialog dialog, ListView list) {
        try {
            Resources r = dialog.getContext().getResources();
            float d = r.getDisplayMetrics().density;
            dialog.getWindow().setBackgroundDrawable(new Tile(d, 0xF2141416, LINE, false));
            View title = dialog.findViewById(android.R.id.title);
            if (title instanceof TextView) {
                ((TextView) title).setTextColor(WHITE);
                ((TextView) title).setTypeface(BOLD);
            }
            int id = r.getIdentifier("titleDivider", "id", "android");
            View divider = id == 0 ? null : dialog.findViewById(id);
            if (divider != null) {
                divider.setBackgroundColor(ORANGE);
            }
            list.setSelector(new ColorDrawable(0x55F08A1D));
        } catch (RuntimeException e) {
            // cosmetic only
        }
    }

    // ------------------------------------------------------------------ instance

    private static final class Param {
        final int id;
        final RectF r = new RectF();

        Param(int id) {
            this.id = id;
        }
    }

    private static final class Icon {
        final ImageButton view;
        final String label;
        final Rect r = new Rect();

        Icon(ImageButton view, String label) {
            this.view = view;
            this.label = label;
        }
    }

    private final LiveShutter a;
    private final float d;
    private final boolean fr;
    private Geo g;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint photo = new Paint();
    private final Path path = new Path();
    private final RectF tmp = new RectF();
    private final Rect bounds = new Rect();

    private final Param[] params = {new Param(MODE), new Param(TV), new Param(AV), new Param(EV), new Param(ISO)};
    private final RectF shotsRect = new RectF();
    private Icon[] icons;

    private View shutter, recStop, camcorder, gallery, zoom, recTitle, recTime, afCancel, progress;

    private String mode = "", tv = "", av = "", ev = "", iso = "", shots = "", focus = "", movie = "";
    private boolean recording;
    private String signature = "";

    // dial
    private int dialId;
    private ArrayList<String> dialItems = new ArrayList<String>();
    private float dialPos;
    private int dialTick, dialTarget;
    private boolean dialDrag, dialMoved, dialPending;
    private float downX, lastX;
    private long dialHoldUntil;
    private final RectF dialRect = new RectF();
    private VelocityTracker tracker;
    private ValueAnimator anim;
    private Param pressed;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            try {
                refresh();
            } catch (ConcurrentModificationException e) {
                // the lists are refilled by the network thread, the next tick will do
                Log.w(Journal.TAG, "refresh", e);
            } catch (RuntimeException e) {
                fail(a, "refresh", e);
                return;
            }
            postDelayed(this, TICK_MS);
        }
    };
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
    private final Runnable resize = new Runnable() {
        @Override
        public void run() {
            try {
                applyLiveView();
                a.hudCheck();
            } catch (RuntimeException e) {
                fail(a, "resize", e);
            }
        }
    };
    private final Runnable relayout = new Runnable() {
        @Override
        public void run() {
            requestLayout();
            invalidate();
        }
    };

    ReflexHud(LiveShutter a) {
        super(a);
        this.a = a;
        this.d = a.getResources().getDisplayMetrics().density;
        this.fr = french();
        setWillNotDraw(false);
        stroke.setStyle(Paint.Style.STROKE);
        text.setTextAlign(Paint.Align.CENTER);
    }

    static boolean french() {
        return "fr".equals(Locale.getDefault().getLanguage());
    }

    private String tr(String french, String english) {
        return fr ? french : english;
    }

    private int px(float v) {
        return Math.round(v * d);
    }

    private static void detach(View v) {
        if (v != null && v.getParent() instanceof ViewGroup) {
            ((ViewGroup) v.getParent()).removeView(v);
        }
    }

    /** Move a view of the original layout in here, keeping the size it asked for. */
    private View adopt(View v) {
        if (v == null) {
            return null;
        }
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        int w = lp == null ? LayoutParams.WRAP_CONTENT : lp.width;
        int h = lp == null ? LayoutParams.WRAP_CONTENT : lp.height;
        detach(v);
        addView(v, new LayoutParams(w, h));
        return v;
    }

    private void takeOver(RelativeLayout root) {
        boolean land = a.mPhoneCamType >= 3;
        int[] s = sizeFor(a, land);
        g = new Geo(a.mPhoneCamType, s[0], s[1], d);

        root.setBackgroundColor(BLACK);

        // Not needed any more. The activity keeps its references, so its own
        // setVisibility()/setEnabled() calls stay valid on the detached views.
        detach(LiveShutter.rvf_title);
        detach(a.rvf_indicator_bar);
        detach(a.rvf_smart_panel_icon);
        detach(a.rvf_menu_button);
        detach(a.rvf_mode_button);
        detach(a.rvf_smart_panel);

        zoom = adopt(LiveShutter.rvf_zoomMain);

        icons = new Icon[] {
            icon(a.rvf_smart_panel_flash, tr("Flash", "Flash")),
            icon(a.rvf_smart_panel_wb, tr("Bal. blancs", "White bal.")),
            icon(a.rvf_smart_panel_metering, tr("Mesure", "Metering")),
            icon(a.rvf_smart_panel_drive, tr("Acquisition", "Drive")),
            icon(a.rvf_smart_panel_afArea, tr("Zone AF", "AF area")),
            icon(a.rvf_smart_panel_touchAF, tr("AF tactile", "Touch AF")),
            icon(a.rvf_smart_panel_quality, tr("Qualité", "Quality")),
            icon(a.rvf_smart_panel_photoSize, tr("Taille", "Size")),
            icon(a.rvf_smart_panel_movieSize, tr("Vidéo", "Movie")),
            icon(a.rvf_smart_panel_streaming_quality, tr("Flux", "Stream")),
            icon(a.rvf_smart_panel_save, tr("Stockage", "Storage")),
            reviewTile(),
        };

        shutter = adopt(a.rvf_shutter_button);
        recStop = adopt(a.rvf_rec_stop_button);
        camcorder = adopt(a.rvf_camcorder_button);
        round(a.rvf_shutter_button, Round.SHUTTER);
        round(a.rvf_rec_stop_button, Round.STOP);
        round(a.rvf_camcorder_button, Round.REC);
        gallery = adopt(a.rvf_gallery);
        a.rvf_gallery.setOnLongClickListener(thumbnailPress);
        a.rvf_thumbnail.setOnLongClickListener(thumbnailPress);
        recTitle = adopt(a.rvf_rec_title);
        recTime = adopt(a.rvf_rec_time);
        afCancel = adopt(a.rvf_camera_btn_af);
        progress = adopt(a.rvf_progress);

        a.rvf_smart_panel_streaming_quality.setOnLongClickListener(new OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                String s = LiveView.stats();
                Toast.makeText(a, s.length() == 0 ? tr("Pas encore de mesure", "No figures yet") : s, Toast.LENGTH_LONG).show();
                if (s.length() > 0) {
                    Journal.copy(a, LiveView.report());
                }
                return true;
            }
        });

        LiveView.attach(a);
        applyLiveView();
        root.addView(this, new RelativeLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    private Icon icon(ImageButton b, String label) {
        adopt(b);
        b.setBackgroundDrawable(new Tile(d, TILE, LINE, true));
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        b.setContentDescription(label);
        b.setOnClickListener(this);
        return new Icon(b, label);
    }

    private void round(ImageButton b, int kind) {
        b.setImageDrawable(null);
        b.setPadding(0, 0, 0, 0);
        b.setBackgroundDrawable(new Round(d, kind));
    }

    // ------------------------------------------------------------------- review

    /** The photo just taken. It leaves the shutter free, so that shooting can go on. */
    private Review.Shot review;
    private final RectF reviewRect = new RectF();
    /** The button of the message shown when there is no photo. */
    private final RectF fixRect = new RectF();
    private final Matrix matrix = new Matrix();
    private boolean reviewDown;
    private final Runnable holdReview = new Runnable() {
        @Override
        public void run() {
            if (review != null && reviewDown) {
                reviewDown = false;
                review.hold = true;
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                if (review.report != null) {
                    Journal.copy(a, review.report);
                }
                invalidate();
            }
        }
    };

    private void syncReview() {
        Review.Shot s = Review.current();
        if (s != null && !s.hold) {
            long now = System.currentTimeMillis();
            if (s.until == 0) {
                // the original app shows its progress window until the live view is back
                if (a.streampro == null || !a.streampro.isShowing()) {
                    s.until = now + Review.SHOW_MS;
                }
            } else if (now > s.until && !reviewDown) {
                Review.clear();
                s = null;
            }
        }
        if (s != review) {
            review = s;
            invalidate();
        }
    }

    private void closeReview() {
        reviewDown = false;
        removeCallbacks(holdReview);
        Review.clear();
        review = null;
        invalidate();
    }

    private boolean touchReview(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                a.hudTimer(7);
                reviewDown = true;
                postDelayed(holdReview, ViewConfiguration.getLongPressTimeout());
                break;
            case MotionEvent.ACTION_UP:
                if (reviewDown) {
                    int fix = fixRect.contains(e.getX(), e.getY()) ? review.fix : 0;
                    closeReview();
                    fix(fix);
                }
                break;
            case MotionEvent.ACTION_CANCEL:
                reviewDown = false;
                removeCallbacks(holdReview);
                break;
            default:
                break;
        }
        return true;
    }

    private void fix(int what) {
        if (what == Review.FIX_QUALITY) {
            String quality = Review.rawAndJpeg(a.getDeviceController());
            if (quality != null) {
                a.doAction(QUALITY, quality);
            }
        } else if (what == Review.FIX_SAVE) {
            a.rvf_smart_panel_save.performClick(); // the list of the original app
        }
    }

    private void line(Canvas c, String s, Typeface face, int color, float size, float y) {
        text.setColor(color);
        textFit(s, face, size * d, reviewRect.width() * 0.94f);
        centred(c, s, reviewRect.centerX(), y);
    }

    private void drawNoPhoto(Canvas c) {
        float y = reviewRect.centerY();
        String why = review.info;
        String button = null;
        if (review.fix == Review.FIX_QUALITY) {
            why = tr("L'appareil photo n'envoie pas les fichiers RAW au téléphone", "The camera does not send RAW files to the phone");
            button = tr("Passer en RAW + JPEG", "Switch to RAW + JPEG");
        } else if (review.fix == Review.FIX_SAVE) {
            why = tr("Essaie d'enregistrer aussi les photos sur le téléphone", "Try saving the photos on the phone too");
            button = tr("Choisir l'enregistrement", "Choose where to save");
        }
        line(c, tr("Aperçu impossible", "No preview"), BOLD, WHITE, 20f, y - 64f * d);
        line(c, why, REGULAR, GREY, 15f, y - 34f * d);
        fixRect.setEmpty();
        if (button != null) {
            float w = Math.min(130f * d, reviewRect.width() * 0.46f);
            fixRect.set(reviewRect.centerX() - w, y - 12f * d, reviewRect.centerX() + w, y + 36f * d);
            fill.setColor(ORANGE);
            c.drawRoundRect(fixRect, 6f * d, 6f * d, fill);
            line(c, button, BOLD, BLACK, 16f, fixRect.centerY());
        }
        line(c, tr("Appui long : copier le rapport.  Appui court : fermer", "Long press: copy the report.  Tap: close"),
                REGULAR, GREY, 13f, y + 62f * d);
    }

    private void drawReview(Canvas c) {
        RectF r = reviewRect;
        fill.setColor(BLACK);
        c.drawRect(r, fill);
        if (review.bitmap == null) {
            drawNoPhoto(c);
            return;
        }
        float bw = review.bitmap.getWidth();
        float bh = review.bitmap.getHeight();
        boolean turned = review.rotation % 180 != 0;
        float w = turned ? bh : bw;
        float h = turned ? bw : bh;
        float line = 34f * d;
        float k = Math.min(r.width() / w, (g.land ? r.height() : r.height() - line) / h);
        float cy = g.land ? r.centerY() : r.centerY() - line / 2f;
        matrix.reset();
        matrix.postTranslate(-bw / 2f, -bh / 2f);
        matrix.postRotate(review.rotation);
        matrix.postScale(k, k);
        matrix.postTranslate(r.centerX(), cy);
        photo.setFilterBitmap(true);
        c.drawBitmap(review.bitmap, matrix, photo);

        // settings of the photo: over it on its side, below it upright
        float bottom = g.land ? r.bottom : Math.min(r.bottom, cy + h * k / 2f + line);
        fill.setColor(0x99000000);
        c.drawRect(r.left, bottom - line, r.right, bottom, fill);
        text.setColor(WHITE);
        textFit(review.info, BOLD, 17f * d, r.width() * 0.62f);
        centred(c, review.info, r.centerX(), bottom - line / 2f);
        if (review.hold) {
            text.setColor(ORANGE);
            String s = tr("Appuie pour fermer", "Tap to close");
            textFit(s, REGULAR, 13f * d, r.width() * 0.8f);
            centred(c, s, r.centerX(), r.top + 18f * d);
        }
    }

    private PhotoGlyph reviewGlyph;

    /** The only setting that is ours: photo review on or off. */
    private Icon reviewTile() {
        ImageButton b = new ImageButton(a);
        addView(b, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        reviewGlyph = new PhotoGlyph(d, Review.enabled(a));
        b.setImageDrawable(reviewGlyph);
        b.setBackgroundDrawable(new Tile(d, TILE, LINE, true));
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        b.setContentDescription(tr("Aperçu", "Review"));
        b.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                a.hudTimer(7);
                switchReview();
            }
        });
        return new Icon(b, tr("Aperçu", "Review"));
    }

    private void switchReview() {
        boolean on = Review.toggle(a);
        if (!on && review != null) {
            closeReview();
        }
        reviewGlyph.set(on);
        Toast.makeText(a, on ? tr("Aperçu après la photo : activé", "Photo review: on")
                : tr("Aperçu après la photo : désactivé", "Photo review: off"), Toast.LENGTH_SHORT).show();
    }

    /** Long press on the thumbnail does the same as the tile. */
    private final OnLongClickListener thumbnailPress = new OnLongClickListener() {
        @Override
        public boolean onLongClick(View v) {
            switchReview();
            return true;
        }
    };

    private void applyLiveView() {
        RelativeLayout.LayoutParams lp = new RelativeLayout.LayoutParams(g.img.width(), g.img.height());
        lp.leftMargin = g.img.left;
        lp.topMargin = g.img.top;
        a.rvf_live_shutter.setLayoutParams(lp);
        // The AF grids have fixed pixel sizes: shrink them like the image itself.
        float k = g.land ? g.img.height() / (float) g.h : g.type == 2 ? g.img.height() / (g.w * 4f / 3f) : 1f;
        for (int i = 0; i < a.rvf_live_shutter.getChildCount(); i++) {
            View v = a.rvf_live_shutter.getChildAt(i);
            if (!(v instanceof SurfaceView) && v != LiveShutter.rvf_touchAutoFocus) {
                v.setScaleX(k);
                v.setScaleY(k);
            }
        }
    }

    // -------------------------------------------------------------------- state

    private static String nn(String s) {
        return s == null ? "" : s.trim();
    }

    private void refresh() {
        syncReview();
        DeviceController dc = a.getDeviceController();
        if (dc == null) {
            return;
        }
        mode = nn(dc.getDialModeValue());
        tv = nn(dc.getShutterSpeedValue());
        av = nn(dc.getApertureValue());
        ev = nn(dc.getEVValue());
        iso = nn(dc.getISOValue());
        shots = nn(dc.getAvailShots());
        focus = nn(dc.getDefaultFocusState()).toUpperCase(Locale.ENGLISH);
        movie = nn(dc.getRemainRecTimeValue());
        recording = a.mShotStateEx == 7;
        if (recording && dialId != 0) {
            closeDial();
        }
        LiveView.quality(a, !busy() && a.mActionState != 1 && review == null
                && (a.streampro == null || !a.streampro.isShowing()));
        syncDial();
        String s = mode + '|' + tv + '|' + av + '|' + ev + '|' + iso + '|' + shots + '|' + focus + '|' + movie + '|'
                + recording + '|' + editable(TV) + editable(AV) + editable(EV) + editable(ISO) + editable(MODE);
        if (!s.equals(signature)) {
            signature = s;
            if (icons != null) {
                for (Icon i : icons) {
                    i.view.setAlpha(recording ? 0.35f : 1f);
                }
            }
            invalidate();
        }
    }

    private String value(int id) {
        switch (id) {
            case TV: return tv;
            case AV: return av;
            case EV: return ev;
            case ISO: return iso;
            default: return mode;
        }
    }

    private List<String> items(int id) {
        DeviceController dc = a.getDeviceController();
        switch (id) {
            case TV: return dc.getShutterSpeedMenuItems();
            case AV: return dc.getApertureMenuItems();
            case EV: return dc.getEVMenuItems();
            case ISO: return dc.getISOMenuItems();
            default: return dc.getDialModeMenuItems();
        }
    }

    /** Same rules as the original panel (updateWheelView). */
    private boolean editable(int id) {
        if (recording || items(id).size() < 2) {
            return false;
        }
        String m = mode.toUpperCase(Locale.ENGLISH);
        switch (id) {
            case TV: return m.equals("S") || m.equals("M");
            case AV: return m.equals("A") || m.equals("M");
            case EV: return m.equals("P") || m.equals("A") || m.equals("S");
            case ISO: return m.equals("P") || m.equals("A") || m.equals("S") || m.equals("M");
            default: return true;
        }
    }

    private boolean busy() {
        return !a.bConnect || LiveShutter.isShotProcessing || LiveShutter.nShutterDnUp == 0 || a.nTimerCount > 0
                || a.mShotStateEx == 7 || a.mShotStateEx == 5;
    }

    /** What the original code does before it opens its settings panel. */
    private void prepare() {
        if (a.mShotState == 1) {
            a.mHandleTimer.removeMessages(4);
            LiveShutter.rvf_touchAutoFocus.setVisibility(View.INVISIBLE);
            a.mShotState = 0;
            a.hudResetAF();
            a.doAction(13, "");
        }
    }

    @Override
    public void onClick(View v) {
        a.hudTimer(7);
        if (busy()) {
            return;
        }
        closeDial();
        prepare();
        a.onClick(v);
    }

    // ------------------------------------------------------------------- labels

    static String modeLabel(String m) {
        String u = nn(m).toUpperCase(Locale.ENGLISH);
        if (u.equals("A")) {
            return "Av";
        }
        if (u.equals("S")) {
            return "Tv";
        }
        return u.length() == 0 ? "–" : u;
    }

    static String apertureLabel(String v) {
        String s = nn(v);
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

    static String label(int id, String v) {
        String s = nn(v);
        switch (id) {
            case MODE: return modeLabel(s);
            case AV: return apertureLabel(s);
            case ISO: return s.length() == 0 ? "––" : s.toUpperCase(Locale.ENGLISH).replace("ISO", "").trim();
            default: return s.length() == 0 ? "––" : s;
        }
    }

    private String title(int id) {
        switch (id) {
            case TV: return tr("Vitesse d'obturation", "Shutter speed");
            case AV: return tr("Ouverture", "Aperture");
            case EV: return tr("Correction d'exposition", "Exposure comp.");
            case ISO: return tr("Sensibilité ISO", "ISO speed");
            default: return tr("Mode de prise de vue", "Shooting mode");
        }
    }

    /** "+0.3", "-1", "+1 1/3", "2/3EV"... NaN when it is not a number. */
    static float parseEv(String v) {
        String s = nn(v).toUpperCase(Locale.ENGLISH).replace("EV", "").replace('(', ' ').replace(')', ' ')
                .replace(',', '.').replace('−', '-').trim();
        if (s.length() == 0) {
            return Float.NaN;
        }
        float sign = 1f;
        if (s.charAt(0) == '-') {
            sign = -1f;
        }
        if (s.charAt(0) == '-' || s.charAt(0) == '+' || s.charAt(0) == '±') {
            s = s.substring(1).trim();
        }
        try {
            float sum = 0f;
            for (String part : s.split("\\s+")) {
                int slash = part.indexOf('/');
                if (slash > 0) {
                    float den = Float.parseFloat(part.substring(slash + 1));
                    if (den == 0f) {
                        return Float.NaN;
                    }
                    sum += Float.parseFloat(part.substring(0, slash)) / den;
                } else {
                    sum += Float.parseFloat(part);
                }
            }
            return sign * sum;
        } catch (NumberFormatException e) {
            return Float.NaN;
        }
    }

    private String shotsLabel() {
        try {
            int n = Integer.parseInt(shots);
            return n >= 0 ? "[" + n + "]" : "";
        } catch (NumberFormatException e) {
            return "";
        }
    }

    private String movieLabel() {
        try {
            int n = Integer.parseInt(movie);
            return n > 0 ? String.format(Locale.ENGLISH, "%02d:%02d", n / 60, n % 60) : "";
        } catch (NumberFormatException e) {
            return "";
        }
    }

    // ------------------------------------------------------------------ threads

    // The original code sometimes updates its settings buttons from a background
    // thread. That is harmless in the original panel, which is hidden and never laid
    // out, but here the buttons are on screen and Android would stop the app. So
    // changes that come from another thread wait here for the main one.

    private static boolean onMainThread() {
        return Looper.myLooper() == Looper.getMainLooper();
    }

    @Override
    public void requestLayout() {
        if (onMainThread()) {
            super.requestLayout();
        } else {
            Log.w(Journal.TAG, "layout asked by thread " + Thread.currentThread().getName());
            post(relayout);
        }
    }

    @Override
    public ViewParent invalidateChildInParent(int[] location, Rect dirty) {
        if (onMainThread()) {
            return super.invalidateChildInParent(location, dirty);
        }
        Log.w(Journal.TAG, "redraw asked by thread " + Thread.currentThread().getName());
        postInvalidate();
        return null;
    }

    // ------------------------------------------------------------------- layout

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        removeCallbacks(tick);
        postDelayed(tick, TICK_MS);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        removeCallbacks(commit);
        removeCallbacks(autoClose);
        removeCallbacks(resize);
        removeCallbacks(relayout);
        removeCallbacks(holdReview);
        if (anim != null) {
            anim.cancel();
            anim = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec);
        int h = MeasureSpec.getSize(heightSpec);
        setMeasuredDimension(w, h);
        // Always use the layout that matches the real window.
        boolean land = g.type >= 3;
        if (w > 0 && h > 0 && (w != g.w || h != g.h) && land == (w > h)) {
            Log.i(Journal.TAG, "window is " + w + "x" + h + ", not " + g.w + "x" + g.h);
            sActual[land ? 1 : 0] = new int[] {w, h};
            g = new Geo(g.type, w, h, d);
            removeCallbacks(resize);
            post(resize);
        }
    }

    private static boolean shown(View v) {
        return v != null && v.getVisibility() == View.VISIBLE;
    }

    private static int spec(int size) {
        return MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY);
    }

    private void exact(View v, int l, int t, int r, int b) {
        if (v == null || v.getVisibility() == View.GONE) {
            return;
        }
        v.measure(spec(r - l), spec(b - t));
        v.layout(l, t, r, b);
    }

    /** Lay a view out at its own size, scaled down if needed. align: 0 left, 1 centre, 2 right. Returns the width used. */
    private int fit(View v, int l, int t, int r, int b, int align) {
        if (v == null || v.getVisibility() == View.GONE) {
            return 0;
        }
        LayoutParams lp = v.getLayoutParams();
        int bw = r - l;
        int bh = b - t;
        int ws = lp.width > 0 ? spec(lp.width)
                : MeasureSpec.makeMeasureSpec(bw, lp.width == LayoutParams.MATCH_PARENT ? MeasureSpec.EXACTLY : MeasureSpec.UNSPECIFIED);
        int hs = lp.height > 0 ? spec(lp.height)
                : MeasureSpec.makeMeasureSpec(bh, lp.height == LayoutParams.MATCH_PARENT ? MeasureSpec.EXACTLY : MeasureSpec.UNSPECIFIED);
        v.measure(ws, hs);
        int mw = Math.max(1, v.getMeasuredWidth());
        int mh = Math.max(1, v.getMeasuredHeight());
        float k = Math.min(1f, Math.min(bw / (float) mw, bh / (float) mh));
        int uw = Math.round(mw * k);
        int uh = Math.round(mh * k);
        int x = align == 0 ? l : align == 2 ? r - uw : l + (bw - uw) / 2;
        int y = t + (bh - uh) / 2;
        v.setPivotX(0f);
        v.setPivotY(0f);
        v.setScaleX(k);
        v.setScaleY(k);
        v.layout(x, y, x + mw, y + mh);
        return uw;
    }

    private void placeIcon(Icon i, int l, int t, int r, int b) {
        i.r.set(l, t, r, b);
        int label = hasLabel(i.r) ? px(13) : 0;
        int side = Math.round((r - l) * 0.06f);
        // The glyphs come with a wide empty border, so they may bleed over the tile padding.
        i.view.setPadding(side, 0, side, label);
        exact(i.view, l, t, r, b);
    }

    private boolean hasLabel(Rect r) {
        return r.height() >= px(42) && r.width() >= px(44);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        try {
            arrange();
        } catch (RuntimeException e) {
            fail(a, "layout", e);
        }
    }

    private void arrange() {
        if (g.land) {
            layoutLand();
        } else {
            layoutPort();
        }
        fit(afCancel, g.img.left, g.img.top + px(6), g.img.right, g.img.top + px(54), 1);
        int cx = g.img.centerX();
        int cy = g.img.centerY();
        fit(progress, cx - px(24), cy - px(24), cx + px(24), cy + px(24), 1);
        dialRect.set(g.img.left, g.img.bottom - px(78), g.img.right, g.img.bottom);
        reviewRect.set(0, 0, g.land ? g.w - g.shutterCol : g.w, g.land ? g.h : g.ctrlTop);
    }

    private void layoutLand() {
        int gap = px(3);
        int area = g.h - g.bar;
        int rows = 6;
        int right = g.w - g.shutterCol - g.cell;
        for (int i = 0; i < icons.length; i++) {
            int col = i < rows ? 0 : 1;
            int n = col == 0 ? rows : icons.length - rows;
            int row = col == 0 ? i : i - rows;
            int x = col == 0 ? 0 : right;
            int top = area * row / n;
            int bot = area * (row + 1) / n;
            placeIcon(icons[i], x + gap, top + gap, x + g.cell - gap, bot - gap);
        }

        int sx = g.w - g.shutterCol;
        int cx = sx + g.shutterCol / 2;
        int big = Math.min(px(72), g.shutterCol - 2 * gap);
        int cy = area / 2;
        exact(shutter, cx - big / 2, cy - big / 2, cx + big / 2, cy + big / 2);
        exact(recStop, cx - big / 2, cy - big / 2, cx + big / 2, cy + big / 2);
        int free = (area - big) / 2;
        int small = Math.min(px(52), Math.min(free - 2 * gap, big));
        fit(gallery, cx - small / 2, free / 2 - small / 2, cx + small / 2, free / 2 + small / 2, 1);
        int ry = area - free / 2;
        exact(camcorder, cx - small / 2, ry - small / 2, cx + small / 2, ry + small / 2);

        fit(zoom, g.img.left + px(6), px(6), g.img.left + px(76), area - px(6), 0);
        int used = fit(recTitle, g.img.left + px(10), px(6), g.img.centerX(), px(36), 0);
        fit(recTime, g.img.left + used + px(20), px(6), g.img.right - px(6), px(36), 0);

        // bottom bar
        float[] weight = {0.85f, 1.35f, 1.1f, 2.5f, 1.3f, 0.95f};
        float sum = 0f;
        for (float w : weight) {
            sum += w;
        }
        float x = gap;
        float unit = (g.w - 2 * gap) / sum;
        for (int i = 0; i < weight.length; i++) {
            RectF out = i < params.length ? params[i].r : shotsRect;
            out.set(x + gap / 2f, area + gap / 2f, x + unit * weight[i] - gap / 2f, g.h - gap);
            x += unit * weight[i];
        }
    }

    private void layoutPort() {
        int gap = px(3);
        int bottom = g.ctrlTop;
        boolean zoomRow = g.type == 1 && shown(zoom);
        if (zoomRow) {
            int zh = px(48);
            fit(zoom, px(12), bottom - zh, g.w - px(12), bottom, 1);
            bottom -= zh;
        } else {
            fit(zoom, px(12), g.img.bottom - px(140), g.w - px(12), g.img.bottom - px(84), 1);
        }

        int top = g.panelTop + gap;
        int cols = bottom - top < px(236) ? 6 : 4;
        int iconRows = (icons.length + cols - 1) / cols;
        float weights = 1.2f + 1.1f + iconRows;
        float unit = Math.min((bottom - top) / weights, px(84));
        float y = top + ((bottom - top) - unit * weights) / 2f;

        float x0 = gap;
        float w = g.w - 2f * gap;
        float half = gap / 2f;
        cellRow(params[0].r, x0, y, w * 0.24f, unit * 1.2f, half);
        cellRow(params[1].r, x0 + w * 0.24f, y, w * 0.40f, unit * 1.2f, half);
        cellRow(params[2].r, x0 + w * 0.64f, y, w * 0.36f, unit * 1.2f, half);
        y += unit * 1.2f;
        cellRow(params[3].r, x0, y, w * 0.64f, unit * 1.1f, half);
        cellRow(params[4].r, x0 + w * 0.64f, y, w * 0.36f, unit * 1.1f, half);
        y += unit * 1.1f;

        int slots = iconRows * cols;
        for (int i = 0; i < icons.length; i++) {
            int col = i % cols;
            float cw = w / cols;
            // the last icon takes the free slot next to it
            float span = i == icons.length - 1 ? slots - icons.length + 1 : 1;
            float x = x0 + col * cw;
            float yy = y + (i / cols) * unit;
            placeIcon(icons[i], Math.round(x + half), Math.round(yy + half),
                    Math.round(x + cw * span - half), Math.round(yy + unit - half));
        }

        int ch = g.h - g.ctrlTop;
        int cy = g.ctrlTop + ch / 2;
        int big = Math.min(px(76), ch - px(10));
        int cx = g.w / 2;
        exact(shutter, cx - big / 2, cy - big / 2, cx + big / 2, cy + big / 2);
        exact(recStop, cx - big / 2, cy - big / 2, cx + big / 2, cy + big / 2);
        int small = Math.min(px(54), ch - px(16));
        int gx = Math.round(g.w * 0.17f);
        fit(gallery, gx - small / 2, cy - small / 2, gx + small / 2, cy + small / 2, 1);
        int rx = Math.round(g.w * 0.83f);
        exact(camcorder, rx - small / 2, cy - small / 2, rx + small / 2, cy + small / 2);

        fit(recTitle, px(10), px(3), g.w / 2, g.strip - px(3), 0);
        fit(recTime, g.w / 2, px(3), g.w - px(10), g.strip - px(3), 2);
        shotsRect.set(0, 0, g.w, g.strip);
    }

    private static void cellRow(RectF out, float x, float y, float w, float h, float half) {
        out.set(x + half, y + half, x + w - half, y + h - half);
    }

    // ------------------------------------------------------------------ drawing

    private float textFit(String s, Typeface face, float size, float maxWidth) {
        text.setTypeface(face);
        text.setTextSize(size);
        float w = text.measureText(s);
        if (w > maxWidth && w > 0) {
            size = size * maxWidth / w;
            text.setTextSize(size);
        }
        return size;
    }

    /** Text centred on (cx, cy), using the digits' height so every tile lines up. */
    private void centred(Canvas c, String s, float cx, float cy) {
        text.getTextBounds("0", 0, 1, bounds);
        c.drawText(s, cx, cy + bounds.height() / 2f, text);
    }

    private void tile(Canvas c, RectF r, boolean selected, boolean active) {
        float rad = px(4);
        fill.setColor(selected ? 0xFF3A2610 : TILE);
        c.drawRoundRect(r, rad, rad, fill);
        stroke.setStrokeWidth(selected ? 2f * d : Math.max(1f, d));
        stroke.setColor(selected ? ORANGE : active ? LINE : FAINT);
        c.drawRoundRect(r, rad, rad, stroke);
    }

    @Override
    protected void onDraw(Canvas c) {
        if (g == null || icons == null) {
            return;
        }
        try {
            paint(c);
        } catch (ConcurrentModificationException e) {
            postInvalidate();
        } catch (RuntimeException e) {
            fail(a, "draw", e);
        }
    }

    private void paint(Canvas c) {
        // everything around the live image stays black
        fill.setColor(BLACK);
        c.drawRect(0, 0, g.w, g.img.top, fill);
        c.drawRect(0, g.img.bottom, g.w, g.h, fill);
        c.drawRect(0, g.img.top, g.img.left, g.img.bottom, fill);
        c.drawRect(g.img.right, g.img.top, g.w, g.img.bottom, fill);

        for (Icon i : icons) {
            if (i.view.getVisibility() != View.VISIBLE) {
                tmp.set(i.r);
                stroke.setStrokeWidth(Math.max(1f, d));
                stroke.setColor(FAINT);
                c.drawRoundRect(tmp, px(4), px(4), stroke);
            }
        }

        for (Param p : params) {
            boolean sel = dialId == p.id;
            boolean on = editable(p.id);
            tile(c, p.r, sel || pressed == p, on);
            int color = sel ? ORANGE : on ? WHITE : GREY;
            if (p.id == EV) {
                // in M the scale is the exposure level indicator, so it stays bright
                drawScale(c, p.r, !sel && !recording && mode.equalsIgnoreCase("M") ? WHITE : color);
            } else if (p.id == ISO) {
                drawIso(c, p.r, color);
            } else {
                String s = label(p.id, value(p.id));
                text.setColor(color);
                textFit(s, BOLD, p.r.height() * (p.id == MODE ? 0.62f : 0.58f), p.r.width() * 0.86f);
                centred(c, s, p.r.centerX(), p.r.centerY());
            }
        }
        if (g.land) {
            drawShotsLand(c);
        } else if (!recording) {
            drawStrip(c);
        }
    }

    private void drawIso(Canvas c, RectF r, int color) {
        String v = label(ISO, iso);
        float big = r.height() * 0.52f;
        float small = r.height() * 0.27f;
        text.setTypeface(BOLD);
        text.setTextSize(small);
        float wl = text.measureText("ISO");
        text.setTextSize(big);
        float wv = text.measureText(v);
        float gap = 5f * d;
        float k = Math.min(1f, r.width() * 0.88f / (wl + gap + wv));
        big *= k;
        small *= k;
        float total = (wl + gap + wv) * k;
        float x = r.centerX() - total / 2f;
        text.setColor(color);
        text.setTextAlign(Paint.Align.LEFT);
        text.setTextSize(big);
        text.getTextBounds("0", 0, 1, bounds);
        float base = r.centerY() + bounds.height() / 2f;
        c.drawText(v, x + (wl + gap) * k, base, text);
        text.setTextSize(small);
        c.drawText("ISO", x, base, text);
        text.setTextAlign(Paint.Align.CENTER);
    }

    /** Exposure level indicator, -3 to +3 in thirds. */
    private void drawScale(Canvas c, RectF r, int color) {
        float cx = r.centerX();
        float half = r.width() * 0.40f;
        float step = half / 9f;
        float mid = r.top + r.height() * 0.60f;
        float tall = r.height() * 0.13f;
        float numSize = Math.min(r.height() * 0.30f, step * 2.6f);

        text.setColor(color);
        text.setTypeface(BOLD);
        text.setTextSize(numSize);
        for (int i = -3; i <= 3; i++) {
            String s = i == -3 ? "–3" : i == 3 ? "+3" : String.valueOf(Math.abs(i));
            c.drawText(s, cx + i * 3 * step, mid - tall - 3f * d, text);
        }
        stroke.setColor(color);
        for (int i = -9; i <= 9; i++) {
            boolean full = i % 3 == 0;
            stroke.setStrokeWidth(full ? 2f * d : Math.max(1f, d));
            float x = cx + i * step;
            c.drawLine(x, mid - (full ? tall : tall * 0.55f), x, mid, stroke);
        }

        float v = parseEv(ev);
        if (Float.isNaN(v)) {
            return;
        }
        float m = r.height() * 0.13f;
        float y = mid + 3f * d;
        fill.setColor(ORANGE);
        path.reset();
        if (v > 3.05f || v < -3.05f) {
            // off the scale: arrow at the end
            float s = v > 0 ? 1f : -1f;
            float x = cx + s * (half + step * 0.9f);
            path.moveTo(x + s * m, y + m * 0.7f);
            path.lineTo(x - s * m * 0.4f, y);
            path.lineTo(x - s * m * 0.4f, y + m * 1.4f);
        } else {
            float x = cx + v * 3f * step;
            path.moveTo(x, y);
            path.lineTo(x - m * 0.75f, y + m * 1.4f);
            path.lineTo(x + m * 0.75f, y + m * 1.4f);
        }
        path.close();
        c.drawPath(path, fill);
    }

    private void drawShotsLand(Canvas c) {
        RectF r = shotsRect;
        text.setColor(WHITE);
        String s = shotsLabel();
        if (s.length() > 0) {
            textFit(s, BOLD, r.height() * 0.38f, r.width() * 0.9f);
            centred(c, s, r.centerX(), r.top + r.height() * 0.68f);
        }
        text.setColor(focus.equals("MF") ? ORANGE : GREY);
        if (focus.length() > 0) {
            textFit(focus, BOLD, r.height() * 0.28f, r.width() * 0.9f);
            centred(c, focus, r.centerX(), r.top + r.height() * 0.27f);
        }
    }

    private void drawStrip(Canvas c) {
        float cy = g.strip / 2f;
        float size = g.strip * 0.44f;
        text.setTypeface(BOLD);
        text.setTextSize(size);
        text.setTextAlign(Paint.Align.LEFT);
        text.setColor(focus.equals("MF") ? ORANGE : WHITE);
        centred(c, focus, px(12), cy);
        String m = movieLabel();
        if (m.length() > 0) {
            text.setTextAlign(Paint.Align.CENTER);
            float w = text.measureText(m);
            float x = g.w / 2f;
            text.setColor(GREY);
            centred(c, m, x + size * 0.45f, cy);
            fill.setColor(RED);
            c.drawCircle(x - w / 2f - size * 0.15f, cy, size * 0.24f, fill);
        }
        text.setColor(WHITE);
        text.setTextAlign(Paint.Align.RIGHT);
        centred(c, shotsLabel(), g.w - px(12), cy);
        text.setTextAlign(Paint.Align.CENTER);
    }

    @Override
    protected void dispatchDraw(Canvas c) {
        super.dispatchDraw(c);
        if (icons == null) {
            return;
        }
        int save = c.save();
        try {
            paintOver(c);
        } catch (RuntimeException e) {
            fail(a, "labels", e);
        }
        c.restoreToCount(save);
    }

    private void paintOver(Canvas c) {
        for (Icon i : icons) {
            if (i.view.getVisibility() == View.VISIBLE && hasLabel(i.r)) {
                text.setColor(recording || !i.view.isEnabled() ? DIM : GREY);
                textFit(i.label, REGULAR, 11f * d, i.r.width() * 0.94f);
                c.drawText(i.label, i.r.centerX(), i.r.bottom - 5f * d, text);
            }
        }
        if (dialId != 0) {
            drawDial(c);
        }
        if (review != null) {
            drawReview(c);
        }
    }

    // --------------------------------------------------------------------- dial

    /** An odd number of values fits exactly between the arrows, so none is cut in half. */
    private float spacing() {
        float free = dialRect.width() - 2 * arrow();
        int n = (int) (free / px(70));
        n = n % 2 == 0 ? n - 1 : n;
        return free / Math.max(3, n);
    }

    private float arrow() {
        return px(44);
    }

    private void drawDial(Canvas c) {
        RectF r = dialRect;
        fill.setColor(0xE80C0C0E);
        c.drawRect(r, fill);
        fill.setColor(ORANGE);
        c.drawRect(r.left, r.top, r.right, r.top + 2f * d, fill);

        text.setColor(GREY);
        textFit(title(dialId), REGULAR, 13f * d, r.width() * 0.9f);
        c.drawText(title(dialId), r.centerX(), r.top + 18f * d, text);

        float cx = r.centerX();
        float cy = r.top + r.height() * 0.62f;
        float sp = spacing();
        float left = r.left + arrow();
        float right = r.right - arrow();

        c.save();
        c.clipRect(left, r.top, right, r.bottom);
        int n = dialItems.size();
        int near = Math.round(dialPos);
        for (int i = 0; i < n; i++) {
            float x = cx + (i - dialPos) * sp;
            if (x < left - sp || x > right + sp) {
                continue;
            }
            float dist = Math.min(1f, Math.abs(i - dialPos));
            String s = label(dialId, dialItems.get(i));
            text.setColor(i == near ? ORANGE : WHITE);
            textFit(s, BOLD, (26f - 8f * dist) * d, sp * 0.92f);
            centred(c, s, x, cy);
            stroke.setColor(i == near ? ORANGE : LINE);
            stroke.setStrokeWidth(2f * d);
            c.drawLine(x, r.bottom - 9f * d, x, r.bottom - 2f * d, stroke);
            for (int k = 1; k < 4 && i < n - 1; k++) {
                float t = x + sp * k / 4f;
                stroke.setColor(FAINT);
                c.drawLine(t, r.bottom - 6f * d, t, r.bottom - 2f * d, stroke);
            }
        }
        c.restore();

        arrowHead(c, r.left + arrow() / 2f, cy, -1f, near > 0);
        arrowHead(c, r.right - arrow() / 2f, cy, 1f, near < n - 1);
    }

    private void arrowHead(Canvas c, float x, float y, float s, boolean on) {
        float k = 9f * d;
        fill.setColor(on ? WHITE : LINE);
        path.reset();
        path.moveTo(x + s * k * 0.8f, y);
        path.lineTo(x - s * k * 0.6f, y - k);
        path.lineTo(x - s * k * 0.6f, y + k);
        path.close();
        c.drawPath(path, fill);
    }

    private boolean loadDial() {
        try {
            ArrayList<String> copy = new ArrayList<String>(items(dialId));
            if (copy.isEmpty()) {
                return false;
            }
            dialItems = copy;
        } catch (RuntimeException e) {
            // the list is being refilled by the network thread, keep the old one
            return !dialItems.isEmpty();
        }
        int i = dialItems.indexOf(value(dialId));
        dialPos = Math.max(0, i);
        dialTick = Math.round(dialPos);
        return true;
    }

    private void openDial(int id) {
        stopAnim();
        removeCallbacks(commit);
        dialPending = false;
        dialDrag = false;
        dialHoldUntil = 0;
        dialItems = new ArrayList<String>();
        dialId = id;
        if (!loadDial()) {
            dialId = 0;
        }
        keepDial();
        invalidate();
    }

    private void closeDial() {
        if (dialId == 0) {
            return;
        }
        stopAnim();
        removeCallbacks(autoClose);
        removeCallbacks(commit);
        if (dialPending) {
            commitDial();
        }
        dialPending = false;
        dialDrag = false;
        dialId = 0;
        invalidate();
    }

    private void keepDial() {
        removeCallbacks(autoClose);
        postDelayed(autoClose, DIAL_CLOSE_MS);
        a.hudTimer(7);
    }

    /** Follow the camera: a value it refused or corrected snaps back here. */
    private void syncDial() {
        if (dialId == 0 || dialDrag || dialPending || anim != null || a.mActionState == 1
                || System.currentTimeMillis() < dialHoldUntil) {
            return;
        }
        if (!editable(dialId)) {
            closeDial();
            return;
        }
        float old = dialPos;
        int size = dialItems.size();
        loadDial();
        if (old != dialPos || size != dialItems.size()) {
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
        if (dialId == 0 || !dialPending || dialItems.isEmpty()) {
            return;
        }
        if (busy()) {
            dialPending = false;
            return;
        }
        if (a.mActionState == 1) {
            postDelayed(commit, 200);
            return;
        }
        dialPending = false;
        String v = dialItems.get(clamp(dialTarget, 0, dialItems.size() - 1));
        if (v.equals(value(dialId))) {
            return;
        }
        if (dialId == MODE && a.mSmartPanelCustomDialogWheel == null) {
            // the reply handler expects the original wheel dialog to exist
            a.mSmartPanelCustomDialogWheel =
                    new CustomDialogWheelMenu(a, "", 5, 0, new String[] {""}, 0, null, null);
        }
        dialHoldUntil = System.currentTimeMillis() + 1500;
        a.hudTimer(7);
        a.doAction(dialId, v);
    }

    // -------------------------------------------------------------------- touch

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        if (review != null) {
            if (reviewRect.contains(e.getX(), e.getY())) {
                return true;
            }
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                closeReview();
            }
        }
        return dialId != 0 && dialRect.contains(e.getX(), e.getY());
    }

    private Param paramAt(float x, float y) {
        for (Param p : params) {
            if (p.r.contains(x, y)) {
                return p;
            }
        }
        return null;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        try {
            return touch(e);
        } catch (RuntimeException ex) {
            fail(a, "touch", ex);
            return true;
        }
    }

    private boolean touch(MotionEvent e) {
        if (review != null) {
            return touchReview(e);
        }
        float x = e.getX();
        float y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (dialId != 0 && dialRect.contains(x, y)) {
                    keepDial();
                    stopAnim();
                    removeCallbacks(commit);
                    dialDrag = true;
                    dialMoved = false;
                    downX = x;
                    lastX = x;
                    tracker = VelocityTracker.obtain();
                    tracker.addMovement(e);
                    return true;
                }
                pressed = paramAt(x, y);
                if (pressed != null) {
                    a.hudTimer(7);
                    if (busy() || !editable(pressed.id)) {
                        pressed = null;
                    }
                    invalidate();
                    return true;
                }
                if (dialId != 0) {
                    // a tap elsewhere only closes the dial
                    closeDial();
                    return true;
                }
                return false; // live image: touch AF below gets it
            case MotionEvent.ACTION_MOVE:
                if (dialDrag) {
                    if (tracker != null) {
                        tracker.addMovement(e);
                    }
                    if (!dialMoved && Math.abs(x - downX) > 8f * d) {
                        dialMoved = true;
                        lastX = x;
                    }
                    if (dialMoved) {
                        setDialPos(dialPos - (x - lastX) / spacing());
                        lastX = x;
                    }
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (dialDrag) {
                    dialDrag = false;
                    keepDial();
                    int now = Math.round(dialPos);
                    if (dialMoved) {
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
                    releaseTracker();
                } else if (pressed != null) {
                    Param p = pressed;
                    pressed = null;
                    if (p.r.contains(x, y)) {
                        playSoundEffect(android.view.SoundEffectConstants.CLICK);
                        if (dialId == p.id) {
                            closeDial();
                        } else {
                            closeDial();
                            prepare();
                            openDial(p.id);
                        }
                    }
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (dialDrag) {
                    dialDrag = false;
                    releaseTracker();
                    settle(Math.round(dialPos));
                }
                pressed = null;
                invalidate();
                return true;
            default:
                return true;
        }
    }

    private void releaseTracker() {
        if (tracker != null) {
            tracker.recycle();
            tracker = null;
        }
    }

    // ---------------------------------------------------------------- drawables

    private static boolean has(int[] state, int flag) {
        if (state != null) {
            for (int s : state) {
                if (s == flag) {
                    return true;
                }
            }
        }
        return false;
    }

    /** A small picture: orange when the review is on, grey and crossed out when it is off. */
    static final class PhotoGlyph extends Drawable {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF r = new RectF();
        private final float d;
        private boolean on;

        PhotoGlyph(float d, boolean on) {
            this.d = d;
            this.on = on;
        }

        void set(boolean on) {
            this.on = on;
            invalidateSelf();
        }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            float u = Math.min(b.width(), b.height()) / 48f;
            float cx = b.exactCenterX();
            float cy = b.exactCenterY();
            p.setColor(on ? ORANGE : GREY);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2.4f * u);
            r.set(cx - 14f * u, cy - 10.5f * u, cx + 14f * u, cy + 10.5f * u);
            c.drawRoundRect(r, 2.5f * u, 2.5f * u, p);
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(cx - 7f * u, cy - 4.5f * u, 2.3f * u, p);
            path.reset();
            path.moveTo(cx - 11.5f * u, cy + 8f * u);
            path.lineTo(cx - 5f * u, cy + 0.5f * u);
            path.lineTo(cx - 1.5f * u, cy + 4f * u);
            path.lineTo(cx + 4.5f * u, cy - 4f * u);
            path.lineTo(cx + 11.5f * u, cy + 8f * u);
            path.close();
            c.drawPath(path, p);
            if (!on) {
                p.setStyle(Paint.Style.STROKE);
                p.setColor(TILE);
                p.setStrokeWidth(6f * u);
                c.drawLine(cx - 13f * u, cy + 14f * u, cx + 13f * u, cy - 14f * u, p);
                p.setColor(GREY);
                p.setStrokeWidth(2.4f * u);
                c.drawLine(cx - 13f * u, cy + 14f * u, cx + 13f * u, cy - 14f * u, p);
            }
        }

        @Override
        public int getIntrinsicWidth() {
            return Math.round(48f * d);
        }

        @Override
        public int getIntrinsicHeight() {
            return Math.round(48f * d);
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter f) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** Dark rounded tile; orange frame while pressed. */
    static final class Tile extends Drawable {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final float d;
        private final int fill, line;
        private final boolean stateful;

        Tile(float d, int fill, int line, boolean stateful) {
            this.d = d;
            this.fill = fill;
            this.line = line;
            this.stateful = stateful;
        }

        @Override
        public void draw(Canvas c) {
            boolean down = stateful && has(getState(), android.R.attr.state_pressed);
            boolean on = !stateful || has(getState(), android.R.attr.state_enabled);
            float in = d * 0.5f;
            r.set(getBounds());
            r.inset(in, in);
            p.setStyle(Paint.Style.FILL);
            p.setColor(down ? 0xFF3A2610 : fill);
            c.drawRoundRect(r, 4f * d, 4f * d, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(down ? 2f * d : Math.max(1f, d));
            p.setColor(down ? ORANGE : on ? line : FAINT);
            c.drawRoundRect(r, 4f * d, 4f * d, p);
        }

        @Override
        public boolean isStateful() {
            return stateful;
        }

        @Override
        protected boolean onStateChange(int[] state) {
            invalidateSelf();
            return true;
        }

        @Override
        public boolean getPadding(Rect padding) {
            padding.set(0, 0, 0, 0);
            return false;
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter f) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** Release button, record button and stop button. */
    static final class Round extends Drawable {
        static final int SHUTTER = 0, REC = 1, STOP = 2;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final float d;
        private final int kind;

        Round(float d, int kind) {
            this.d = d;
            this.kind = kind;
        }

        @Override
        public void draw(Canvas c) {
            boolean down = has(getState(), android.R.attr.state_pressed);
            boolean on = has(getState(), android.R.attr.state_enabled);
            Rect b = getBounds();
            float cx = b.exactCenterX();
            float cy = b.exactCenterY();
            float rad = Math.min(b.width(), b.height()) / 2f - 2f * d;

            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(3f * d);
            p.setColor(!on ? DIM : down ? ORANGE : WHITE);
            c.drawCircle(cx, cy, rad, p);

            p.setStyle(Paint.Style.FILL);
            float in = rad - (down ? 7f : 5f) * d;
            if (kind == SHUTTER) {
                p.setColor(!on ? 0xFF3A3A3F : down ? ORANGE : 0xFFE9E9EC);
                c.drawCircle(cx, cy, in, p);
            } else if (kind == REC) {
                p.setColor(!on ? 0xFF5A2A28 : RED);
                c.drawCircle(cx, cy, in * 0.72f, p);
            } else {
                p.setColor(!on ? 0xFF5A2A28 : RED);
                float s = in * 0.52f;
                r.set(cx - s, cy - s, cx + s, cy + s);
                c.drawRoundRect(r, 3f * d, 3f * d, p);
            }
        }

        @Override
        public boolean isStateful() {
            return true;
        }

        @Override
        protected boolean onStateChange(int[] state) {
            invalidateSelf();
            return true;
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter f) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
