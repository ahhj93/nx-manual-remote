package io.github.ahhj93.nxmanualremote.cam;

import java.io.IOException;
import java.io.InputStream;

/**
 * Takes the images out of the live view, an AVI file without end. The sizes of its RIFF
 * and LIST blocks are 0, so it goes into them and only trusts those of the others.
 */
public final class AviReader {
    private static final int MAX = 4 * 1024 * 1024;

    private final InputStream in;
    private final byte[] head = new byte[8];
    private byte[] data = new byte[128 * 1024];
    /** A byte read too far, or -1. */
    private int ahead = -1;
    private String codec = "";
    private int width, height;
    /** Bytes skipped to find an image again after damaged data. */
    private long skipped;

    public AviReader(InputStream in) {
        this.in = in;
    }

    /** "H264", "MJPG"... once the first image is there. */
    public String codec() {
        return codec;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public long skipped() {
        return skipped;
    }

    /** The last image, valid until the next one is read. */
    public byte[] data() {
        return data;
    }

    /** Reads the next image. Returns its length, or -1 at the end. */
    public int next() throws IOException {
        while (true) {
            if (!fill(head, 0, 8)) {
                return -1;
            }
            while (!known()) {
                // damaged data: move on until something makes sense again
                System.arraycopy(head, 1, head, 0, 7);
                if (!fill(head, 7, 1)) {
                    return -1;
                }
                skipped++;
            }
            int size = le32(head, 4);
            if (is("RIFF") || is("LIST")) {
                if (!fill(head, 0, 4)) {
                    return -1;
                }
                continue;
            }
            if (data.length < size) {
                data = new byte[Math.max(size, Math.min(MAX, data.length * 2))];
            }
            if (!fill(data, 0, size)) {
                return -1;
            }
            if (size % 2 == 1) {
                // blocks are aligned on two bytes, if the camera does it
                int c = in.read();
                ahead = c == 0 ? -1 : c;
            }
            if (is("strh") && size >= 8) {
                codec = ascii(data, 4).toUpperCase(java.util.Locale.ENGLISH);
            } else if (is("strf") && size >= 20 && width == 0) {
                width = le32(data, 4);
                height = Math.abs(le32(data, 8));
            } else if (image() && size > 0) {
                return size;
            }
        }
    }

    private boolean image() {
        return head[0] >= '0' && head[0] <= '9' && head[1] >= '0' && head[1] <= '9' && head[2] == 'd'
                && (head[3] == 'c' || head[3] == 'b');
    }

    /** Whether the 8 bytes look like the start of a block. */
    private boolean known() {
        if (is("RIFF") || is("LIST")) {
            return true;
        }
        for (int i = 0; i < 4; i++) {
            if (head[i] < ' ' || head[i] > 'z') {
                return false;
            }
        }
        int size = le32(head, 4);
        return size >= 0 && size <= MAX && (image() || is("JUNK") || is("avih") || is("strh") || is("strf") || is("strd") || is("strn")
                || is("vprp") || is("idx1") || is("INFO") || is("ISFT") || head[2] == 'w' && head[3] == 'b' || head[2] == 't' && head[3] == 'x');
    }

    private boolean is(String s) {
        return head[0] == s.charAt(0) && head[1] == s.charAt(1) && head[2] == s.charAt(2) && head[3] == s.charAt(3);
    }

    private boolean fill(byte[] b, int off, int len) throws IOException {
        if (len > 0 && ahead >= 0) {
            b[off++] = (byte) ahead;
            ahead = -1;
            len--;
        }
        while (len > 0) {
            int n = in.read(b, off, len);
            if (n < 0) {
                return false;
            }
            off += n;
            len -= n;
        }
        return true;
    }

    private static String ascii(byte[] b, int at) {
        StringBuilder s = new StringBuilder();
        for (int i = at; i < at + 4; i++) {
            if (b[i] > ' ') {
                s.append((char) b[i]);
            }
        }
        return s.toString();
    }

    private static int le32(byte[] b, int i) {
        return b[i] & 0xFF | (b[i + 1] & 0xFF) << 8 | (b[i + 2] & 0xFF) << 16 | (b[i + 3] & 0xFF) << 24;
    }
}
