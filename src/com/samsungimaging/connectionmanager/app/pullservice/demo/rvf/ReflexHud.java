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
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.RelativeLayout;
import android.widget.TextView;
import android.widget.Toast;
import com.samsungimaging.connectionmanager.app.pullservice.controller.DeviceController;
import com.samsungimaging.connectionmanager.app.pullservice.datatype.DSCResolution;
import com.samsungimaging.connectionmanager.app.pullservice.demo.rvf.dialog.CustomDialogWheelMenu;
import java.lang.ref.WeakReference;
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
    /** Tiles over the live image, then the blocks of the exposure bar and their frame. */
    static final int GLASS = 0xA0242428;
    static final int BLOCK = 0xA0000000;
    static final int EDGE = 0x96C8C8CD;
    static final int DENSE = 0xD8141416;
    static final int WHITE = 0xFFF4F4F4;
    static final int GREY = 0xFF9C9CA3;
    static final int DIM = 0xFF62626A;
    static final int ORANGE = 0xFFF08A1D;
    static final int RED = 0xFFE5322D;

    static final Typeface BOLD = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    static final Typeface REGULAR = Typeface.create("sans-serif-condensed", Typeface.NORMAL);

    private static final int TICK_MS = 300;
    private static final int COMMIT_MS = 350;
    private static final int CALM_MS = 2000;
    private static final int DIAL_CLOSE_MS = 6000;

    /** Real content size once measured: [0] portrait w,h  [1] landscape w,h. */
    private static final int[][] sActual = new int[2][];

    // ------------------------------------------------------------------ geometry

    /**
     * On its side, the live image fills the screen beside the release button, and the
     * settings lie over it. Upright, there is room under the image for everything.
     */
    static final class Geo {
        final int type, w, h;
        final boolean land;
        /** The unit of the drawings: about 1 dp on a phone. */
        final float u;
        final Rect img = new Rect();
        int shutterCol, strip, bar, ctrlTop;

        Geo(int type, int w, int h, float d) {
            this.type = type;
            this.w = w;
            this.h = h;
            this.land = type >= 3;
            if (land) {
                u = Math.min(h / 360f, 1.35f * d);
                shutterCol = Math.min(dp(d, 84), w / 7);
                bar = Math.round(40 * u);
                img.set(0, 0, w - shutterCol, h);
            } else {
                u = Math.min(w / 360f, 1.35f * d);
                strip = Math.min(dp(d, 36), Math.round(h * 0.055f));
                bar = Math.round(52 * u);
                int ctrl = clamp(Math.round(h * 0.125f), dp(d, 72), dp(d, 104));
                int imgH = type == 1 ? w * 3 / 4 : Math.min(w * 4 / 3, h - strip - ctrl - dp(d, 196));
                imgH = Math.max(imgH, dp(d, 80));
                img.set(0, strip, w, strip + imgH);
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
            current = new WeakReference<ReflexHud>(hud);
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

    private static WeakReference<ReflexHud> current = new WeakReference<ReflexHud>(null);

    /**
     * End of CustomDialogListMenu.onCreate(). The list keeps its content and its answers;
     * the interface shows it as a strip. Without the interface, it only gets our colours.
     */
    public static void styleDialog(Dialog dialog, ListView list) {
        ReflexHud hud = current.get();
        try {
            if (hud != null && !disabled && hud.openQuick(dialog, list)) {
                return;
            }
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
        /** One of Choice, or 0 for the photo review, which is ours. */
        final int setting;
        final String label;
        final Rect r = new Rect();
        String raw = "";
        Choice shown;
        /** Drawn as available. */
        boolean on;

        Icon(ImageButton view, int setting, String label) {
            this.view = view;
            this.setting = setting;
            this.label = label;
            on = view.isEnabled();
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
    private ImageButton infoButton;
    /** What lies over the image when the phone is on its side: 0 all, 1 no settings, 2 nothing. */
    private static int info;
    private final RectF tmp = new RectF();

    private final Param[] params = {new Param(MODE), new Param(TV), new Param(AV), new Param(EV), new Param(ISO)};
    private Icon[] icons;

    private View shutter, recStop, camcorder, gallery, zoom, recTitle, recTime, afCancel, progress;

    private String mode = "", tv = "", av = "", ev = "", iso = "", shots = "", focus = "";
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
        LiveShutter.rvf_zoomMain.setBackgroundDrawable(new Tile(g.u, g.land ? DENSE : TILE, 0, false));

        // Upright: three rows of four. On its side: the first six on the left, the others on the right.
        icons = new Icon[] {
            icon(a.rvf_smart_panel_afArea, Choice.AREA, tr("Zone AF", "AF area")),
            icon(a.rvf_smart_panel_touchAF, Choice.TOUCH, tr("AF tactile", "Touch AF")),
            icon(a.rvf_smart_panel_drive, Choice.DRIVE, tr("Acquisition", "Drive")),
            icon(a.rvf_smart_panel_metering, Choice.METERING, tr("Mesure", "Metering")),
            icon(a.rvf_smart_panel_quality, Choice.QUALITY, tr("Qualité", "Quality")),
            icon(a.rvf_smart_panel_photoSize, Choice.SIZE, tr("Taille", "Size")),
            icon(a.rvf_smart_panel_wb, Choice.WB, tr("Bal. blancs", "White bal.")),
            icon(a.rvf_smart_panel_flash, Choice.FLASH, tr("Flash", "Flash")),
            icon(a.rvf_smart_panel_movieSize, Choice.MOVIE, tr("Vidéo", "Movie")),
            icon(a.rvf_smart_panel_streaming_quality, Choice.STREAM, tr("Flux", "Stream")),
            icon(a.rvf_smart_panel_save, Choice.STORAGE, tr("Stockage", "Storage")),
            reviewTile(),
        };
        infoButton();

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

    private Icon icon(ImageButton b, int setting, String label) {
        adopt(b);
        cell(b, label);
        b.setOnClickListener(this);
        return new Icon(b, setting, label);
    }

    /** The button keeps the touches and the state; its drawing is replaced by ours. */
    private void cell(ImageButton b, String label) {
        b.setImageAlpha(0);
        b.setPadding(0, 0, 0, 0);
        b.setBackgroundDrawable(new Tile(g.u, g.land ? GLASS : TILE, 0, true));
        b.setContentDescription(label);
    }

    /** Hides what lies over the live image, one step at a time. */
    private void infoButton() {
        infoButton = new ImageButton(a);
        addView(infoButton, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        infoButton.setBackgroundDrawable(new Tile(g.u, TILE, LINE, true));
        infoButton.setContentDescription(tr("Informations à l'écran", "Information on screen"));
        infoButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                a.hudTimer(7);
                closeDial();
                closeQuick();
                info = (info + 1) % 3;
                requestLayout();
                invalidate();
            }
        });
    }

    private void round(ImageButton b, int kind) {
        b.setImageDrawable(null);
        b.setPadding(0, 0, 0, 0);
        b.setBackgroundDrawable(new Round(this, d, kind));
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

    /** The only setting that is ours: photo review on or off. */
    private Icon reviewTile() {
        ImageButton b = new ImageButton(a);
        addView(b, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        cell(b, tr("Aperçu", "Review"));
        b.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                a.hudTimer(7);
                closeQuick();
                switchReview();
            }
        });
        return new Icon(b, 0, tr("Aperçu", "Review"));
    }

    private void switchReview() {
        boolean on = Review.toggle(a);
        if (!on && review != null) {
            closeReview();
        }
        refresh();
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
        float k = g.type == 2 ? g.img.height() / (g.w * 4f / 3f) : 1f;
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
        if (a.mActionState != 1) {
            waitingSince = 0;
        } else if (waitingSince == 0) {
            waitingSince = System.currentTimeMillis();
        }
        if (calm() && signature.length() > 0) {
            // The values are up to date once the answer is read: a mode change replaces them all.
            LiveView.quality(a, false);
            return;
        }
        mode = nn(dc.getDialModeValue());
        tv = nn(dc.getShutterSpeedValue());
        av = nn(dc.getApertureValue());
        ev = nn(dc.getEVValue());
        iso = nn(dc.getISOValue());
        shots = nn(dc.getAvailShots());
        focus = nn(dc.getDefaultFocusState()).toUpperCase(Locale.ENGLISH);
        recording = a.mShotStateEx == 7;
        if (recording) {
            closeDial();
            closeQuick();
        }
        LiveView.quality(a, !busy() && a.mActionState != 1 && review == null
                && (a.streampro == null || !a.streampro.isShowing()));
        syncDial();
        String s = mode + '|' + tv + '|' + av + '|' + ev + '|' + iso + '|' + shots + '|' + focus + '|'
                + recording + '|' + editable(TV) + editable(AV) + editable(EV) + editable(ISO) + editable(MODE) + settings(dc);
        if (!s.equals(signature)) {
            signature = s;
            if (camcorder != null) {
                camcorder.invalidate();
            }
            if (icons != null) {
                for (Icon i : icons) {
                    i.view.setAlpha(recording ? 0.35f : 1f);
                }
            }
            invalidate();
        }
    }

    /** Since when the camera has been working on a setting, or 0. */
    private long waitingSince;

    /**
     * The original code switches its buttons off while the camera works on a setting. This
     * is short, so what is on screen stays as it is, unless it lasts or a photo is being taken.
     */
    private boolean calm() {
        return a.mActionState == 1 && !busy()
                && (waitingSince == 0 || System.currentTimeMillis() - waitingSince < CALM_MS);
    }

    /** Updates the tiles; the result changes when one of them does. */
    private String settings(DeviceController dc) {
        if (icons == null) {
            return "";
        }
        StringBuilder all = new StringBuilder();
        for (Icon i : icons) {
            String raw = nn(setting(dc, i.setting));
            if (i.shown == null || !raw.equals(i.raw)) {
                i.raw = raw;
                i.shown = i.setting != 0 ? Choice.of(i.setting, raw)
                        : Choice.icon(raw.equals("on") ? Glyph.PHOTO : Glyph.PHOTO_OFF, i.label);
            }
            i.on = i.view.isEnabled();
            all.append('|').append(raw).append(i.on ? '+' : '-');
        }
        return all.toString();
    }

    private String setting(DeviceController dc, int id) {
        switch (id) {
            case Choice.AREA: return dc.getAFAreaValue();
            case Choice.TOUCH: return focus.equals("MF") ? "OFF" : dc.getTouchAFValue();
            case Choice.DRIVE: return dc.getDriveValue();
            case Choice.METERING: return dc.getMeteringValue();
            case Choice.QUALITY: return dc.getQualityValue();
            case Choice.WB: return dc.getWBValue();
            case Choice.MOVIE: return dc.getMovieResolutionValue();
            case Choice.STREAM: return dc.getCurrentStreamQuality();
            case Choice.STORAGE: return dc.getFileSaveValue();
            case Choice.FLASH:
                // like the original button: off when the flash is not there
                return nn(dc.getDefaultFlash()).length() == 0 || nn(dc.getFlashStrobeStatus()).equalsIgnoreCase("DETACHED")
                        ? "OFF" : dc.getDefaultFlash();
            case Choice.SIZE: {
                int n = -1;
                try {
                    n = Integer.parseInt(nn(dc.getDefaultResolutionIndex()));
                } catch (NumberFormatException e) {
                    // not received yet
                }
                if (n < 0 || n >= dc.getResolutionMenuItems().size()) {
                    return "";
                }
                DSCResolution size = dc.getResolutionMenuItems().get(n);
                return size.getWidth() + "x" + size.getHeight();
            }
            default: return Review.enabled(a) ? "on" : "off";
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
    public void onClick(final View v) {
        a.hudTimer(7);
        if (busy()) {
            return;
        }
        Icon icon = null;
        for (Icon i : icons) {
            if (i.view == v) {
                icon = i;
            }
        }
        if (leaving != null) {
            return;
        }
        Quick last = quick;
        closeDial();
        closeQuick();
        if (last != null && last.icon == icon) {
            return;
        }
        prepare();
        // the original code hides its list a moment after the answer: not the one that opens now
        a.mHandleTimer.removeMessages(9);
        asked = icon;
        if (last != null) {
            // The original code opens a list only once it knows that the last one is closed.
            // Until then the last strip stays drawn, so that nothing shows between the two.
            leaving = last;
            post(new Runnable() {
                @Override
                public void run() {
                    try {
                        a.onClick(v);
                    } finally {
                        leaving = null;
                        invalidate();
                    }
                }
            });
        } else {
            a.onClick(v);
        }
    }

    // ------------------------------------------------------------------- labels

    /** The letters of the camera's own dial: P, A, S and M. */
    static String modeLabel(String m) {
        return m == null || m.length() == 0 ? "–" : m.toUpperCase(Locale.ENGLISH);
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
        closeQuick();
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
        exact(i.view, l, t, r, b);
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
        int top = g.img.top + (g.land ? Math.round(40 * g.u) : px(6));
        fit(afCancel, g.img.left, top, g.img.right, top + px(48), 1);
        int cx = g.img.centerX();
        int cy = g.img.centerY();
        fit(progress, cx - px(24), cy - px(24), cx + px(24), cy + px(24), 1);
        float u = g.u;
        float side = g.land ? columns() : 4 * u;
        float bottom = g.land ? g.h - g.bar - 2 * u : g.img.bottom - 3 * u;
        dialRect.set(g.img.left + side, bottom - 46 * u, g.img.right - side, bottom);
        reviewRect.set(0, 0, g.img.right, g.land ? g.h : g.ctrlTop);
        if (strip() != null) {
            strip().place();
        }
    }

    /** Width of a column of settings over the image, with its margins. */
    private float columns() {
        return 60 * g.u;
    }

    /** The exposure bar: speed, aperture, scale and ISO, between x and x + w. */
    private void layoutBar(float x, float w, float top, float bottom) {
        float gap = 4 * g.u;
        float[] weight = {118, 80, 188, 118};
        float unit = (w + gap) / 504f;
        for (int i = 0; i < weight.length; i++) {
            params[i + 1].r.set(x, top, x + weight[i] * unit - gap, bottom);
            x += weight[i] * unit;
        }
    }

    /** What the info button leaves over the image. */
    private boolean showSettings() {
        return !g.land || info == 0;
    }

    private boolean showExposure() {
        return !g.land || info < 2;
    }

    private void layoutLand() {
        float u = g.u;
        int gap = px(3);

        // settings: two columns over the sides of the image
        int cw = Math.round(48 * u);
        int margin = Math.round(6 * u);
        float top = 41 * u;
        float step = Math.min((g.h - g.bar - 2 * u - top) / 6f, 56 * u);
        for (int i = 0; i < icons.length; i++) {
            if (!showSettings()) {
                placeIcon(icons[i], 0, 0, 0, 0);
                continue;
            }
            int x = i < 6 ? margin : g.img.right - margin - cw;
            float y = top + i % 6 * step;
            placeIcon(icons[i], x, Math.round(y), x + cw, Math.round(y + step - 5 * u));
        }

        // exposure: the mode at the top, the rest at the bottom
        if (showExposure()) {
            params[0].r.set(8 * u, 6 * u, 46 * u, 34 * u);
            layoutBar(6 * u, g.img.right - 12 * u, g.h - g.bar + 2 * u, g.h - 4 * u);
        } else {
            for (Param p : params) {
                p.r.setEmpty();
            }
        }

        // beside the image: thumbnail, information, release button, movie
        int cx = g.img.right + g.shutterCol / 2;
        int big = Math.min(px(72), g.shutterCol - 2 * gap);
        int cy = g.h / 2;
        exact(shutter, cx - big / 2, cy - big / 2, cx + big / 2, cy + big / 2);
        exact(recStop, cx - big / 2, cy - big / 2, cx + big / 2, cy + big / 2);
        int free = (g.h - big) / 2;
        int small = Math.min(px(52), free * 2 / 5);
        int gy = Math.round(free * 0.28f);
        fit(gallery, cx - small / 2, gy - small / 2, cx + small / 2, gy + small / 2, 1);
        int iy = Math.round(free * 0.72f);
        int ih = Math.min(px(30), free / 4);
        exact(infoButton, cx - big / 3, iy - ih / 2, cx + big / 3, iy + ih / 2);
        int ry = g.h - free / 2;
        exact(camcorder, cx - small / 2, ry - small / 2, cx + small / 2, ry + small / 2);

        int left = Math.round(columns());
        fit(zoom, left, Math.round(top), left + px(70), g.h - g.bar - gap, 0);
        int x = Math.round(54 * u);
        int y0 = Math.round(8 * u);
        int y1 = Math.round(32 * u);
        int used = fit(recTitle, x + px(6), y0, g.img.centerX(), y1, 0);
        fit(recTime, x + used + px(16), y0, g.img.right - left, y1, 0);
    }

    private void layoutPort() {
        float u = g.u;
        int gap = px(3);
        int bottom = g.ctrlTop;
        boolean zoomRow = g.type == 1 && shown(zoom);
        if (zoomRow) {
            int zh = px(48);
            fit(zoom, px(12), bottom - zh, g.w - px(12), bottom, 1);
            bottom -= zh;
        } else {
            fit(zoom, px(12), g.img.bottom - px(120), g.w - px(12), g.img.bottom - px(64), 1);
        }

        float my = (g.strip - 28 * u) / 2f;
        params[0].r.set(8 * u, my, 46 * u, my + 28 * u);
        layoutBar(4 * u, g.w - 8 * u, g.img.bottom + 4 * u, g.img.bottom + g.bar);

        int top = g.img.bottom + g.bar + gap;
        int cols = bottom - top < px(180) ? 6 : 4;
        int rows = (icons.length + cols - 1) / cols;
        float unit = Math.min((bottom - top) / (float) rows, 76 * u);
        float y0 = top + (bottom - top - unit * rows) / 2f;
        float w = (g.w - 2f * gap) / cols;
        float half = gap / 2f + 0.5f * u;
        for (int i = 0; i < icons.length; i++) {
            float x = gap + i % cols * w;
            float y = y0 + i / cols * unit;
            placeIcon(icons[i], Math.round(x + half), Math.round(y + half), Math.round(x + w - half), Math.round(y + unit - half));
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
        exact(infoButton, 0, 0, 0, 0);

        int x = Math.round(54 * u);
        fit(recTitle, x, px(3), g.w / 2, g.strip - px(3), 0);
        fit(recTime, g.w / 2, px(3), g.w - Math.round(48 * u), g.strip - px(3), 2);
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

    /** Text centred on (cx, cy), the same way whatever its letters are. */
    private void centred(Canvas c, String s, float cx, float cy) {
        c.drawText(s, cx, cy - (text.ascent() + text.descent()) / 2f, text);
    }

    private void put(Canvas c, String s, float cx, float cy, float size, int color, float maxWidth) {
        text.setColor(color);
        textFit(s, BOLD, size, maxWidth);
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
        if (g.land) {
            c.drawRect(g.img.right, 0, g.w, g.h, fill);
        } else {
            c.drawRect(0, 0, g.w, g.img.top, fill);
            c.drawRect(0, g.img.bottom, g.w, g.h, fill);
        }
        if (g.land && strip() != null) {
            fill.setColor(0x50000000);
            c.drawRect(g.img, fill);
        }
        if (recording && g.land && shown(recTime)) {
            // the texts of the original app, readable over a bright image
            float u = g.u;
            tmp.set(recTitle.getX() - 6 * u, recTime.getY() - 2 * u,
                    recTime.getX() + recTime.getWidth() * recTime.getScaleX() + 8 * u,
                    recTime.getY() + recTime.getHeight() * recTime.getScaleY() + 2 * u);
            box(c, tmp, DENSE, 3 * u);
        }
        if (showExposure()) {
            drawTop(c);
            if (!g.land || strip() == null) {
                drawBar(c);
            }
        }
    }

    private int color(Param p) {
        // a value that the camera sets itself is greyed, but must stay readable over the image
        return dialId == p.id || pressed == p ? ORANGE : editable(p.id) ? WHITE : g.land ? 0xFFC0C0C6 : GREY;
    }

    /** Mode, photos left, focus. The movie time only shows while recording: see paint(). */
    private void drawTop(Canvas c) {
        float u = g.u;
        RectF m = params[0].r;
        float cy = m.centerY();
        int glass = g.land ? GLASS : TILE;
        int color = color(params[0]);
        box(c, m, glass, 3 * u);
        frame(c, m, color, 1.4f * u, 3 * u);
        put(c, modeLabel(mode), m.centerX(), cy, 19 * u, color, m.width() - 6 * u);

        String n = shotsLabel();
        if (!recording && n.length() > 0) {
            text.setTypeface(REGULAR);
            text.setTextSize(15 * u);
            tmp.set(52 * u, m.top + 2 * u, 68 * u + text.measureText(n), m.bottom - 2 * u);
            box(c, tmp, glass, 3 * u);
            text.setColor(WHITE);
            centred(c, n, tmp.centerX(), cy);
        }
        if (focus.length() > 0) {
            float right = g.img.right - 6 * u;
            tmp.set(right - 34 * u, m.top + 2 * u, right, m.bottom - 2 * u);
            box(c, tmp, glass, 3 * u);
            put(c, focus, tmp.centerX(), cy, 15 * u, focus.equals("MF") ? ORANGE : WHITE, 30 * u);
        }
    }

    private void drawBar(Canvas c) {
        float u = g.u;
        for (int i = 1; i < params.length; i++) {
            Param p = params[i];
            RectF r = p.r;
            boolean sel = dialId == p.id || pressed == p;
            int color = color(p);
            box(c, r, g.land ? BLOCK : TILE, 4 * u);
            frame(c, r, sel ? ORANGE : g.land ? EDGE : LINE, (sel ? 2f : 1.1f) * u, 4 * u);
            if (p.id == EV) {
                // in M the scale is the exposure level indicator, so it stays bright
                drawScale(c, r, !sel && !recording && mode.equalsIgnoreCase("M") ? WHITE : color);
            } else if (p.id == ISO) {
                drawIso(c, r, color);
            } else {
                put(c, label(p.id, value(p.id)), r.centerX(), r.centerY(), 23 * u, color, r.width() - 10 * u);
            }
        }
    }

    private void drawIso(Canvas c, RectF r, int color) {
        float u = g.u;
        float left = r.left + 6 * u;
        tmp.set(left, r.centerY() - 6.5f * u, left + 23 * u, r.centerY() + 6.5f * u);
        box(c, tmp, color, 2 * u);
        put(c, "ISO", tmp.centerX(), tmp.centerY(), 11 * u, BLACK, 21 * u);
        put(c, label(ISO, iso), (tmp.right + r.right) / 2f, r.centerY(), 23 * u, color, r.right - tmp.right - 8 * u);
    }

    /** "-3..2..1..0..1..2..3+" and the marker underneath. */
    private void drawScale(Canvas c, RectF r, int color) {
        float u = g.u;
        boolean mark = editable(EV);
        float left = r.left + 5 * u;
        float right = r.right - (mark ? 24 : 5) * u;
        float mid = (left + right) / 2f;
        float unit = Math.min((right - left) / 7.2f, 30 * u);
        float cy = r.centerY();
        float y = cy - 6 * u;
        text.setTypeface(BOLD);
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
        float v = parseEv(ev);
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
        stroke.setColor(BLACK);
        stroke.setStrokeWidth(k * 0.17f);
        c.drawLine(cx - k * 0.75f, cy + k * 0.75f, cx + k * 0.75f, cy - k * 0.75f, stroke);
        c.drawLine(cx - k * 0.72f, cy - k * 0.38f, cx - k * 0.08f, cy - k * 0.38f, stroke);
        c.drawLine(cx - k * 0.4f, cy - k * 0.7f, cx - k * 0.4f, cy - k * 0.06f, stroke);
        c.drawLine(cx + k * 0.1f, cy + k * 0.45f, cx + k * 0.7f, cy + k * 0.45f, stroke);
    }

    /** A drawing, or one or two lines of text. */
    private void drawChoice(Canvas c, Choice v, float cx, float cy, float width, int color) {
        float u = g.u;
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
        float u = g.u;
        for (Icon i : icons) {
            if (i.view.getVisibility() != View.VISIBLE || i.r.isEmpty() || i.shown == null) {
                continue;
            }
            boolean on = i.on && !recording;
            boolean open = leaving != null ? asked == i : quick != null && quick.icon == i;
            boolean label = !g.land && i.r.height() >= 46 * u && i.r.width() >= 44 * u;
            float cy = i.r.exactCenterY() - (label ? 7 * u : 0);
            int color = open ? ORANGE : !on || i.shown.icon == Glyph.PHOTO_OFF ? DIM : WHITE;
            drawChoice(c, i.shown, i.r.exactCenterX(), cy, i.r.width(), color);
            if (label) {
                text.setColor(on ? GREY : DIM);
                textFit(i.label, REGULAR, 11f * u, i.r.width() * 0.94f);
                c.drawText(i.label, i.r.exactCenterX(), i.r.bottom - 6 * u, text);
            }
            if (open) {
                tmp.set(i.r);
                tmp.inset(u, u);
                frame(c, tmp, ORANGE, 2.2f * u, 4 * u);
            }
        }
        if (g.land) {
            put(c, "INFO", infoButton.getLeft() + infoButton.getWidth() / 2f, infoButton.getTop() + infoButton.getHeight() / 2f,
                    12 * u, info == 0 ? WHITE : ORANGE, infoButton.getWidth());
        }
        if (dialId != 0) {
            drawDial(c);
        }
        if (strip() != null) {
            strip().draw(c);
        }
        if (review != null) {
            drawReview(c);
        }
    }

    // --------------------------------------------------------------------- dial

    /** An odd number of values fits exactly between the arrows, so none is cut in half. */
    private float spacing() {
        float free = dialRect.width() - 2 * arrow();
        int n = (int) (free / (56 * g.u));
        n = n % 2 == 0 ? n - 1 : n;
        return free / Math.max(3, n);
    }

    private float arrow() {
        return 32 * g.u;
    }

    /** The values move under a frame that stays in the middle. */
    private void drawDial(Canvas c) {
        float u = g.u;
        RectF r = dialRect;
        box(c, r, g.land ? 0xB4000000 : 0xD20C0C0E, 5 * u);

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
            textFit(s, i == near ? BOLD : REGULAR, (21f - 5f * dist) * u, sp - 8 * u);
            centred(c, s, x, cy);
        }
        c.restore();
        tmp.set(cx - sp / 2f + u, r.top + 5 * u, cx + sp / 2f - u, r.bottom - 5 * u);
        frame(c, tmp, ORANGE, 1.8f * u, 4 * u);
        frame(c, r, EDGE, 1.1f * u, 5 * u);
        triangle(c, r.left + arrow() / 2f, cy, 12 * u, 180f, near > 0 ? ORANGE : DIM);
        triangle(c, r.right - arrow() / 2f, cy, 12 * u, 0f, near < n - 1 ? ORANGE : DIM);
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
        takeKeys(dialId != 0);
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
        takeKeys(quick != null);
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

    // ------------------------------------------------------------------- strip

    /** The tile that was touched: the list that opens next belongs to it. */
    private Icon asked;
    private Quick quick;
    /** The strip of the last list, while the next one opens. */
    private Quick leaving;

    /** The strip to draw. */
    private Quick strip() {
        return quick != null ? quick : leaving;
    }

    /** A list of the original app, shown as a strip over the bottom of the screen. */
    private final class Quick {
        final Dialog dialog;
        final ListView list;
        final Icon icon;
        final ArrayList<Choice> choices = new ArrayList<Choice>();
        final RectF r = new RectF();
        private int cols = 1;
        private float cw, ch;
        private int down = -1;

        Quick(Dialog dialog, ListView list, Icon icon) {
            this.dialog = dialog;
            this.list = list;
            this.icon = icon;
            for (int i = 0; i < list.getCount(); i++) {
                choices.add(Choice.of(icon.setting, menu(i).getName()));
            }
        }

        private Menu menu(int i) {
            return (Menu) list.getAdapter().getItem(i);
        }

        void place() {
            float u = g.u;
            float left = g.land ? columns() : 4 * u;
            float right = g.land ? g.img.right - columns() : g.w - 4 * u;
            int n = Math.max(1, choices.size());
            int fit = Math.max(1, (int) ((right - left - 8 * u) / (54 * u)));
            int rows = (n + fit - 1) / fit;
            cols = (n + rows - 1) / rows;
            cw = Math.min(78 * u, (right - left - 8 * u) / cols);
            ch = 48 * u;
            float bottom = g.h - 4 * u;
            r.set(left, bottom - 34 * u - rows * ch, right, bottom);
        }

        private void cell(int i, RectF out) {
            float x = r.centerX() - cols * cw / 2f + i % cols * cw;
            float y = r.top + 30 * g.u + i / cols * ch;
            out.set(x + 2 * g.u, y + 2 * g.u, x + cw - 2 * g.u, y + ch - 2 * g.u);
        }

        private int at(float x, float y) {
            for (int i = 0; i < choices.size(); i++) {
                cell(i, tmp);
                tmp.inset(-2 * g.u, -2 * g.u);
                if (tmp.contains(x, y)) {
                    return i;
                }
            }
            return -1;
        }

        private boolean onClose(float x, float y) {
            return x > r.right - 44 * g.u && y < r.top + 32 * g.u;
        }

        void draw(Canvas c) {
            float u = g.u;
            box(c, r, g.land ? 0xEE121214 : 0xFF121214, 5 * u);
            frame(c, r, EDGE, 1.1f * u, 5 * u);
            int chosen = -1;
            for (int i = 0; i < choices.size(); i++) {
                if (menu(i).isSelected()) {
                    chosen = i;
                }
            }
            float y = r.top + 16 * u;
            text.setTextAlign(Paint.Align.LEFT);
            text.setColor(GREY);
            textFit(icon.label, REGULAR, 14 * u, r.width() * 0.4f);
            centred(c, icon.label, r.left + 12 * u, y);
            float x = r.left + 22 * u + text.measureText(icon.label);
            if (chosen >= 0) {
                text.setColor(WHITE);
                String name = choices.get(chosen).name;
                textFit(name, BOLD, 15 * u, r.right - 44 * u - x);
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
                cell(i, tmp);
                boolean on = i == chosen;
                box(c, tmp, on || i == down ? 0xFF3A2610 : 0xFF26262A, 4 * u);
                if (on) {
                    frame(c, tmp, ORANGE, 2.2f * u, 4 * u);
                }
                drawChoice(c, choices.get(i), tmp.centerX(), tmp.centerY(), tmp.width(), WHITE);
            }
        }

        void touch(int action, float x, float y) {
            if (action == MotionEvent.ACTION_DOWN) {
                down = at(x, y);
                if (onClose(x, y)) {
                    closeQuick();
                }
            } else if (action == MotionEvent.ACTION_UP) {
                int i = down;
                down = -1;
                // the original code switches its list off until the camera has answered
                if (i >= 0 && i == at(x, y) && list.isEnabled() && !busy()) {
                    playSoundEffect(android.view.SoundEffectConstants.CLICK);
                    list.getOnItemClickListener().onItemClick(list, null, i, i);
                }
            } else if (action == MotionEvent.ACTION_CANCEL) {
                down = -1;
            }
            invalidate();
        }
    }

    /** Tells when the original code hides or closes its list. */
    private static final class Watch extends View {
        private final ReflexHud hud;
        private final Dialog dialog;

        Watch(ReflexHud hud, Dialog dialog) {
            super(hud.a);
            this.hud = hud;
            this.dialog = dialog;
        }

        @Override
        protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            if (visibility == GONE) {
                hud.quickGone(dialog);
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            hud.quickGone(dialog);
        }
    }

    /**
     * The list has just been filled and is about to show. Its window stays open for the
     * original code, but empty and out of the way: the strip is drawn here.
     */
    private boolean openQuick(Dialog dialog, ListView list) {
        Icon icon = asked;
        asked = null;
        if (icon == null || icon.setting == 0 || list.getCount() == 0 || getWindowToken() == null) {
            return false;
        }
        Quick q = new Quick(dialog, list, icon);
        dialog.setContentView(new Watch(this, dialog));
        Window w = dialog.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(0));
        w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        w.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL);
        w.setWindowAnimations(0);
        w.setLayout(1, 1);
        w.getDecorView().setAlpha(0f);
        quick = q;
        q.place();
        takeKeys(true);
        invalidate();
        return true;
    }

    private void closeQuick() {
        Quick q = quick;
        quick = null;
        if (q != null) {
            takeKeys(dialId != 0);
            q.dialog.dismiss();
            invalidate();
        }
    }

    private void quickGone(Dialog dialog) {
        if (quick != null && quick.dialog == dialog) {
            quick = null;
            takeKeys(dialId != 0);
            invalidate();
        }
    }

    /** The back key closes the ruler or the strip before it leaves the viewfinder. */
    private void takeKeys(boolean on) {
        setFocusableInTouchMode(on);
        if (on) {
            requestFocus();
        } else {
            clearFocus();
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK && (quick != null || dialId != 0)) {
            if (e.getAction() == KeyEvent.ACTION_UP) {
                closeDial();
                closeQuick();
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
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
        float x = e.getX();
        float y = e.getY();
        if (quick != null) {
            return quick.r.contains(x, y);
        }
        return dialId != 0 && dialRect.contains(x, y);
    }

    private Param paramAt(float x, float y) {
        for (Param p : params) {
            float more = (p.id == MODE ? 7 : 2) * g.u;
            if (!p.r.isEmpty() && x >= p.r.left - more && x < p.r.right + more && y >= p.r.top - more && y < p.r.bottom + more) {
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

    private boolean quickTouched;

    private boolean touch(MotionEvent e) {
        if (review != null) {
            return touchReview(e);
        }
        float x = e.getX();
        float y = e.getY();
        if (quickTouched && e.getActionMasked() != MotionEvent.ACTION_DOWN) {
            if (quick != null) {
                quick.touch(e.getActionMasked(), x, y);
            }
            return true;
        }
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                quickTouched = quick != null && quick.r.contains(x, y);
                if (quickTouched) {
                    a.hudTimer(7);
                    quick.touch(MotionEvent.ACTION_DOWN, x, y);
                    return true;
                }
                if (quick != null) {
                    // a tap elsewhere only closes the strip
                    closeQuick();
                    return true;
                }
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

    /** Dark rounded tile, with a frame unless line is 0; orange while pressed. */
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
            if (line == 0 && !down) {
                return;
            }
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
        private final ReflexHud hud;

        Round(ReflexHud hud, float d, int kind) {
            this.hud = hud;
            this.d = d;
            this.kind = kind;
        }

        @Override
        public void draw(Canvas c) {
            boolean down = has(getState(), android.R.attr.state_pressed);
            boolean on = has(getState(), android.R.attr.state_enabled) || kind == REC && hud.calm();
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
