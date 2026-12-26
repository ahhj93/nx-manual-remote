package io.github.ahhj93.nxmanualremote;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import io.github.ahhj93.nxmanualremote.cam.Album;
import io.github.ahhj93.nxmanualremote.cam.Places;
import io.github.ahhj93.nxmanualremote.cam.Position;
import io.github.ahhj93.nxmanualremote.cam.Push;
import io.github.ahhj93.nxmanualremote.cam.Tagger;
import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import java.util.Locale;

/**
 * Brings files from the camera to the phone, whoever chose them. It belongs to the
 * connection: it goes on when its screen is not shown.
 */
final class Copier implements Push.Listener {
    /** A camera that stops for a moment is asked again. */
    private static final int TURNS = 3;

    interface Watcher {
        /** Main thread. */
        void copying();
    }

    private final Context c;
    private final Places places;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final PowerManager.WakeLock awake;
    private volatile Watcher watcher;
    private volatile boolean running, stop, over;
    /** total: 0 when the camera chooses. */
    private volatile int total, done, failed;
    private volatile String name = "", problem = "";
    private volatile long bytes, size;
    /** Changes each time something is on the phone, or failed. */
    private volatile int results;
    private long told;

    Copier(Context c, Places places) {
        this.c = c;
        this.places = places;
        PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        awake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nxmr:copy");
        awake.setReferenceCounted(false);
    }

    // -------------------------------------------------------------------- for the screen

    void watch(Watcher w) {
        watcher = w;
    }

    void forget(Watcher w) {
        if (watcher == w) {
            watcher = null;
        }
    }

    boolean running() {
        return running;
    }

    /** The camera said that it has nothing more to send. */
    boolean over() {
        return over;
    }

    int total() {
        return total;
    }

    int done() {
        return done;
    }

    int results() {
        return results;
    }

    int failed() {
        return failed;
    }

    String name() {
        return name;
    }

    /** Of the whole copy when its size is known, otherwise of this file: 0 to 1. */
    float progress() {
        float file = size > 0 ? Math.min(1f, bytes / (float) size) : 0;
        return total > 0 ? Math.min(1f, (done + failed + file) / total) : file;
    }

    String problem() {
        return problem;
    }

    private final Runnable tell = new Runnable() {
        @Override
        public void run() {
            Watcher w = watcher;
            if (w != null) {
                w.copying();
            }
        }
    };

    private void changed(boolean now) {
        long t = android.os.SystemClock.elapsedRealtime();
        if (now || t - told > 120) {
            told = t;
            main.post(tell);
        }
    }

    // ------------------------------------------------------------- chosen on the phone

    void copy(final Album album, final List<Album.Item> items) {
        if (running) {
            return;
        }
        running = true;
        stop = false;
        total = items.size();
        done = 0;
        failed = 0;
        problem = "";
        awake.acquire(3 * 3600 * 1000L);
        new Thread("copy") {
            @Override
            public void run() {
                try {
                    album.announce(items.size());
                    for (Album.Item i : items) {
                        if (stop) {
                            break;
                        }
                        if (one(album, i)) {
                            done++;
                        } else if (!stop) {
                            failed++;
                        }
                    }
                } finally {
                    running = false;
                    results++;
                    awake.release();
                    Journal.d("copy: " + done + " of " + total + ", " + failed + " failed" + (stop ? ", stopped" : ""));
                    changed(true);
                }
            }
        }.start();
        changed(true);
    }

    private boolean one(Album album, Album.Item i) {
        for (int turn = 0; turn < TURNS && !stop; turn++) {
            android.os.SystemClock.sleep(turn * 1000);
            begun(i.name, i.size);
            Store.Sink s = null;
            try {
                s = Store.create(c, i.name, i.type);
                Tagger out = tagger(i.name, s);
                album.copy(i, out, new Album.Copying() {
                    @Override
                    public boolean copied(long n) {
                        bytes = n;
                        changed(false);
                        return !stop;
                    }
                });
                out.end();
                s.done();
                return true;
            } catch (IOException e) {
                Journal.d("copy: " + i.name + ", " + e);
                problem = String.valueOf(e.getMessage());
            } catch (RuntimeException e) {
                Journal.e("copy: " + i.name, e);
                problem = String.valueOf(e.getMessage());
            }
            if (s != null) {
                s.cancel();
            }
        }
        return false;
    }

    /** The position the phone had when it took this photo goes into its copy. */
    private Tagger tagger(final String file, Store.Sink s) {
        final boolean wanted = Ui.on(c, Ui.PLACE);
        return new Tagger(s.out, new Tagger.Places() {
            @Override
            public Position at(String date) {
                Position p = wanted ? places.of(file, date) : null;
                if (p != null) {
                    Journal.d("copy: " + file + " with its position");
                }
                return p;
            }
        });
    }

    private void begun(String file, long length) {
        name = file;
        size = length;
        bytes = 0;
        changed(true);
    }

    void stop() {
        stop = true;
    }

    // ------------------------------------------------------------ chosen on the camera

    @Override
    public Push.Target begin(final String file, final long length) throws IOException {
        running = true;
        over = false;
        awake.acquire(3600 * 1000L);
        begun(file, length);
        final Store.Sink s = Store.create(c, file, type(file));
        final Tagger out = tagger(file, s);
        return new Push.Target() {
            @Override
            public OutputStream out() {
                return out;
            }

            @Override
            public void received(long n) {
                bytes = n;
                changed(false);
            }

            @Override
            public void end(boolean complete) throws IOException {
                running = false;
                awake.release();
                if (complete) {
                    out.end();
                    s.done();
                    done++;
                } else {
                    s.cancel();
                    failed++;
                }
                results++;
                changed(true);
            }
        };
    }

    @Override
    public void over(String detail) {
        Journal.d("push over: " + detail);
        over = true;
        changed(true);
    }

    private static String type(String file) {
        String s = file.toLowerCase(Locale.ENGLISH);
        return s.endsWith(".mp4") ? "video/mp4" : s.endsWith(".avi") ? "video/avi" : s.endsWith(".srw") ? "image/x-samsung-srw" : "image/jpeg";
    }
}
