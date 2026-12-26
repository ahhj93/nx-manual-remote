package io.github.ahhj93.nxmanualremote.cam;

import java.io.IOException;
import java.io.OutputStream;

/** Lets a file go through, and adds its position when it is a photo taken at a known place. */
public final class Tagger extends OutputStream {
    public interface Places {
        /** date: when the photo says it was taken, "2026:12:26 15:28:14" or "". null when nothing is known. */
        Position at(String date);
    }

    private final OutputStream out;
    private final Places places;
    /** The beginning, until there is enough of it. Then null. */
    private byte[] head = new byte[Gps.HEAD];
    private int n;

    public Tagger(OutputStream out, Places places) {
        this.out = out;
        this.places = places;
    }

    @Override
    public void write(int b) throws IOException {
        write(new byte[] {(byte) b}, 0, 1);
    }

    @Override
    public void write(byte[] b, int off, int len) throws IOException {
        if (head != null) {
            int part = Math.min(len, head.length - n);
            System.arraycopy(b, off, head, n, part);
            n += part;
            if (n < head.length) {
                return;
            }
            end();
            off += part;
            len -= part;
        }
        out.write(b, off, len);
    }

    /** To be called when the file is complete. */
    public void end() throws IOException {
        if (head == null) {
            return;
        }
        byte[] h = head;
        head = null;
        byte[] tagged = null;
        try {
            Position p = places.at(new Exif(java.util.Arrays.copyOf(h, n)).date());
            tagged = p == null ? null : Gps.tag(h, n, p);
        } catch (RuntimeException e) {
            Log.d("position: " + e); // the photo as it is
        }
        out.write(tagged == null ? h : tagged, 0, tagged == null ? n : tagged.length);
    }
}
