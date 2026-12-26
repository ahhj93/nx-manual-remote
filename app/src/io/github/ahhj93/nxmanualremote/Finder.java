package io.github.ahhj93.nxmanualremote;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.media.ThumbnailUtils;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import io.github.ahhj93.nxmanualremote.cam.Aim;
import io.github.ahhj93.nxmanualremote.cam.Camera;
import io.github.ahhj93.nxmanualremote.cam.Setting;
import java.util.List;

/** The viewfinder: the live image, the contours in focus over it, then FinderView. */
public final class Finder extends Activity implements Link.Screen, Link.Watcher, FinderView.Host, LivePlayer.Listener, Peaking.Listener,
        SurfaceHolder.Callback {
    private static final int TICK_MS = 10000;
    private static final int LEAVE_MS = 2500;

    private final Handler main = new Handler(Looper.getMainLooper());
    private Link link;
    private Camera camera;
    private LivePlayer player;
    private Peaking peaking;
    private PeakingView peaks;
    private SurfaceView surface;
    private FinderView view;
    private final int[] size = {640, 480};
    /** Left, top, right and bottom of the photo in the live view, from 0 to 1. */
    private final float[] part = {0, 0, 1, 1};
    private boolean started;
    private long backAt;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            camera.keepListening();
            main.postDelayed(this, TICK_MS);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        link = Link.get(this);
        camera = link.camera();
        if (camera == null) {
            finish();
            return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        peaking = new Peaking(this);
        player = new LivePlayer(this, camera, this, peaking);
        surface = new SurfaceView(this);
        surface.getHolder().addCallback(this);
        peaks = new PeakingView(this);
        view = new FinderView(this, this);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BLACK);
        surface.setVisibility(View.GONE); // until its size is known
        root.addView(surface, new FrameLayout.LayoutParams(1, 1));
        root.addView(peaks, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        root.addView(view, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);
        view.camera(camera);
        peaking.level(peaking());
        player.start();
        link.watch(this, true);
        lastPhoto();
        String notice = link.notice();
        if (notice.length() > 0) {
            view.say(notice);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (camera != null) {
            link.show(this);
            main.postDelayed(tick, TICK_MS);
            link.locator().watch(new Runnable() {
                @Override
                public void run() {
                    view.invalidate();
                }
            });
            view.refresh();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        main.removeCallbacks(tick);
        if (camera != null) {
            link.locator().watch(null);
            link.hide(this);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (camera != null) {
            player.close();
            peaking.level(0);
            link.watch(this, false);
            link.hide(this);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
    }

    // ---------------------------------------------------------------------------- keys

    @Override
    public void onBackPressed() {
        if (view != null && view.back()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (view != null && now - backAt > LEAVE_MS) {
            backAt = now;
            view.say(Ui.tr("Encore une fois pour quitter le viseur", "Once more to leave the viewfinder"));
            return;
        }
        player.close();
        link.quit();
        finish();
    }

    private boolean isRelease(int key) {
        return view != null && (key == KeyEvent.KEYCODE_CAMERA
                || (key == KeyEvent.KEYCODE_VOLUME_UP || key == KeyEvent.KEYCODE_VOLUME_DOWN) && Ui.on(this, Ui.VOLUME));
    }

    @Override
    public boolean onKeyDown(int key, KeyEvent e) {
        if (isRelease(key)) {
            if (e.getRepeatCount() == 0) {
                view.press();
            }
            return true;
        }
        return super.onKeyDown(key, e);
    }

    @Override
    public boolean onKeyUp(int key, KeyEvent e) {
        if (isRelease(key)) {
            view.letGo(!e.isCanceled());
            return true;
        }
        return super.onKeyUp(key, e);
    }

    // ------------------------------------------------------------------------- picture

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        player.show(holder.getSurface());
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int w, int h) {
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        player.show(null);
        peaks.clear();
    }

    @Override
    public void place(RectF stream, RectF photo, Matrix enlarged, int degrees) {
        peaks.place(stream, photo, enlarged, degrees);
        part[0] = (photo.left - stream.left) / stream.width();
        part[1] = (photo.top - stream.top) / stream.height();
        part[2] = (photo.right - stream.left) / stream.width();
        part[3] = (photo.bottom - stream.top) / stream.height();
        RectF r = new RectF();
        enlarged.mapRect(r, stream);
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) surface.getLayoutParams();
        int left = Math.round(r.left);
        int top = Math.round(r.top);
        int w = Math.round(r.right) - left;
        int h = Math.round(r.bottom) - top;
        // only what is on the screen grows, not the images behind it
        final int fixedWidth = Math.round(stream.width());
        final int fixedHeight = Math.round(stream.height());
        player.turn(degrees);
        if (p.width == w && p.height == h && p.leftMargin == left && p.topMargin == top) {
            return;
        }
        final FrameLayout.LayoutParams q = new FrameLayout.LayoutParams(w, h);
        // before Android 7, a new size only counts together with a new place, where 0 and -1 are the same
        boolean still = Build.VERSION.SDK_INT < 24 && p.leftMargin == left && p.topMargin == top;
        q.leftMargin = still ? left - 2 : left;
        q.topMargin = top;
        // this is called while the views are being laid out
        main.post(new Runnable() {
            @Override
            public void run() {
                surface.getHolder().setFixedSize(fixedWidth, fixedHeight);
                surface.setLayoutParams(q);
                surface.setVisibility(View.VISIBLE);
            }
        });
    }

    @Override
    public int peaking() {
        return Ui.options(this).getInt(Ui.PEAKING, 0);
    }

    @Override
    public void peaking(int level) {
        Ui.options(this).edit().putInt(Ui.PEAKING, level).apply();
        peaking.level(level);
        if (level == 0) {
            peaks.clear();
        }
    }

    @Override
    public void look(float x, float y, final FinderView.Seen then) {
        final long t = SystemClock.elapsedRealtime();
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) surface.getLayoutParams();
        final float across = (x - p.leftMargin) / p.width;
        final float down = (y - p.topMargin) / p.height;
        Glimpse.take(surface, main, new Glimpse.Listener() {
            @Override
            public void glimpse(int[] pixels, int width, int height) {
                if (pixels == null) {
                    then.seen(false);
                    return;
                }
                int[] seen = Aim.look(pixels, width, height, part, across, down);
                Journal.d("aim: contrast " + seen[0] + ", brightness " + seen[1] + ", in " + (SystemClock.elapsedRealtime() - t) + " ms");
                then.seen(seen[0] < Aim.POOR);
            }
        });
    }

    @Override
    public Locator.Fix fix() {
        return link.locator().fix();
    }

    /** From the peaking. */
    @Override
    public void peaks(final byte[] mask, final int width, final int height) {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (peaking() > 0 && player.on()) {
                    peaks.show(mask, width, height);
                }
                peaking.taken();
            }
        });
    }

    /** From the peaking. */
    @Override
    public void noPeaks() {
        main.post(new Runnable() {
            @Override
            public void run() {
                peaking(0);
                view.say(Ui.tr("Le peaking ne marche pas sur ce téléphone", "Focus peaking does not work on this phone"));
            }
        });
    }

    @Override
    public int[] streamSize() {
        return size;
    }

    @Override
    public boolean live() {
        return player.on();
    }

    @Override
    public String stats() {
        return player.stats();
    }

    /** From the player. */
    @Override
    public void live(final boolean on) {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (size[0] != player.width() || size[1] != player.height()) {
                    size[0] = player.width();
                    size[1] = player.height();
                    view.resized();
                }
                if (!on) {
                    peaks.clear();
                }
                if (on && !started) {
                    started = true;
                    camera.settle();
                    link.live();
                    streamSetting();
                }
                view.refresh();
            }
        });
    }

    /** From the player. */
    @Override
    public void stuck() {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (!isFinishing() && link.camera() == camera && link.step() == Link.Step.READY && !link.restart()) {
                    view.say(Link.noImage());
                }
            }
        });
    }

    /** The camera can start with the small stream: the large one is better, unless the small one was chosen. */
    private void streamSetting() {
        String wanted = Ui.options(this).getString("stream", "high");
        List<String> all = camera.state().values(Setting.STREAM);
        if (all.contains(wanted) && !camera.value(Setting.STREAM).equals(wanted)) {
            camera.set(Setting.STREAM, wanted);
        }
    }

    // ----------------------------------------------------------------------- connection

    @Override
    public void link() {
        if (link.step() != Link.Step.READY || link.camera() != camera) {
            finish();
        }
    }

    @Override
    public void changed() {
        view.refresh();
    }

    /** Any thread. */
    @Override
    public void reopen() {
        player.reopen();
    }

    /** Any thread. */
    @Override
    public void liveView(boolean allowed) {
        player.allow(allowed);
    }

    @Override
    public void photo(Link.Review review) {
        view.photo(review);
    }

    @Override
    public void failed(Camera.Problem problem) {
        view.failed(problem);
    }

    // --------------------------------------------------------------------------- photos

    private void lastPhoto() {
        new Thread("last photo") {
            @Override
            public void run() {
                List<Store.Item> items = Store.list(Finder.this);
                if (items.isEmpty()) {
                    return;
                }
                Bitmap b = Store.load(Finder.this, items.get(0), 200, 200, true);
                final Bitmap small = b == null ? null : ThumbnailUtils.extractThumbnail(b, 200, 200);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (small != null) {
                            view.thumbnail(small);
                        }
                    }
                });
            }
        }.start();
    }

    @Override
    public boolean hasCard() {
        return link.switches();
    }

    /** The photos on the card: the camera has to leave its viewfinder. */
    @Override
    public void openCard() {
        player.close();
        link.change();
    }

    @Override
    public void openPhotos() {
        boolean some = false;
        for (Store.Item i : Store.list(this)) {
            some |= !i.movie;
        }
        if (!some) {
            view.say(Ui.tr("Aucune photo gardée sur le téléphone (tuile Stockage)", "No photo kept on the phone (Storage tile)"));
        } else {
            startActivity(new Intent(this, Viewer.class));
        }
    }
}
