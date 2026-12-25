package io.github.ahhj93.nxmanualremote;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

/** Loads small images one after the other, the last asked first: those are on the screen. */
final class Thumbs {
    interface Source {
        /** On the thread of the loader. null when there is none. */
        Bitmap load(Object key, int side);
    }

    private static final class Wish {
        final Object key;
        final Cell cell;
        final int side;

        Wish(Object key, Cell cell, int side) {
            this.key = key;
            this.cell = cell;
            this.side = side;
        }
    }

    /** More than a screen holds. */
    private static final int MOST = 60;

    private final Source source;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LruCache<Object, Bitmap> done = new LruCache<Object, Bitmap>(20 * 1024) {
        @Override
        protected int sizeOf(Object key, Bitmap b) {
            return Math.max(1, b.getByteCount() / 1024);
        }
    };
    private final Set<Object> none = new HashSet<Object>();
    private final ArrayDeque<Wish> wishes = new ArrayDeque<Wish>();
    private boolean closed, paused;

    Thumbs(Source source) {
        this.source = source;
        Thread t = new Thread("thumbs") {
            @Override
            public void run() {
                work();
            }
        };
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    /** The image, or null: the cell then gets it later, if it still shows the same photo. */
    Bitmap get(Object key, Cell cell, int side) {
        Bitmap b = done.get(key);
        synchronized (wishes) {
            if (b == null && !none.contains(key)) {
                wishes.addLast(new Wish(key, cell, side));
                if (wishes.size() > MOST) {
                    wishes.removeFirst();
                }
                wishes.notifyAll();
            }
        }
        return b;
    }

    /** While something more important needs the camera. */
    void pause(boolean yes) {
        synchronized (wishes) {
            paused = yes;
            wishes.notifyAll();
        }
    }

    void close() {
        synchronized (wishes) {
            closed = true;
            wishes.notifyAll();
        }
    }

    private void work() {
        while (true) {
            final Wish w;
            synchronized (wishes) {
                while (!closed && (paused || wishes.isEmpty())) {
                    try {
                        wishes.wait();
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                if (closed) {
                    return;
                }
                w = wishes.pollLast();
            }
            if (w.cell.key != w.key || done.get(w.key) != null) {
                continue; // it shows something else since
            }
            final Bitmap b = source.load(w.key, w.side);
            if (b == null) {
                synchronized (wishes) {
                    none.add(w.key);
                }
                continue;
            }
            done.put(w.key, b);
            main.post(new Runnable() {
                @Override
                public void run() {
                    if (w.cell.key == w.key) {
                        w.cell.image(b);
                    }
                }
            });
        }
    }
}
