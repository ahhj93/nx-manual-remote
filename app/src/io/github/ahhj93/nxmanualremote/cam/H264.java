package io.github.ahhj93.nxmanualremote.cam;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

/**
 * Looks into the images of an H.264 stream.
 *
 * A decoder may keep several images back in case they come in another order than the one
 * they are shown in, which delays the live view. The header can promise that this never
 * happens: live() adds this promise.
 */
public final class H264 {
    public static final int SLICE = 1, KEY = 5, SPS = 7, PPS = 8;
    /** The most images that a decoder can keep to make others from. */
    static final int ROOM = 16;

    private H264() {
    }

    /** Position of the next start code from i, or len. */
    static int start(byte[] d, int i, int len) {
        for (; i + 3 <= len; i++) {
            if (d[i] == 0 && d[i + 1] == 0 && d[i + 2] == 1) {
                return i;
            }
        }
        return len;
    }

    /** The first unit of this kind, without its start code, or null. */
    public static byte[] unit(byte[] d, int len, int kind) {
        for (int i = start(d, 0, len); i + 3 < len; ) {
            int next = start(d, i + 3, len);
            if ((d[i + 3] & 0x1F) == kind) {
                int end = next;
                while (end > i + 4 && d[end - 1] == 0) {
                    end--; // the start code can have more zeros
                }
                return Arrays.copyOfRange(d, i + 3, end);
            }
            i = next;
        }
        return null;
    }

    /** Whether the image is made from one before it and one after it: it then has to wait. */
    public static boolean waits(byte[] d, int len) {
        for (int i = start(d, 0, len); i + 4 < len; i = start(d, i + 3, len)) {
            int kind = d[i + 3] & 0x1F;
            if (kind == SLICE || kind == KEY) {
                Bits b = new Bits(Arrays.copyOfRange(d, i + 4, Math.min(len, i + 24)));
                b.ue();
                return b.ue() % 5 == 1;
            }
        }
        return false;
    }

    /**
     * The image with its header replaced, everywhere it is: the first image of an NX3000 has
     * it twice, and a decoder believes the last one.
     */
    public static byte[] replace(byte[] d, int len, byte[] sps) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(len + 2 * sps.length);
        int from = 0;
        for (int i = start(d, 0, len); i + 3 < len; ) {
            int next = start(d, i + 3, len);
            if ((d[i + 3] & 0x1F) == SPS) {
                int end = next;
                while (end > i + 4 && d[end - 1] == 0) {
                    end--;
                }
                out.write(d, from, i + 3 - from);
                out.write(sps, 0, sps.length);
                from = end;
            }
            i = next;
        }
        out.write(d, from, len - from);
        return out.toByteArray();
    }

    /** The same header with the promise that no image has to wait. The header itself when it is not understood. */
    public static byte[] live(byte[] sps) {
        return live(sps, false);
    }

    /** roomy: a decoder also takes as much memory as it can, which Nudge needs. */
    public static byte[] live(byte[] sps, boolean roomy) {
        try {
            byte[] out = rewrite(sps, roomy);
            return out == null ? sps : out;
        } catch (RuntimeException e) {
            Log.d("SPS: " + e);
            return sps;
        }
    }

    /** These profiles tell more about the colors. */
    static boolean high(int profile) {
        return profile == 100 || profile == 110 || profile == 122 || profile == 244 || profile == 44 || profile == 83
                || profile == 86 || profile == 118 || profile == 128;
    }

    private static byte[] rewrite(byte[] sps, boolean roomy) {
        Bits in = new Bits(unescape(sps, 1));
        Writer out = new Writer();
        int profile = in.copy(out, 8);
        in.copy(out, 8);
        int level = in.read(8);
        out.write(roomy ? 51 : level, 8); // the lower ones do not allow that much memory
        in.copyUe(out);
        if (high(profile)) {
            int chroma = in.copyUe(out);
            if (chroma == 3) {
                in.copy(out, 1);
            }
            in.copyUe(out);
            in.copyUe(out);
            in.copy(out, 1);
            if (in.copy(out, 1) == 1) {
                return null; // own scaling lists: not worth it
            }
        }
        in.copyUe(out);
        int order = in.copyUe(out);
        if (order == 0) {
            in.copyUe(out);
        } else if (order == 1) {
            in.copy(out, 1);
            in.copyUe(out);
            in.copyUe(out);
            for (int n = in.copyUe(out); n > 0; n--) {
                in.copyUe(out);
            }
        }
        int references = in.ue();
        if (roomy) {
            references = ROOM;
        }
        out.ue(references);
        in.copy(out, 1);
        in.copyUe(out);
        in.copyUe(out);
        if (in.copy(out, 1) == 0) {
            in.copy(out, 1);
        }
        in.copy(out, 1);
        if (in.copy(out, 1) == 1) {
            for (int i = 0; i < 4; i++) {
                in.copyUe(out);
            }
        }
        boolean more = in.read(1) == 1;
        out.write(1, 1);
        boolean limits = false;
        if (more) {
            if (in.copy(out, 1) == 1 && in.copy(out, 8) == 255) {
                in.copy(out, 32);
            }
            if (in.copy(out, 1) == 1) {
                in.copy(out, 1);
            }
            if (in.copy(out, 1) == 1) {
                in.copy(out, 4);
                if (in.copy(out, 1) == 1) {
                    in.copy(out, 24);
                }
            }
            if (in.copy(out, 1) == 1) {
                in.copyUe(out);
                in.copyUe(out);
            }
            if (in.copy(out, 1) == 1) {
                in.copy(out, 32);
                in.copy(out, 32);
                in.copy(out, 1);
            }
            boolean nal = hrd(in, out);
            boolean vcl = hrd(in, out);
            if (nal || vcl) {
                in.copy(out, 1);
            }
            in.copy(out, 1);
            limits = in.read(1) == 1;
        } else {
            out.write(0, 8); // nothing else to say: eight flags
        }
        out.write(1, 1);
        if (limits) {
            in.copy(out, 1);
            for (int i = 0; i < 4; i++) {
                in.copyUe(out);
            }
        } else {
            out.write(1, 1);
            out.ue(0);
            out.ue(0);
            out.ue(16);
            out.ue(16);
        }
        out.ue(0); // no image out of order
        out.ue(Math.max(1, references)); // images to keep
        out.write(1, 1);
        return escape(sps[0], out.bytes());
    }

    private static boolean hrd(Bits in, Writer out) {
        if (in.copy(out, 1) == 0) {
            return false;
        }
        int n = in.copyUe(out) + 1;
        in.copy(out, 8);
        for (int i = 0; i < n; i++) {
            in.copyUe(out);
            in.copyUe(out);
            in.copy(out, 1);
        }
        in.copy(out, 20);
        return true;
    }

    /** Without the 3 that keeps two zeros from looking like a start code. */
    static byte[] unescape(byte[] d, int from) {
        byte[] out = new byte[d.length];
        int n = 0;
        int zeros = 0;
        for (int i = from; i < d.length; i++) {
            if (zeros >= 2 && d[i] == 3) {
                zeros = 0;
                continue;
            }
            zeros = d[i] == 0 ? zeros + 1 : 0;
            out[n++] = d[i];
        }
        return Arrays.copyOf(out, n);
    }

    static byte[] escape(byte first, byte[] d) {
        byte[] out = new byte[d.length * 3 / 2 + 2];
        int n = 0;
        out[n++] = first;
        int zeros = 0;
        for (byte b : d) {
            if (zeros >= 2 && (b & 0xFF) <= 3) {
                out[n++] = 3;
                zeros = 0;
            }
            zeros = b == 0 ? zeros + 1 : 0;
            out[n++] = b;
        }
        return Arrays.copyOf(out, n);
    }

    static final class Bits {
        private final byte[] d;
        private int at;

        Bits(byte[] d) {
            this.d = d;
        }

        int read(int n) {
            int v = 0;
            for (; n > 0; n--, at++) {
                v = v << 1 | d[at >> 3] >> 7 - (at & 7) & 1;
            }
            return v;
        }

        int ue() {
            int zeros = 0;
            while (read(1) == 0) {
                if (++zeros > 31) {
                    throw new IllegalStateException("too long");
                }
            }
            return (1 << zeros) - 1 + read(zeros);
        }

        int copy(Writer out, int n) {
            int v = read(n);
            out.write(v, n);
            return v;
        }

        int copyUe(Writer out) {
            int v = ue();
            out.ue(v);
            return v;
        }
    }

    static final class Writer {
        private byte[] d = new byte[64];
        private int at;

        void write(int v, int n) {
            for (int i = n - 1; i >= 0; i--, at++) {
                if (at >> 3 == d.length) {
                    d = Arrays.copyOf(d, d.length * 2);
                }
                d[at >> 3] |= (v >> i & 1) << 7 - (at & 7);
            }
        }

        void ue(int v) {
            int n = 32 - Integer.numberOfLeadingZeros(v + 1);
            write(0, n - 1);
            write(v + 1, n);
        }

        byte[] bytes() {
            return Arrays.copyOf(d, at + 7 >> 3);
        }
    }
}
