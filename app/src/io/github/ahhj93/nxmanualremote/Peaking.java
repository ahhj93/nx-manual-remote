package io.github.ahhj93.nxmanualremote;

import android.graphics.Bitmap;
import android.graphics.Rect;
import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.os.SystemClock;
import io.github.ahhj93.nxmanualremote.cam.Peaks;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Finds what is in focus in the live view. It decodes the stream a second time, on its own
 * thread and without drawing it: the live view does not wait for it, and goes on without
 * it when something fails here. While it is off, nothing is done.
 */
final class Peaking {
    /** Both are called on the thread of the peaking. */
    interface Listener {
        /** The array does not change before taken() is called. */
        void peaks(byte[] mask, int width, int height);

        /** This phone cannot do it. */
        void noPeaks();
    }

    private final Listener listener;
    private volatile Worker worker;
    private volatile int level;

    Peaking(Listener listener) {
        this.listener = listener;
    }

    /** 0: off, or a level of Peaks. */
    synchronized void level(int l) {
        level = l;
        if (l == 0) {
            worker = null; // it ends by itself
        } else if (worker == null) {
            worker = new Worker();
            worker.start();
        }
    }

    /** The mask was copied: the next one can come. */
    void taken() {
        Worker w = worker;
        if (w != null) {
            w.taken = true;
        }
    }

    /** Some images were not given: the next ones make no sense before a complete one. */
    void lost() {
        Worker w = worker;
        if (w != null) {
            w.broken = true;
        }
    }

    /**
     * One image of the stream, which is copied. sps: null unless the image stands alone.
     * empty: the images that make it come out of the decoder, or null.
     */
    void feed(byte[] d, int len, byte[] sps, byte[] pps, int width, int height, byte[][] empty) {
        Worker w = worker;
        if (w != null && (sps != null || !w.broken)) {
            w.give(new Frame(Arrays.copyOf(d, len), sps, pps, null, width, height));
            for (int i = 0; empty != null && i < empty.length && !w.broken; i++) {
                w.give(new Frame(empty[i], null, null, null, width, height));
            }
        }
    }

    /** One image of a series of JPEG images. */
    void feed(Bitmap b) {
        Worker w = worker;
        if (w != null && w.frames.isEmpty()) {
            w.give(new Frame(null, null, null, b, b.getWidth(), b.getHeight()));
        }
    }

    private static final class Frame {
        final byte[] d, sps, pps;
        final Bitmap image;
        final int width, height;

        Frame(byte[] d, byte[] sps, byte[] pps, Bitmap image, int width, int height) {
            this.d = d;
            this.sps = sps;
            this.pps = pps;
            this.image = image;
            this.width = width;
            this.height = height;
        }
    }

    private final class Worker extends Thread {
        /** About one second, with the empty ones. When more images wait, it is too slow and starts again. */
        private static final int WAITING = 90;
        private static final int TRIES = 3;
        /** Without images for this long, the decoder is given back to the phone. */
        private static final int IDLE_MS = 2000;
        /** Time between two searches: at least this, and four times what one needs. */
        private static final int EVERY_MS = 30, REST = 4;
        private static final int REPORT = 300;

        final ArrayBlockingQueue<Frame> frames = new ArrayBlockingQueue<Frame>(WAITING);
        volatile boolean broken = true;
        volatile boolean taken = true;

        private MediaCodec codec;
        private byte[] opened;
        private int fed, blind;
        private final Peaks peaks = new Peaks();
        private byte[] luma = new byte[0];
        private byte[] mask = new byte[0];
        private int[] pixels = new int[0];
        private long next;
        private int count;
        private long spent, found;

        Worker() {
            super("peaking");
        }

        void give(Frame f) {
            broken = !frames.offer(f);
            if (broken) {
                Journal.d("peaking: too slow, starts again");
                frames.clear();
            }
        }

        private boolean running() {
            return worker == this;
        }

        @Override
        public void run() {
            int failures = 0;
            while (running()) {
                try {
                    work();
                } catch (InterruptedException e) {
                    Journal.d("peaking: " + e);
                } catch (IOException e) {
                    Journal.d("peaking: " + e);
                    failures++;
                } catch (RuntimeException e) {
                    Journal.e("peaking", e);
                    failures++;
                } finally {
                    drop();
                }
                broken = true;
                frames.clear();
                if (failures == TRIES && running()) {
                    level(0);
                    listener.noPeaks();
                }
            }
        }

        private void work() throws IOException, InterruptedException {
            Frame f = null;
            long since = SystemClock.elapsedRealtime();
            while (running()) {
                if (f == null) {
                    f = frames.poll(codec == null ? 200 : 8, TimeUnit.MILLISECONDS);
                }
                if (f != null) {
                    since = SystemClock.elapsedRealtime();
                    if (f.image != null) {
                        still(f.image);
                        f = null;
                    } else if (decode(f)) {
                        f = null;
                    }
                } else if (codec != null && SystemClock.elapsedRealtime() - since > IDLE_MS) {
                    drop();
                    broken = true;
                }
                if (codec != null) {
                    output();
                }
            }
        }

        // ------------------------------------------------------------------- decoder

        /** Returns false when the decoder has no room yet. */
        private boolean decode(Frame f) throws IOException {
            if (codec != null && f.sps != null && !Arrays.equals(f.sps, opened)) {
                drop(); // another kind of images
            }
            if (codec == null) {
                if (f.sps == null) {
                    return true;
                }
                open(f);
            }
            int i = codec.dequeueInputBuffer(2000);
            if (i < 0) {
                return false;
            }
            ByteBuffer b = codec.getInputBuffer(i);
            b.clear();
            b.put(f.d, 0, Math.min(b.capacity(), f.d.length));
            codec.queueInputBuffer(i, 0, b.position(), fed++ * 33333L, f.sps != null ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
            return true;
        }

        private void open(Frame f) throws IOException {
            MediaFormat m = MediaFormat.createVideoFormat("video/avc", f.width, f.height);
            m.setByteBuffer("csd-0", LivePlayer.unit(f.sps));
            if (f.pps != null) {
                m.setByteBuffer("csd-1", LivePlayer.unit(f.pps));
            }
            m.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
            codec = create();
            codec.configure(m, null, null, 0);
            codec.start();
            opened = f.sps;
            blind = 0;
            Journal.d("peaking: decoder " + codec.getName());
        }

        /** Rather the decoder of Android: the one of the phone can keep its images to itself. */
        private MediaCodec create() throws IOException {
            for (String name : LivePlayer.ANDROID_DECODERS) {
                try {
                    return MediaCodec.createByCodecName(name);
                } catch (IOException e) {
                    Journal.d("peaking: no " + name);
                } catch (IllegalArgumentException e) {
                    Journal.d("peaking: no " + name);
                }
            }
            return MediaCodec.createDecoderByType("video/avc");
        }

        private void drop() {
            if (codec == null) {
                return;
            }
            MediaCodec c = codec;
            codec = null;
            try {
                c.stop();
            } catch (IllegalStateException e) {
                Journal.d("peaking: " + e);
            } finally {
                c.release();
            }
        }

        /** Looks at the newest image only. */
        private void output() {
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int held = -1;
            while (true) {
                int i = codec.dequeueOutputBuffer(info, held < 0 ? 8000 : 0);
                if (i >= 0) {
                    if (held >= 0) {
                        codec.releaseOutputBuffer(held, false);
                    }
                    held = i;
                } else if (i == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    break;
                }
            }
            if (held < 0) {
                return;
            }
            if (due()) {
                Image image = codec.getOutputImage(held);
                if (image != null) {
                    look(image);
                    image.close();
                } else if (++blind == 10) {
                    throw new IllegalStateException(codec.getName() + " does not show its images");
                }
            }
            codec.releaseOutputBuffer(held, false);
        }

        // ------------------------------------------------------------------- contours

        private boolean due() {
            return taken && SystemClock.elapsedRealtime() >= next;
        }

        private void look(Image image) {
            Image.Plane p = image.getPlanes()[0];
            Rect crop = image.getCropRect();
            int stride = p.getRowStride();
            ByteBuffer b = p.getBuffer();
            int size = b.remaining();
            if (p.getPixelStride() != 1 || size < (crop.bottom - 1) * stride + crop.right) {
                throw new IllegalStateException("brightness: " + size + " bytes, " + p.getPixelStride() + " apart, " + stride + " per line");
            }
            if (luma.length < size) {
                luma = new byte[size];
            }
            b.get(luma, 0, size);
            find(crop.top * stride + crop.left, stride, crop.width(), crop.height());
        }

        private void still(Bitmap b) {
            if (!due()) {
                return;
            }
            int w = b.getWidth();
            int h = b.getHeight();
            if (pixels.length != w * h) {
                pixels = new int[w * h];
                luma = new byte[w * h];
            }
            b.getPixels(pixels, 0, w, 0, 0, w, h);
            for (int i = 0; i < pixels.length; i++) {
                int c = pixels[i];
                luma[i] = (byte) ((c >> 16 & 0xFF) * 77 + (c >> 8 & 0xFF) * 151 + (c & 0xFF) * 28 >> 8);
            }
            find(0, w, w, h);
        }

        private void find(int start, int stride, int w, int h) {
            int l = level;
            if (l == 0) {
                return;
            }
            long t = System.nanoTime();
            int line = (w + 3) & ~3; // as the lines of a Bitmap
            if (mask.length != line * h) {
                mask = new byte[line * h];
            }
            found += peaks.find(luma, start, stride, w, h, l, mask, line) * 10000L / (w * h);
            long us = (System.nanoTime() - t) / 1000;
            next = SystemClock.elapsedRealtime() + Math.max(EVERY_MS - us / 1000, (REST - 1) * us / 1000);
            spent += us;
            if (++count == 1 || count % REPORT == 0) {
                int n = count == 1 ? 1 : REPORT;
                Journal.d("peaking: level " + l + ", " + w + "x" + h + ", " + spent / n + " us each, contours " + found / n + "/10000");
                spent = 0;
                found = 0;
            }
            taken = false;
            listener.peaks(mask, line, h);
        }
    }
}
