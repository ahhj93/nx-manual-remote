package io.github.ahhj93.nxmanualremote.cam;

import java.util.Arrays;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Writes a position into a JPEG, without touching the image.
 *
 * Nothing moves in the block that says how the photo was taken, as some of its values
 * point to others: a new list with the position is added at its end, with a new copy of the
 * first list that leads to it.
 */
public final class Gps {
    /** Every photo grows by this, so that a copy can still be compared with the one on the card. */
    public static final int ADDED = 640;
    /** The first bytes of a photo that are enough. */
    static final int HEAD = 65535 + 64;

    private static final int POINTER = 0x8825, BYTE = 1, ASCII = 2, LONG = 4, RATIONAL = 5;

    private final byte[] d;
    private final boolean little;
    /** Where the block starts, and where the next value goes. */
    private final int tiff;
    private int at, more;

    private Gps(byte[] d, boolean little, int tiff, int at) {
        this.d = d;
        this.little = little;
        this.tiff = tiff;
        this.at = at;
    }

    /** Where a photo says it was taken, or null. */
    public static Position of(byte[] jpeg) {
        return new Exif(jpeg).place();
    }

    /**
     * The first len bytes of a photo with the position. null when it has one already, or no
     * room for it.
     */
    public static byte[] tag(byte[] jpeg, int len, Position p) {
        if (len < 4 || jpeg[0] != (byte) 0xFF || jpeg[1] != (byte) 0xD8) {
            return null;
        }
        Exif x = new Exif(jpeg.length == len ? jpeg : Arrays.copyOf(jpeg, len));
        if (x.place() != null) {
            return null;
        }
        if (x.start() < 0) {
            return x.none() ? fresh(jpeg, len, p) : null;
        }
        int tiff = x.start();
        int size = (jpeg[tiff - 8] & 0xFF) << 8 | jpeg[tiff - 7] & 0xFF;
        int end = tiff - 8 + size;
        if (end > len || size + ADDED > 65535) {
            return null;
        }
        byte[] out = new byte[len + ADDED];
        System.arraycopy(jpeg, 0, out, 0, end);
        System.arraycopy(jpeg, end, out, end + ADDED, len - end);
        out[tiff - 8] = (byte) (size + ADDED >> 8);
        out[tiff - 7] = (byte) (size + ADDED);
        // the lists start at an even place
        Gps g = new Gps(out, x.little(), tiff, end + (end - tiff & 1));
        return g.write(x, p) ? out : null;
    }

    /** For a photo that says nothing of itself. */
    private static byte[] fresh(byte[] jpeg, int len, Position p) {
        byte[] out = new byte[len + ADDED];
        System.arraycopy(jpeg, 0, out, 0, 2);
        System.arraycopy(jpeg, 2, out, 2 + ADDED, len - 2);
        byte[] head = {(byte) 0xFF, (byte) 0xE1, (byte) (ADDED - 2 >> 8), (byte) (ADDED - 2), 'E', 'x', 'i', 'f', 0, 0, 'I', 'I', 42, 0};
        System.arraycopy(head, 0, out, 2, head.length);
        Gps g = new Gps(out, true, 12, 20);
        return g.write(null, p) ? out : null;
    }

    private boolean write(Exif x, Position p) {
        int start = at;
        int n = x == null ? 0 : x.count();
        // a photo has about fifteen values in its first list: with many more there is no room
        if (n > 24) {
            return false;
        }
        u32(tiff + 4, at - tiff);
        int count = at;
        at += 2;
        int written = 0;
        int pointer = -1;
        for (int i = 0; i <= n; i++) {
            int e = i < n ? x.entry(i) : -1;
            int tag = e < 0 ? 0x10000 : x.u16(e);
            if (pointer < 0 && tag >= POINTER) {
                pointer = at;
                at += 12;
                written++;
            }
            if (e >= 0 && tag != POINTER) {
                System.arraycopy(d, e, d, at, 12);
                at += 12;
                written++;
            }
        }
        u16(count, written);
        u32(at, x == null ? 0 : x.next());
        at += 4;
        entry(pointer, POINTER, LONG, 1);
        u32(pointer + 8, at - tiff);
        place(p);
        return at - start < ADDED - 1;
    }

    private void place(Position p) {
        boolean high = !Double.isNaN(p.altitude);
        boolean error = p.error > 0;
        int n = 8 + (high ? 2 : 0) + (error ? 1 : 0);
        u16(at, n);
        int e = at + 2;
        more = e + 12 * n + 4;
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.ENGLISH);
        c.setTimeInMillis(p.time);

        entry(e, 0, BYTE, 4);
        d[e + 8] = 2;
        d[e + 9] = 3;
        e = text(e + 12, 1, p.latitude < 0 ? "S" : "N");
        e = angle(e, 2, p.latitude);
        e = text(e, 3, p.longitude < 0 ? "W" : "E");
        e = angle(e, 4, p.longitude);
        if (high) {
            entry(e, 5, BYTE, 1);
            d[e + 8] = (byte) (p.altitude < 0 ? 1 : 0);
            e = ratios(e + 12, 6, 10, Math.round(Math.abs(p.altitude) * 10));
        }
        e = ratios(e, 7, 1, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), c.get(Calendar.SECOND));
        e = text(e, 0x12, "WGS-84");
        e = text(e, 0x1D, String.format(Locale.ENGLISH, "%04d:%02d:%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH)));
        if (error) {
            ratios(e, 0x1F, 10, Math.round(p.error * 10));
        }
        at = more;
    }

    /** Degrees, minutes and seconds, to a ten-thousandth of a second. */
    private int angle(int e, int tag, double degrees) {
        long v = Math.round(Math.abs(degrees) * 36000000);
        entry(e, tag, RATIONAL, 3);
        u32(e + 8, more - tiff);
        ratio(v / 36000000, 1);
        ratio(v / 600000 % 60, 1);
        ratio(v % 600000, 10000);
        return e + 12;
    }

    private int ratios(int e, int tag, int under, long... over) {
        entry(e, tag, RATIONAL, over.length);
        u32(e + 8, more - tiff);
        for (long v : over) {
            ratio(v, under);
        }
        return e + 12;
    }

    private int text(int e, int tag, String s) {
        entry(e, tag, ASCII, s.length() + 1);
        int to = e + 8;
        if (s.length() > 3) {
            to = more;
            u32(e + 8, more - tiff);
            more += s.length() + 2 & ~1;
        }
        for (int i = 0; i < s.length(); i++) {
            d[to + i] = (byte) s.charAt(i);
        }
        return e + 12;
    }

    private void ratio(long over, long under) {
        u32(more, over);
        u32(more + 4, under);
        more += 8;
    }

    private void entry(int e, int tag, int type, int n) {
        u16(e, tag);
        u16(e + 2, type);
        u32(e + 4, n);
    }

    private void u16(int i, int v) {
        d[i + (little ? 0 : 1)] = (byte) v;
        d[i + (little ? 1 : 0)] = (byte) (v >> 8);
    }

    private void u32(int i, long v) {
        u16(i + (little ? 0 : 2), (int) (v & 0xFFFF));
        u16(i + (little ? 2 : 0), (int) (v >> 16 & 0xFFFF));
    }
}
