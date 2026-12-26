package io.github.ahhj93.nxmanualremote.cam;

import java.util.Arrays;

/**
 * Makes a decoder give an image out at once. The one of Android always keeps two: it only
 * looks for what it can show when a new image comes, and decides it one image later. So two
 * images of a few bytes follow each one of the camera. They say that nothing changed, and
 * no other image is made from them.
 *
 * They need room in the decoder, see H264.live(). It is used up when complete images are
 * rare: then only one follows until the next complete image, and one image is kept.
 */
public final class Nudge {
    /** How many follow each image, at most. */
    public static final int COUNT = 2;

    private final int frameBits, order, orderBits, blocks;
    private final boolean zeroDeltas;
    /** Their own settings, of the simplest kind. Two of them, as this tells one image from the next. */
    private final int[] ids = new int[COUNT];
    private final byte[][] settings = new byte[COUNT][];
    /** Images since the last complete one. */
    private int since;

    private Nudge(H264.Bits sps, int pps) {
        int profile = sps.read(8);
        sps.read(16);
        int set = sps.ue();
        if (H264.high(profile)) {
            int chroma = sps.ue();
            if (chroma == 3 && sps.read(1) == 1) {
                throw new IllegalStateException("separate colors");
            }
            sps.ue();
            sps.ue();
            sps.read(1);
            if (sps.read(1) == 1) {
                throw new IllegalStateException("own scaling lists");
            }
        }
        frameBits = sps.ue() + 4;
        order = sps.ue();
        orderBits = order == 0 ? sps.ue() + 4 : 0;
        zeroDeltas = order == 1 && sps.read(1) == 1;
        if (order == 1) {
            sps.ue();
            sps.ue();
            for (int n = sps.ue(); n > 0; n--) {
                sps.ue();
            }
        }
        sps.ue();
        sps.read(1);
        blocks = (sps.ue() + 1) * (sps.ue() + 1);
        if (sps.read(1) == 0) {
            throw new IllegalStateException("fields");
        }
        for (int i = 0; i < COUNT; i++) {
            ids[i] = (pps + 1 + i) % 256;
            H264.Writer w = new H264.Writer();
            w.ue(ids[i]);
            w.ue(set);
            w.write(0, 2); // no arithmetic coding, no order of the fields
            w.ue(0); // one group
            w.ue(0); // one image to copy from
            w.ue(0);
            w.write(0, 3); // no weights
            w.ue(0);
            w.ue(0);
            w.ue(0);
            w.write(4, 3); // whether to smooth the edges is told, nothing else is special
            w.write(1, 1);
            settings[i] = H264.escape((byte) 0x68, w.bytes());
        }
    }

    /** sps, pps: the headers of the stream, without start code. null when they are too special. */
    public static Nudge of(byte[] sps, byte[] pps) {
        try {
            return new Nudge(new H264.Bits(H264.unescape(sps, 1)), pps == null ? 0 : new H264.Bits(H264.unescape(pps, 1)).ue());
        } catch (RuntimeException e) {
            Log.d("nudge: " + e);
            return null;
        }
    }

    /** What to give after this image. null when it is not understood. */
    public byte[][] after(byte[] d, int len) {
        for (int i = H264.start(d, 0, len); i + 4 < len; i = H264.start(d, i + 3, len)) {
            int kind = d[i + 3] & 0x1F;
            if (kind != H264.SLICE && kind != H264.KEY) {
                continue;
            }
            try {
                H264.Bits b = new H264.Bits(H264.unescape(Arrays.copyOfRange(d, i + 3, Math.min(len, i + 40)), 1));
                b.ue();
                b.ue();
                b.ue();
                int frame = b.read(frameBits);
                if (kind == H264.KEY) {
                    b.ue();
                }
                int lsb = order == 0 ? b.read(orderBits) : 0;
                boolean copied = (d[i + 3] & 0x60) != 0; // others are made from it
                since = kind == H264.KEY ? 0 : since + 1;
                byte[][] all = new byte[since < H264.ROOM - 1 ? COUNT : 1][];
                for (int n = 0; n < all.length; n++) {
                    all[n] = one(n, (frame + (copied ? 1 : 0)) & (1 << frameBits) - 1, (lsb + 1) & (1 << orderBits) - 1);
                }
                return all;
            } catch (RuntimeException e) {
                Log.d("nudge: " + e);
                return null;
            }
        }
        return null;
    }

    private byte[] one(int n, int frame, int lsb) {
        H264.Writer w = new H264.Writer();
        w.ue(0);
        w.ue(0); // made from the image before
        w.ue(ids[n]);
        w.write(frame, frameBits);
        if (order == 0) {
            w.write(lsb, orderBits);
        } else if (order == 1 && !zeroDeltas) {
            w.ue(0);
        }
        w.write(0, 2); // copies from the last image
        w.ue(0);
        w.ue(1); // its edges are smooth already
        w.ue(blocks); // nothing changed in all of them
        w.write(1, 1);
        byte[] slice = H264.escape((byte) 0x01, w.bytes());
        byte[] set = settings[n];
        byte[] out = new byte[8 + set.length + slice.length];
        out[3] = 1;
        System.arraycopy(set, 0, out, 4, set.length);
        out[7 + set.length] = 1;
        System.arraycopy(slice, 0, out, 8 + set.length, slice.length);
        return out;
    }
}
