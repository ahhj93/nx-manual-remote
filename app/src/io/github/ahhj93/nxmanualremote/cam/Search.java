package io.github.ahhj93.nxmanualremote.cam;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;

/**
 * What the cameras say to everybody on their network, as UPnP devices do: where their server
 * is, that they were turned, that they leave.
 */
final class Search {
    private static final String GROUP = "239.255.255.250";
    private static final int PORT = 1900;
    /** The cameras before 2014 use this one to share photos. */
    private static final int OLD_PORT = 1901;

    static final class Found {
        final String url;
        /** It answered as an older camera that shares photos. */
        final boolean old;

        Found(String url, boolean old) {
            this.url = url;
            this.old = old;
        }
    }

    interface Listener {
        /** "ssdp:rotationL", "ssdp:byebye"... */
        void announced(String what);
    }

    private Search() {
    }

    /** Asks where the server of this camera is, and waits that long. null when there is no answer. */
    static Found camera(String host, String phone, int ms) {
        int[] ports = {PORT, OLD_PORT};
        DatagramSocket[] sockets = new DatagramSocket[ports.length];
        long end = System.nanoTime() + ms * 1000000L;
        try {
            for (int i = 0; i < ports.length; i++) {
                sockets[i] = new DatagramSocket(new InetSocketAddress(InetAddress.getByName(phone), 0));
                sockets[i].setSoTimeout(100);
                byte[] b = Http.bytes("M-SEARCH * HTTP/1.1\r\nHOST: " + GROUP + ":" + ports[i]
                        + "\r\nMAN: \"ssdp:discover\"\r\nMX: 1\r\nST: ssdp:all\r\n\r\n");
                sockets[i].send(new DatagramPacket(b, b.length, InetAddress.getByName(GROUP), ports[i]));
            }
            DatagramPacket p = new DatagramPacket(new byte[4096], 4096);
            for (int i = 0; System.nanoTime() < end; i = (i + 1) % ports.length) {
                try {
                    p.setLength(4096);
                    sockets[i].receive(p);
                } catch (SocketTimeoutException e) {
                    continue;
                }
                String url = Http.header(text(p), "LOCATION");
                if (host.equals(p.getAddress().getHostAddress()) && url.startsWith("http")) {
                    Log.d("search: " + url + ", asked on port " + ports[i]);
                    return new Found(url, ports[i] == OLD_PORT);
                }
            }
        } catch (IOException e) {
            Log.d("search: " + e);
            Camera.sleep(Math.max(0, (end - System.nanoTime()) / 1000000)); // the caller tries again at once
        } finally {
            for (DatagramSocket s : sockets) {
                if (s != null) {
                    s.close();
                }
            }
        }
        return null;
    }

    private static String text(DatagramPacket p) {
        return Http.utf8(java.util.Arrays.copyOf(p.getData(), p.getLength()));
    }

    /** Hears what this camera announces, until the socket is closed. null when it is not possible. */
    static DatagramSocket listen(final String host, String phone, final String device, final Listener listener) {
        try {
            final MulticastSocket s = new MulticastSocket(null);
            s.setReuseAddress(true);
            s.bind(new InetSocketAddress(PORT));
            // the network of the camera is not the one the phone would choose
            NetworkInterface on = NetworkInterface.getByInetAddress(InetAddress.getByName(phone));
            if (on == null) {
                s.joinGroup(InetAddress.getByName(GROUP));
            } else {
                s.joinGroup(new InetSocketAddress(GROUP, PORT), on);
            }
            Thread t = new Thread("announcements") {
                @Override
                public void run() {
                    DatagramPacket p = new DatagramPacket(new byte[4096], 4096);
                    while (!s.isClosed()) {
                        try {
                            p.setLength(4096);
                            s.receive(p);
                        } catch (IOException e) {
                            if (!s.isClosed()) {
                                Camera.sleep(200);
                            }
                            continue;
                        }
                        String m = text(p);
                        String what = Http.header(m, "NTS");
                        String who = Http.header(m, "USN");
                        if (m.startsWith("NOTIFY") && host.equals(p.getAddress().getHostAddress()) && (device.length() == 0 || who.contains(device))) {
                            listener.announced(what);
                        }
                    }
                }
            };
            t.setDaemon(true);
            t.start();
            return s;
        } catch (IOException e) {
            Log.d("announcements: " + e);
            return null;
        }
    }
}
