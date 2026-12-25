package io.github.ahhj93.nxmanualremote.cam;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Locale;
import java.util.Map;

/**
 * The photos chosen on the camera, which sends them itself: here the phone is the server.
 */
public final class Push {
    private static final int PORT = 18100;
    private static final int CAMERA_PORT = 8100;
    private static final int READ_MS = 60000;

    public interface Listener {
        /** A file arrives. Returns where to write it. */
        Target begin(String name, long size) throws IOException;

        /** The camera has nothing more to send, or leaves. */
        void over(String detail);
    }

    public interface Target {
        OutputStream out() throws IOException;

        void received(long bytes);

        void end(boolean complete) throws IOException;
    }

    private final Contact contact;
    private volatile Listener listener;
    private volatile ServerSocket server;
    private int port = -1;

    public Push(Contact contact) {
        this.contact = contact;
    }

    /** Takes a moment. Throws when the camera does not accept. */
    public void start(Listener l) throws IOException {
        listener = l;
        final ServerSocket s = new ServerSocket();
        s.setReuseAddress(true);
        s.bind(new InetSocketAddress(PORT), 4);
        server = s;
        Thread t = new Thread("push") {
            @Override
            public void run() {
                while (!s.isClosed()) {
                    try {
                        Socket c = s.accept();
                        try {
                            receive(c);
                        } finally {
                            c.close();
                        }
                    } catch (IOException e) {
                        if (!s.isClosed()) {
                            Log.d("push: " + e);
                            Camera.sleep(100);
                        }
                    } catch (RuntimeException e) {
                        Log.d("push: " + e);
                    }
                }
            }
        };
        t.setDaemon(true);
        t.start();
        try {
            hello();
        } catch (IOException e) {
            s.close();
            throw e;
        }
        contact.watch(new Contact.Listener() {
            @Override
            public void told(Map<String, String> values) {
            }

            @Override
            public void left(String detail) {
                over(detail);
            }
        });
    }

    private void hello() throws IOException {
        IOException why = null;
        for (int turn = 0; turn < 12; turn++) {
            int p = CAMERA_PORT + turn % 4;
            try {
                Http.Reply r = control(p, true);
                Log.d("push: " + r.head.replace('\n', '|'));
                if (r.ok()) {
                    port = p;
                    return;
                } else if (r.status == 401) {
                    throw new Contact.Refused(Contact.Refused.NOT_ALLOWED, "401");
                } else if (r.status == 503) {
                    throw new Contact.Refused(Contact.Refused.OTHER_PHONE, "503");
                }
                why = new IOException("push: HTTP " + r.status);
            } catch (Contact.Refused e) {
                throw e;
            } catch (IOException e) {
                why = e;
            }
            if (turn % 4 == 3) {
                Camera.sleep(1000);
            }
        }
        throw why;
    }

    private Http.Reply control(int p, boolean alive) throws IOException {
        return Http.ask(contact.host, p, "HEAD /sp/control HTTP/1.1\r\nHost: " + contact.host + ":" + p + "\r\nUser-Agent: SEC_SP_" + contact.id
                + "\r\nData-Server : " + contact.phone + ":" + PORT + "\r\nData-Port : " + PORT + "\r\nNTS : " + (alive ? "alive" : "byebye")
                + "\r\nHOST-PNumber : none\r\nAccess-Method : manual\r\n", "", READ_MS);
    }

    private void receive(Socket c) throws IOException {
        c.setSoTimeout(READ_MS);
        InputStream in = c.getInputStream();
        OutputStream out = c.getOutputStream();
        String head = Http.readHead(in);
        Log.d("push: " + head.replace('\n', '|'));
        String first = head.split("\n")[0].trim();
        String name = "";
        for (String word : first.split(" ")) {
            if (word.toUpperCase(Locale.ENGLISH).contains("DCIM")) {
                name = word.substring(word.lastIndexOf('/') + 1).replaceAll("[\\\\:*?\"<>|]", "_");
            }
        }
        long size = Http.length(head);
        String request = (Http.header(head, "Command") + " " + Http.header(head, "Request")).toLowerCase(Locale.ENGLISH);
        if (request.contains("getout") || request.contains("bye")) {
            out.write(Http.bytes("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nSub-ErrorCode: 0\r\n\r\n"));
            over("camera:" + request);
            return;
        }
        Listener l = listener;
        if (name.length() == 0 || size < 0 || l == null) {
            out.write(Http.bytes("HTTP/1.1 500 Internal Server Error\r\nContent-Length: 0\r\nSub-ErrorCode: 2501\r\n\r\n"));
            return;
        }
        Target target = l.begin(name, size);
        boolean complete = false;
        try {
            OutputStream file = target.out();
            out.write(Http.bytes("HTTP/1.1 100 Continue\r\n\r\n"));
            out.flush();
            byte[] b = new byte[65536];
            long total = 0;
            while (total < size) {
                int n = in.read(b, 0, (int) Math.min(b.length, size - total));
                if (n < 0) {
                    throw new IOException(name + ": " + total + " bytes of " + size);
                }
                file.write(b, 0, n);
                total += n;
                target.received(total);
            }
            complete = true;
        } finally {
            target.end(complete);
        }
        out.write(Http.bytes("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nSub-ErrorCode: 0\r\n\r\n"));
        out.flush();
        Log.d("push: received " + name + ", " + size / 1024 + " KB");
    }

    private void over(String detail) {
        Listener l = listener;
        if (l != null) {
            l.over(detail);
        }
    }

    public void close(final boolean goodbye) {
        listener = null;
        new Thread("push end") {
            @Override
            public void run() {
                try {
                    if (server != null) {
                        server.close();
                    }
                    if (goodbye && port > 0) {
                        control(port, false);
                    }
                } catch (IOException e) {
                    Log.d("push: " + e);
                }
                contact.close(goodbye);
            }
        }.start();
    }
}
