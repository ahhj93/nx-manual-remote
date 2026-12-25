package io.github.ahhj93.nxmanualremote.cam;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Locale;

/** One request per connection on a plain socket: the servers of the camera are very simple. */
public final class Http {
    static final int CONNECT_MS = 4000;
    private static final int MAX = 32 * 1024 * 1024;

    public static final class Reply {
        public final int status;
        /** Status line and headers. */
        public final String head;
        public final byte[] body;

        Reply(int status, String head, byte[] body) {
            this.status = status;
            this.head = head;
            this.body = body;
        }

        public boolean ok() {
            return status / 100 == 2;
        }

        public String header(String name) {
            return Http.header(head, name);
        }

        public String text() {
            return utf8(body);
        }
    }

    private Http() {
    }

    public static Socket open(String host, int port, int readMs) throws IOException {
        Socket s = new Socket();
        try {
            s.setTcpNoDelay(true);
            s.connect(new InetSocketAddress(host, port), CONNECT_MS);
            s.setSoTimeout(readMs);
            return s;
        } catch (IOException e) {
            s.close();
            throw e;
        }
    }

    /** head: everything before the body, without the empty line. */
    static Reply ask(String host, int port, String head, String body, int readMs) throws IOException {
        return ask(open(host, port, readMs), head, body);
    }

    /** The same on a connection that is already open, and that this closes. */
    static Reply ask(Socket s, String head, String body) throws IOException {
        try {
            byte[] h = bytes(head + "\r\n");
            byte[] b = bytes(body);
            byte[] all = new byte[h.length + b.length];
            System.arraycopy(h, 0, all, 0, h.length);
            System.arraycopy(b, 0, all, h.length, b.length);
            s.getOutputStream().write(all);
            s.getOutputStream().flush();
            InputStream in = s.getInputStream();
            String answer = readHead(in);
            boolean empty = head.startsWith("HEAD");
            return new Reply(status(answer), answer, empty ? new byte[0] : readBody(in, (int) Math.min(MAX, length(answer))));
        } finally {
            s.close();
        }
    }

    /** Lines up to the first empty one, separated by \n. */
    public static String readHead(InputStream in) throws IOException {
        StringBuilder b = new StringBuilder();
        for (int c = in.read(); ; c = in.read()) {
            if (c < 0) {
                if (b.length() == 0) {
                    throw new IOException("no answer");
                }
                return b.toString();
            }
            if (c == '\r') {
                continue;
            }
            if (c == '\n' && (b.length() == 0 || b.charAt(b.length() - 1) == '\n')) {
                if (b.length() == 0) {
                    continue;
                }
                return b.toString();
            }
            b.append((char) c);
            if (b.length() > 16384) {
                throw new IOException("answer without end");
            }
        }
    }

    /** length: -1 to read until the other side closes. */
    static byte[] readBody(InputStream in, int length) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(length > 0 ? Math.min(length, MAX) : 4096);
        byte[] buf = new byte[8192];
        int left = length < 0 ? MAX : Math.min(length, MAX);
        while (left > 0) {
            int n = in.read(buf, 0, Math.min(buf.length, left));
            if (n < 0) {
                break;
            }
            out.write(buf, 0, n);
            left -= n;
        }
        return out.toByteArray();
    }

    public static int status(String head) {
        String[] p = head.split("[ \n]", 3);
        try {
            return p.length > 1 && p[0].startsWith("HTTP/") ? Integer.parseInt(p[1].trim()) : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** -1 when it is not known. */
    static long length(String head) {
        try {
            return Long.parseLong(header(head, "Content-Length"));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** "" when it is not there. The camera also writes "Name : value". */
    static String header(String head, String name) {
        for (String line : head.split("\n")) {
            int colon = line.indexOf(':');
            if (colon > 0 && line.substring(0, colon).trim().equalsIgnoreCase(name)) {
                return line.substring(colon + 1).trim();
            }
        }
        return "";
    }

    public static byte[] bytes(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static String utf8(byte[] b) {
        try {
            return new String(b, "UTF-8");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** {host, port, path} of "http://host:port/path". */
    static String[] split(String url, String host, int port) {
        String path = url.trim();
        if (path.toLowerCase(Locale.ENGLISH).startsWith("http://")) {
            path = path.substring(7);
            int slash = path.indexOf('/');
            String place = slash < 0 ? path : path.substring(0, slash);
            path = slash < 0 ? "/" : path.substring(slash);
            int colon = place.indexOf(':');
            host = colon < 0 ? place : place.substring(0, colon);
            try {
                port = colon < 0 ? 80 : Integer.parseInt(place.substring(colon + 1));
            } catch (NumberFormatException e) {
                port = 80;
            }
        }
        return new String[] {host, String.valueOf(port), path.startsWith("/") ? path : "/" + path};
    }
}
