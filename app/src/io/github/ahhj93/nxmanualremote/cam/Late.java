package io.github.ahhj93.nxmanualremote.cam;

/**
 * How far the live view is behind. What waits to be read is not seen in the time that an
 * image needs in the decoder: without this the delay can grow and stay, while all looks well.
 */
public final class Late {
    /** Behind for that many images in a row: it does not catch up by itself. */
    private static final int LASTS = 45;
    /** Two images often arrive together, so a few that wait mean nothing. */
    private static final int MANY = 5;
    private static final double FRAME_MS = 1001 / 30.0;

    /** Of an image, and of what waits, both smoothed: a complete image is many times larger than the others. */
    private double size, queue;
    private double sum;
    private int count, lasted;
    private boolean skipping;

    /**
     * An image of the stream was read. bytes: what waits behind it. key: it stands alone.
     * False when it must not be shown, because the ones that wait are newer.
     */
    public boolean take(int length, int bytes, boolean key) {
        size = size == 0 ? length : size + (length - size) / 30;
        queue += (bytes - queue) / 15;
        sum += bytes;
        count++;
        int waiting = (int) (bytes / Math.max(1, size));
        if (skipping) {
            // the next ones make no sense before a complete one
            skipping = !key || waiting >= MANY;
            lasted = 0;
            return !skipping;
        }
        lasted = waiting >= MANY ? lasted + 1 : 0;
        skipping = lasted >= LASTS;
        return !skipping;
    }

    /** Whether take() just began to leave images out. */
    public boolean skips() {
        return skipping;
    }

    /** What waits now, in milliseconds of live view. */
    public int ms() {
        return (int) (queue / Math.max(1, size) * FRAME_MS);
    }

    /** What waited on average since the last call, in milliseconds. */
    public int average() {
        int ms = count == 0 ? 0 : (int) (sum / count / Math.max(1, size) * FRAME_MS);
        sum = 0;
        count = 0;
        return ms;
    }
}
