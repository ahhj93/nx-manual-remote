package io.github.ahhj93.nxmanualremote.cam;

import java.util.Arrays;

/**
 * Finds the contours that are in focus in the brightness of an image.
 *
 * A strong contour is not always a sharp one. So the step over two pixels is compared with
 * the whole difference over seven: a sharp contour makes nearly all of it at once, a blurred
 * one only a part, whatever the contrast is.
 */
public final class Peaks {
    /** From the strictest to the most generous. */
    public static final int LOW = 1, NORMAL = 2, HIGH = 3;

    private static final int REACH = 3;
    /** The smallest step, in general and in tenths of the usual one of the image, which is its noise. */
    private static final int[] STEP = {0, 32, 22, 14};
    private static final int[] OVER_NOISE = {0, 60, 45, 35};
    /** The share of the whole difference that the step must make, in percent. */
    private static final int[] SHARE = {0, 72, 60, 50};

    private byte[] hits = new byte[0];
    private final int[] steps = new int[256];

    /**
     * Writes 255 in out for each pixel of a sharp contour and 0 for the others.
     *
     * @param y the brightness, from start, one byte per pixel and stride bytes per line
     * @return how many pixels are on a contour
     */
    public int find(byte[] y, int start, int stride, int width, int height, int level, byte[] out, int outStride) {
        int step = Math.max(STEP[level], OVER_NOISE[level] * usual(y, start, stride, width, height) / 10);
        int share = SHARE[level];
        if (hits.length != width * height) {
            hits = new byte[width * height];
        } else {
            Arrays.fill(hits, (byte) 0);
        }
        for (int v = REACH; v < height - REACH; v++) {
            int i = start + v * stride + REACH;
            int o = v * width + REACH;
            for (int u = REACH; u < width - REACH; u++, i++, o++) {
                int across = Math.abs((y[i + 1] & 0xFF) - (y[i - 1] & 0xFF));
                int down = Math.abs((y[i + stride] & 0xFF) - (y[i - stride] & 0xFF));
                if (across >= step && across * 100 >= share * difference(y, i, 1)
                        || down >= step && down * 100 >= share * difference(y, i, stride)) {
                    hits[o] = 1;
                }
            }
        }
        // a contour goes on over several pixels, noise does not
        int n = 0;
        Arrays.fill(out, (byte) 0);
        for (int v = REACH; v < height - REACH; v++) {
            int o = v * width + REACH;
            for (int u = REACH; u < width - REACH; u++, o++) {
                if (hits[o] != 0 && around(o, width) >= 6) {
                    out[v * outStride + u] = (byte) 255;
                    n++;
                }
            }
        }
        return n;
    }

    /** The step that half of the pixels do not reach. One line out of four is enough to know. */
    private int usual(byte[] y, int start, int stride, int width, int height) {
        Arrays.fill(steps, 0);
        int n = 0;
        for (int v = height / 8; v < height * 7 / 8; v += 4) {
            int i = start + v * stride;
            for (int u = 1; u < width - 1; u++) {
                steps[Math.abs((y[i + u + 1] & 0xFF) - (y[i + u - 1] & 0xFF))]++;
                n++;
            }
        }
        int step = 0;
        for (int left = n / 2; step < 255 && left > steps[step]; step++) {
            left -= steps[step];
        }
        return step;
    }

    /** The marked pixels of the 5 x 5 around this one. */
    private int around(int o, int width) {
        int n = 0;
        for (int line = o - 2 * width; line <= o + 2 * width; line += width) {
            n += hits[line - 2] + hits[line - 1] + hits[line] + hits[line + 1] + hits[line + 2];
        }
        return n;
    }

    private static int difference(byte[] y, int i, int step) {
        int low = 255;
        int high = 0;
        for (int k = i - REACH * step; k <= i + REACH * step; k += step) {
            int v = y[k] & 0xFF;
            low = Math.min(low, v);
            high = Math.max(high, v);
        }
        return high - low;
    }
}
