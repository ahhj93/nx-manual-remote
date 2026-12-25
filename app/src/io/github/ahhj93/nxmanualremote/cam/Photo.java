package io.github.ahhj93.nxmanualremote.cam;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.util.Locale;

/** A JPEG read from the camera after it was taken. */
public final class Photo {
    private static final int MAX = 40 * 1024 * 1024;
    private static final int READ_MS = 4000;
    /** The live view only comes back after the photo. */
    private static final long LIMIT_MS = 25000;

    /** "SAM_8842.JPG" */
    public final String name;
    public final byte[] data;
    /** Degrees to turn it clockwise. */
    public final int rotation;

    private Photo(String name, byte[] data) {
        this.name = name;
        this.data = data;
        this.rotation = rotation(data);
    }

    /** small: this camera only sends a small copy. */
    static Photo download(String url, boolean small) throws IOException {
        long end = System.nanoTime() + LIMIT_MS * 1000000;
        IOException last = null;
        // the camera needs a moment to write the file
        for (int round = 0; round < 6 && System.nanoTime() < end; round++) {
            Camera.sleep(round * 600);
            for (String address : addresses(url, small)) {
                try {
                    return read(address, end);
                } catch (IOException e) {
                    Log.d("photo: " + e.getMessage());
                    last = last == null ? e : last; // the first address is the one to name
                }
            }
        }
        throw last == null ? new IOException("no photo") : last;
    }

    /** With RAW + JPEG the camera can name the RAW file, which it never sends. */
    static String[] addresses(String url, boolean small) {
        int dot = url.lastIndexOf('.');
        if (dot > url.lastIndexOf('/') && url.substring(dot + 1).equalsIgnoreCase("SRW")) {
            return new String[] {url.substring(0, dot + 1) + (url.endsWith("srw") ? "jpg" : "JPG")};
        }
        return small ? new String[] {url + "_SM", url} : new String[] {url, url + "_SM"};
    }

    private static Photo read(String address, long end) throws IOException {
        String[] at = Http.split(address, "", 80);
        String name = at[2].substring(at[2].lastIndexOf('/') + 1);
        Socket s = Http.open(at[0], Integer.parseInt(at[1]), READ_MS);
        try {
            s.getOutputStream().write(Http.bytes("GET " + at[2] + " HTTP/1.0\r\nHost: " + at[0] + ":" + at[1] + "\r\nConnection: close\r\n\r\n"));
            InputStream in = s.getInputStream();
            String head = Http.readHead(in);
            if (Http.status(head) / 100 != 2) {
                throw new IOException(name + ": HTTP " + Http.status(head));
            }
            int length = (int) Math.min(MAX, Http.length(head));
            ByteArrayOutputStream out = new ByteArrayOutputStream(length > 0 && length < MAX ? length : 1 << 20);
            byte[] buf = new byte[32768];
            long t = System.nanoTime();
            for (int n = in.read(buf); n >= 0; n = in.read(buf)) {
                out.write(buf, 0, n);
                if (out.size() == length) {
                    break;
                }
                if (out.size() > MAX || System.nanoTime() > end) {
                    throw new IOException(name + ": too slow, " + out.size() / 1024 + " KB");
                }
            }
            byte[] d = out.toByteArray();
            Log.d("photo: " + name + ", " + d.length / 1024 + " KB in " + (System.nanoTime() - t) / 1000000 + " ms");
            if (length > 0 && d.length < length) {
                throw new IOException(name + ": " + d.length + " bytes of " + length);
            }
            if (d.length < 4 || d[0] != (byte) 0xFF || d[1] != (byte) 0xD8) {
                throw new IOException(name + ": not a JPEG");
            }
            String file = name.toUpperCase(Locale.ENGLISH);
            // the photo itself stays in the camera: its copy does not take its name
            return new Photo(file.endsWith("_SM") ? file.replaceAll("(\\.[A-Z]+)?_SM$", "") + "_SMALL.JPG" : file, d);
        } finally {
            s.close();
        }
    }

    /** The small JPEG that a JPEG carries in its first bytes, or null. */
    static byte[] inside(byte[] d) {
        for (int i = 4; i + 3 < d.length; i++) {
            if (d[i] == (byte) 0xFF && d[i + 1] == (byte) 0xD8 && d[i + 2] == (byte) 0xFF) {
                for (int j = i + 3; j + 1 < d.length; j++) {
                    if (d[j] == (byte) 0xFF && d[j + 1] == (byte) 0xD9) {
                        return java.util.Arrays.copyOfRange(d, i, j + 2);
                    }
                }
                return null;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------- orientation

    static int rotation(byte[] d) {
        int p = 2;
        while (p + 18 < d.length && d[p] == (byte) 0xFF && (d[p + 1] & 0xFF) >= 0xE0) {
            if (d[p + 1] == (byte) 0xE1 && d[p + 4] == 'E' && d[p + 5] == 'x') {
                return tiff(d, p + 10);
            }
            p += 2 + u16(d, p + 2, false);
        }
        return 0;
    }

    /** The orientation of the TIFF header at t. */
    private static int tiff(byte[] d, int t) {
        if (t + 8 > d.length) {
            return 0;
        }
        boolean little = d[t] == 'I';
        long first = little ? u16(d, t + 4, true) | (long) u16(d, t + 6, true) << 16 : (long) u16(d, t + 4, false) << 16 | u16(d, t + 6, false);
        if (first < 8 || t + first + 2 > d.length) {
            return 0;
        }
        int p = t + (int) first;
        int n = u16(d, p, little);
        p += 2;
        for (int i = 0; i < n && p + 12 <= d.length; i++, p += 12) {
            if (u16(d, p, little) == 0x112) {
                int v = u16(d, p + 8, little);
                return v == 3 ? 180 : v == 6 ? 90 : v == 8 ? 270 : 0;
            }
        }
        return 0;
    }

    private static int u16(byte[] d, int i, boolean little) {
        return little ? (d[i + 1] & 0xFF) << 8 | d[i] & 0xFF : (d[i] & 0xFF) << 8 | d[i + 1] & 0xFF;
    }
}
