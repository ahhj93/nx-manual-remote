package io.github.ahhj93.nxmanualremote.cam;

import java.util.Locale;

/** What a JPEG says about how it was taken. Never fails: a value that is not there is "" or 0. */
final class Exif {
    private static final int ORIENTATION = 0x112, MORE = 0x8769, EXPOSURE = 0x829A, APERTURE = 0x829D, ISO = 0x8827, DATE = 0x9003, PLACE = 0x8825;

    private final byte[] d;
    /** Where the TIFF header is, or -1. */
    private int t = -1;
    private boolean little;
    /** The image was reached without finding any. */
    private boolean none;

    Exif(byte[] jpeg) {
        d = jpeg;
        int p = 2;
        while (p + 18 < d.length && d[p] == (byte) 0xFF && (d[p + 1] & 0xFF) >= 0xE0) {
            if (d[p + 1] == (byte) 0xE1 && d[p + 4] == 'E' && d[p + 5] == 'x') {
                t = p + 10;
                little = d[t] == 'I';
                return;
            }
            p += 2 + ((d[p + 2] & 0xFF) << 8 | d[p + 3] & 0xFF);
        }
        none = p + 18 < d.length;
    }

    /** Degrees to turn the photo clockwise. */
    int rotation() {
        int e = entry(first(), ORIENTATION);
        int v = e < 0 ? 0 : u16(e + 8);
        return v == 3 ? 180 : v == 6 ? 90 : v == 8 ? 270 : 0;
    }

    /** "1/125", "0.5" or "13", as in the list of the speeds. */
    String shutter() {
        double s = value(EXPOSURE);
        if (s <= 0) {
            return "";
        }
        // 1/4 is the longest one that is written this way
        return s < 0.29 ? "1/" + Math.round(1 / s) : tenths(s);
    }

    /** "F4.0" or "F11" */
    String aperture() {
        double f = value(APERTURE);
        return f <= 0 ? "" : f < 9.95 ? "F" + String.format(Locale.ENGLISH, "%.1f", f) : "F" + Math.round(f);
    }

    String iso() {
        int e = entry(more(), ISO);
        int v = e < 0 ? 0 : u16(e + 2) == 4 ? (int) u32(e + 8) : u16(e + 8);
        return v <= 0 || v == 0xFFFF ? "" : String.valueOf(v);
    }

    /** When it was taken, "2026:12:26 15:28:14", or "". */
    String date() {
        int e = entry(more(), DATE);
        long at = e < 0 ? -1 : t + u32(e + 8);
        if (at < 0 || at + 19 > d.length) {
            return "";
        }
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 19; i++) {
            s.append((char) (d[(int) at + i] & 0x7F));
        }
        return s.toString().matches("\\d{4}(:\\d\\d){2} \\d\\d(:\\d\\d){2}") ? s.toString() : "";
    }

    /** Where it was taken, or null. */
    Position place() {
        int e = entry(first(), PLACE);
        long list = e < 0 ? 0 : u32(e + 8);
        double latitude = angle(entry(list, 2));
        double longitude = angle(entry(list, 4));
        if (Double.isNaN(latitude) || Double.isNaN(longitude)) {
            return null;
        }
        return new Position(is(entry(list, 1), 'S') ? -latitude : latitude, is(entry(list, 3), 'W') ? -longitude : longitude,
                Double.NaN, Double.NaN, 0);
    }

    private boolean is(int e, char c) {
        return e >= 0 && d[e + 8] == c;
    }

    private double angle(int e) {
        long at = e < 0 || u32(e + 4) != 3 ? -1 : t + u32(e + 8);
        if (at < 0 || at + 24 > d.length) {
            return Double.NaN;
        }
        int i = (int) at;
        return ratio(i) + ratio(i + 8) / 60 + ratio(i + 16) / 3600;
    }

    private static String tenths(double v) {
        return String.format(Locale.ENGLISH, "%.1f", v).replace(".0", "");
    }

    // -------------------------------------------------------------------------- TIFF

    /** Where the block starts, or -1. */
    int start() {
        return t;
    }

    /** For sure: the photo says nothing of itself. */
    boolean none() {
        return none;
    }

    boolean little() {
        return little;
    }

    /** How many values the first list has. */
    int count() {
        long list = first();
        return list < 8 || t + list + 2 > d.length ? 0 : u16(t + (int) list);
    }

    /** Where its value i is. */
    int entry(int i) {
        return t + (int) first() + 2 + 12 * i;
    }

    /** The list after it, or 0. */
    long next() {
        int e = entry(count());
        return count() == 0 || e + 4 > d.length ? 0 : u32(e);
    }

    private long first() {
        return t < 0 || t + 8 > d.length ? 0 : u32(t + 4);
    }

    /** The second list, where the exposure is. */
    private long more() {
        int e = entry(first(), MORE);
        return e < 0 ? 0 : u32(e + 8);
    }

    /** Where this entry of the list at this offset starts, or -1. */
    private int entry(long list, int tag) {
        if (list < 8 || t + list + 2 > d.length) {
            return -1;
        }
        int p = t + (int) list;
        int n = u16(p);
        p += 2;
        for (int i = 0; i < n && p + 12 <= d.length; i++, p += 12) {
            if (u16(p) == tag) {
                return p;
            }
        }
        return -1;
    }

    private double value(int tag) {
        int e = entry(more(), tag);
        long at = e < 0 ? -1 : t + u32(e + 8);
        return at < 0 || at + 8 > d.length ? 0 : ratio((int) at);
    }

    private double ratio(int i) {
        long under = u32(i + 4);
        return under == 0 ? 0 : (double) u32(i) / under;
    }

    int u16(int i) {
        int a = d[i] & 0xFF;
        int b = d[i + 1] & 0xFF;
        return little ? b << 8 | a : a << 8 | b;
    }

    private long u32(int i) {
        long a = u16(i);
        long b = u16(i + 2);
        return little ? b << 16 | a : a << 16 | b;
    }
}
