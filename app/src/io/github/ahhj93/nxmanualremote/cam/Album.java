package io.github.ahhj93.nxmanualremote.cam;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.w3c.dom.Element;

/**
 * The photos on the card of a camera in MobileLink mode, which shares them as any UPnP media
 * server does. One request at a time.
 */
public final class Album {
    private static final int PAGE = 100;
    /** Enough for the small image that a JPEG carries. */
    private static final int START_OF_FILE = 96 * 1024;
    private static final int READ_MS = 30000;
    /** The camera may still be reading its card. */
    private static final int TRIES = 5, AGAIN_MS = 1500;

    public static final class Item {
        /** "SAM_0420.JPG" */
        public final String name;
        /** "2026-12-24", with the time when the camera gives it, or "". */
        public final String date;
        /** Bytes, or -1. */
        public final long size;
        public final String type;
        final String url;
        /** A small image of it, or null. */
        final String small;

        Item(String name, String date, long size, String type, String url, String small) {
            this.name = name;
            this.date = date;
            this.size = size;
            this.type = type;
            this.url = url;
            this.small = small;
        }

        public boolean movie() {
            return type.startsWith("video/");
        }
    }

    public interface Listener {
        /** Some more, in the order of the camera. all: there is nothing else. Any thread. */
        void found(List<Item> more, boolean all);

        /** The list could not be read to the end. */
        void failed(String detail);

        void gone(String detail);
    }

    public interface Copying {
        /** False to stop. */
        boolean copied(long bytes);
    }

    private final Contact contact;
    /** Held during each request. */
    private final Object line = new Object();
    private volatile Listener listener;
    private volatile boolean closed;

    public Album(Contact contact) {
        this.contact = contact;
    }

    public String name() {
        return contact.name();
    }

    /** Reads the list, on a thread of its own. */
    public void start(Listener l) {
        listener = l;
        contact.watch(new Contact.Listener() {
            @Override
            public void told(Map<String, String> values) {
            }

            @Override
            public void left(String detail) {
                Listener x = listener;
                if (x != null) {
                    x.gone(detail);
                }
            }
        });
        Thread t = new Thread("album") {
            @Override
            public void run() {
                try {
                    list();
                } catch (IOException e) {
                    fail(e);
                } catch (RuntimeException e) {
                    fail(e);
                }
            }
        };
        t.setDaemon(true);
        t.start();
    }

    private void fail(Exception e) {
        Log.d("album: " + e);
        Listener l = listener;
        if (l != null) {
            l.failed(String.valueOf(e.getMessage()));
        }
    }

    /**
     * Asks the camera for its viewfinder, once it has answered the request before. Takes a
     * while. The contact then goes on without this album; or with it, when this is refused.
     */
    public void change() throws IOException {
        synchronized (line) {
            contact.change(Contact.Mode.VIEWFINDER);
            closed = true;
        }
        listener = null;
    }

    public void close(final boolean goodbye) {
        closed = true;
        listener = null;
        contact.giveUp();
        new Thread("album end") {
            @Override
            public void run() {
                contact.close(goodbye);
            }
        }.start();
    }

    // ------------------------------------------------------------------------- list

    /** The folders can show the same photos sorted in several ways: each is kept once. */
    private void list() throws IOException {
        Set<String> seen = new HashSet<String>();
        ArrayDeque<String> folders = new ArrayDeque<String>();
        folders.add("0");
        seen.add("0");
        int total = 0;
        while (!folders.isEmpty() && !closed) {
            String folder = folders.poll();
            int from = 0;
            while (!closed) {
                Element answer;
                synchronized (line) {
                    if (closed) {
                        return;
                    }
                    answer = browse(folder, from, seen.size() == 1 ? TRIES : 1);
                }
                List<Item> items = new ArrayList<Item>();
                int n = 0;
                String result = Xml.text(answer, "Result");
                if (total == 0) {
                    Log.d("album: folder " + folder + ", " + Xml.text(answer, "TotalMatches") + " in it: "
                            + result.substring(0, Math.min(1500, result.length())).replaceAll("\\s+", " "));
                }
                if (result.length() > 0) {
                    for (Element e : Xml.children(Xml.parse(result))) {
                        n++;
                        if (Xml.name(e).equals("container")) {
                            String id = e.getAttribute("id");
                            if (id.length() > 0 && seen.add(id)) {
                                folders.add(id);
                            }
                        } else if (Xml.name(e).equals("item")) {
                            Item i = item(e);
                            if (i != null && seen.add(i.url)) {
                                items.add(i);
                            }
                        }
                    }
                }
                total += items.size();
                Listener l = listener;
                if (l != null && !items.isEmpty()) {
                    l.found(items, false);
                }
                from += n;
                if (n == 0 || from >= number(Xml.text(answer, "TotalMatches"), n < PAGE ? 0 : Integer.MAX_VALUE)) {
                    break;
                }
            }
        }
        Log.d("album: " + total + " files");
        Listener l = listener;
        if (l != null) {
            l.found(new ArrayList<Item>(), true);
        }
    }

    private Element browse(String folder, int from, int tries) throws IOException {
        while (true) {
            try {
                return contact.call("Browse", READ_MS, "ObjectID", folder, "BrowseFlag", "BrowseDirectChildren", "Filter", "*",
                        "StartingIndex", String.valueOf(from), "RequestedCount", String.valueOf(PAGE), "SortCriteria", "");
            } catch (IOException e) {
                Log.d("album: " + e);
                if (--tries <= 0 || closed) {
                    throw e;
                }
                Camera.sleep(AGAIN_MS);
            }
        }
    }

    /** Each version of a photo is a "res": the largest is the file itself. */
    private static Item item(Element e) {
        String url = null, type = "", small = null;
        long size = -1;
        long largest = -2;
        long smallest = Long.MAX_VALUE;
        for (Element r : Xml.all(e, "res")) {
            String address = Xml.text(r);
            String info = r.getAttribute("protocolInfo");
            String[] parts = info.split(":");
            String mime = parts.length > 2 ? parts[2].toLowerCase(Locale.ENGLISH) : "";
            if (address.length() == 0) {
                continue;
            }
            long bytes = number(r.getAttribute("size"), -1);
            long pixels = pixels(r.getAttribute("resolution"));
            boolean tiny = info.contains("JPEG_TN");
            boolean reduced = tiny || info.contains("JPEG_SM") || info.contains("DLNA.ORG_CI=1");
            long rank = reduced ? -1 : Math.max(bytes, Math.max(pixels, 0));
            if (rank > largest) {
                largest = rank;
                url = address;
                type = mime;
                size = bytes;
            }
            if (mime.startsWith("image/") && (reduced || pixels > 0 && pixels < 1000000)) {
                long weight = tiny ? 0 : pixels > 0 ? pixels : bytes > 0 ? bytes : 1000000;
                if (weight < smallest) {
                    smallest = weight;
                    small = address;
                }
            }
        }
        if (url == null) {
            return null;
        }
        String title = Xml.text(e, "title");
        String file = url.substring(url.lastIndexOf('/') + 1).replaceAll("\\?.*", "");
        String extension = extension(title).length() > 0 ? extension(title) : extension(file).length() > 0 ? extension(file) : extension(type, title);
        String name = title.length() == 0 ? file : extension(title).length() > 0 ? title : title + extension;
        if (type.length() == 0 || type.equals("*")) {
            type = type(name);
        }
        return new Item(name.replaceAll("[\\\\/:*?\"<>|]", "_"), Xml.text(e, "date"), size, type, url, url.equals(small) ? null : small);
    }

    private static String extension(String file) {
        int dot = file.lastIndexOf('.');
        return dot > 0 && file.length() - dot <= 5 && file.substring(dot + 1).matches("[A-Za-z0-9]+") ? file.substring(dot) : "";
    }

    private static String extension(String type, String title) {
        return type.equals("video/mp4") ? ".MP4" : type.startsWith("video/") ? ".AVI" : type.contains("srw") ? ".SRW" : ".JPG";
    }

    static String type(String name) {
        String s = name.toLowerCase(Locale.ENGLISH);
        return s.endsWith(".mp4") ? "video/mp4" : s.endsWith(".avi") ? "video/avi" : s.endsWith(".mov") ? "video/quicktime"
                : s.endsWith(".srw") ? "image/x-samsung-srw" : "image/jpeg";
    }

    private static long pixels(String resolution) {
        String[] s = resolution.split("[xX]");
        return s.length == 2 ? number(s[0], 0) * (long) number(s[1], 0) : 0;
    }

    private static int number(String s, int otherwise) {
        try {
            return (int) Math.min(Integer.MAX_VALUE, Long.parseLong(s.trim()));
        } catch (NumberFormatException e) {
            return otherwise;
        }
    }

    // ------------------------------------------------------------------------ files

    /** A small JPEG of the photo, or null when the camera has none. */
    public byte[] thumbnail(Item i) throws IOException {
        if (i.small != null) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            read(i.small, out, 4 * 1024 * 1024, null);
            return out.toByteArray();
        }
        if (!i.type.equals("image/jpeg")) {
            return null;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        read(i.url, out, START_OF_FILE, null);
        return Photo.inside(out.toByteArray());
    }

    /** How many files will be copied: the camera can show it. */
    public void announce(int files) {
        if (contact.can("SetTotalCopyItems")) {
            try {
                synchronized (line) {
                    contact.call("SetTotalCopyItems", Contact.READ_MS, "TotalNumber", String.valueOf(files));
                }
            } catch (IOException e) {
                Log.d("album: " + e);
            }
        }
    }

    /** Copies the whole file. Returns the number of bytes. */
    public long copy(Item i, OutputStream out, Copying copying) throws IOException {
        long t = System.nanoTime();
        long n = read(i.url, out, Long.MAX_VALUE, copying);
        long ms = Math.max(1, (System.nanoTime() - t) / 1000000);
        Log.d("copied: " + i.name + ", " + n / 1024 + " KB in " + ms + " ms, " + n / ms + " KB/s");
        return n;
    }

    private long read(String url, OutputStream out, long most, Copying copying) throws IOException {
        String[] at = Http.split(url, contact.host, 80);
        synchronized (line) {
            if (closed) {
                throw new IOException("closed");
            }
            Socket s = Http.open(at[0], Integer.parseInt(at[1]), READ_MS);
            try {
                s.getOutputStream().write(Http.bytes("GET " + at[2] + " HTTP/1.0\r\nHost: " + at[0] + ":" + at[1] + "\r\nConnection: close\r\n\r\n"));
                InputStream in = s.getInputStream();
                String head = Http.readHead(in);
                if (Http.status(head) / 100 != 2) {
                    throw new IOException(at[2] + ": HTTP " + Http.status(head));
                }
                long length = Http.length(head);
                byte[] b = new byte[65536];
                long total = 0;
                while (total < most && (length < 0 || total < length)) {
                    int n = in.read(b);
                    if (n < 0) {
                        break;
                    }
                    out.write(b, 0, n);
                    total += n;
                    if (copying != null && !copying.copied(total)) {
                        throw new IOException("stopped");
                    }
                }
                if (total < Math.min(length, most)) {
                    throw new IOException(at[2] + ": " + total + " bytes of " + length);
                }
                return total;
            } finally {
                s.close();
            }
        }
    }
}
