package io.github.ahhj93.nxmanualremote.cam;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;

/** A very small server for what the camera tells by itself: its mode, its events. */
final class Callback {
    interface Listener {
        void received(String method, String body);
    }

    private final ServerSocket server;
    private final Listener listener;
    private volatile boolean closed;

    /** Takes the port, or any other one when it is not free. */
    Callback(int port, String name, Listener listener) throws IOException {
        this.listener = listener;
        ServerSocket s = new ServerSocket();
        s.setReuseAddress(true);
        try {
            s.bind(new InetSocketAddress(port));
        } catch (IOException e) {
            s.close();
            s = new ServerSocket(0);
        }
        server = s;
        Thread t = new Thread(name) {
            @Override
            public void run() {
                loop();
            }
        };
        t.setDaemon(true);
        t.start();
    }

    int port() {
        return server.getLocalPort();
    }

    void close() {
        closed = true;
        try {
            server.close();
        } catch (IOException e) {
            Log.d("callback: " + e);
        }
    }

    private void loop() {
        while (!closed) {
            try {
                Socket s = server.accept();
                try {
                    s.setSoTimeout(3000);
                    InputStream in = s.getInputStream();
                    String head = Http.readHead(in);
                    int length = Http.length(head);
                    String body = Http.utf8(Http.readBody(in, Math.max(0, length)));
                    s.getOutputStream().write(Http.bytes("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"));
                    s.getOutputStream().flush();
                    if (!closed) {
                        listener.received(head.split(" ", 2)[0], body);
                    }
                } finally {
                    s.close();
                }
            } catch (IOException e) {
                if (!closed) {
                    Log.d("callback: " + e);
                }
            } catch (RuntimeException e) {
                Log.d("callback: " + e);
            }
        }
    }
}
