package io.github.ahhj93.nxmanualremote.cam;

import java.io.IOException;
import java.net.Socket;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.w3c.dom.Element;

/**
 * The first exchange with a camera, the same in all its modes: which mode it is in, whether
 * it allows this phone, and what it can do. Then the commands. See docs/PROTOCOL.md.
 */
public final class Contact {
    private static final String SERVICE = "urn:schemas-upnp-org:service:ContentDirectory:1";
    private static final int MODE_PORT = 7788;
    static final int UPNP_PORT = 7676;
    static final int READ_MS = 15000;
    /** A camera takes a while to start its server, and its owner to press a button. */
    private static final int START_MS = 45000, PAIRING_MS = 60000;
    /** Nobody refuses that fast: the camera wants another greeting, or is still asking. */
    private static final int QUICK_MS = 1500;

    /** The names a phone can take, by family of cameras. */
    private static final String RECENT = "SEC_RVF_ML_", VIEWFINDER = "SEC_RVF_", ALBUM = "SEC_DSC_";

    public enum Mode {
        /** Remote Viewfinder. */
        VIEWFINDER,
        /** MobileLink: the phone chooses the photos. */
        ALBUM,
        /** MobileLink too, but they are chosen on the camera. */
        PUSH
    }

    /** While connecting. */
    public interface Progress {
        void waitingForPermission();
    }

    interface Leaving {
        void left(String mode);
    }

    /** Why the camera could not be reached. */
    public static final class Refused extends IOException {
        public static final int OTHER_MODE = 1, NOT_ALLOWED = 2, OTHER_PHONE = 3;
        public final int reason;

        Refused(int reason, String detail) {
            super(detail);
            this.reason = reason;
        }
    }

    /** The camera answered with an error. */
    static final class Fault extends IOException {
        final int status, code;

        Fault(int status, int code, String detail) {
            super(detail);
            this.status = status;
            this.code = code;
        }
    }

    final String host;
    final String phone;
    final String id;
    /** Arguments of each action the camera declares. */
    private final Map<String, List<String>> actions = new LinkedHashMap<String, List<String>>();
    private String control = "/smp_4_";
    private String events = "/smp_5_";
    private String name = "";
    private String device = "";
    private Mode mode;
    /** It has a server for its modes, which also wants to hear goodbye. */
    private boolean talks;

    private Callback modeServer;
    private volatile Leaving leaving;
    private volatile String operation = "", described = "";

    private Contact(String host, String phone, String id) {
        this.host = host;
        this.phone = phone;
        this.id = id;
    }

    /**
     * Takes a few seconds, or as long as the owner needs to allow the phone.
     *
     * @param id looks like a MAC address, always the same for this phone
     */
    public static Contact open(String host, String phone, String id, Progress progress) throws IOException {
        Contact c = new Contact(host, phone, id);
        try {
            c.hello(3);
            if (c.mode != Mode.PUSH) {
                c.describe(progress);
            }
            return c;
        } catch (IOException e) {
            c.close(false);
            throw e;
        } catch (RuntimeException e) {
            c.close(false);
            throw new IOException(e.toString());
        }
    }

    /** Quick, to know whether a camera is there. Throws when it is not. */
    public static void probe(String host) throws IOException {
        try {
            Http.open(host, MODE_PORT, 1000).close();
        } catch (IOException e) {
            Http.open(host, UPNP_PORT, 1000).close(); // the older ones only have this one
        }
    }

    // ------------------------------------------------------------------------- mode

    private String knock(boolean alive) throws IOException {
        return Http.ask(host, MODE_PORT, "HEAD /mode/control HTTP/1.1\r\nUser-Agent: SEC_MODE_" + id
                + "\r\nConnection: Close\r\nNTS : " + (alive ? "alive" : "byebye") + "\r\nContent-Length: 0\r\nHOST-Mac : " + id
                + "\r\nHOST-Address : " + phone + "\r\nHOST-port : " + MODE_PORT + "\r\nHOST-PNumber : none"
                + "\r\nAccess-Method : manual\r\nCALLBACK: <http://" + phone + ":" + (modeServer == null ? 7789 : modeServer.port())
                + "/eventCallback>\r\n", "", READ_MS).head;
    }

    /** Asks for the mode. The older cameras have nothing to answer with. */
    private void hello(int turns) throws IOException {
        if (modeServer == null) {
            modeServer = new Callback(7789, "mode", new Callback.Listener() {
                @Override
                public void received(String method, String body) {
                    heard(body);
                }
            });
        }
        String head = null;
        for (int turn = 0; head == null; turn++) {
            try {
                head = knock(true);
            } catch (IOException e) {
                // its server starts a moment after its network
                Log.d("hello: " + e);
                if (turn + 1 >= turns) {
                    return;
                }
                Camera.sleep(700);
            }
        }
        talks = true;
        Log.d("hello: " + head.replace('\n', '|'));
        String now = Http.header(head, "Operation-Mode");
        String url = Http.header(head, "Default-URL");
        if (now.length() > 0) {
            operation = now;
        }
        if (url.startsWith("http")) {
            described = url;
        }
        // the camera calls back when its server is ready
        long end = System.nanoTime() + 6000000000L;
        synchronized (this) {
            while (described.length() == 0 && System.nanoTime() < end && mode(operation) != Mode.PUSH) {
                try {
                    wait(200);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    end = 0;
                }
            }
        }
        mode = mode(operation);
        if (mode == null && operation.length() > 0) {
            throw new Refused(Refused.OTHER_MODE, operation);
        }
    }

    private void heard(String body) {
        Log.d("mode: " + body);
        String now = tag(body, "CurrentMode");
        synchronized (this) {
            if (now.length() > 0) {
                operation = now;
            }
            String url = tag(body, "DescriptionURL");
            if (url.startsWith("http")) {
                described = url;
            }
            notifyAll();
        }
        Leaving l = leaving;
        if (l != null && now.length() > 0 && mode(now) != mode) {
            l.left("mode " + now);
        }
    }

    /** The value of a tag, whatever the case of its name. */
    private static String tag(String xml, String name) {
        int i = xml.toLowerCase(Locale.ENGLISH).indexOf("<" + name.toLowerCase(Locale.ENGLISH) + ">");
        return i < 0 ? "" : Camera.between(xml.substring(i), ">", "<");
    }

    private static Mode mode(String operation) {
        String s = operation.toUpperCase(Locale.ENGLISH);
        return s.contains("RVF") ? Mode.VIEWFINDER : s.contains("MOBILELINK") ? Mode.ALBUM : s.contains("SELECTIVEPUSH") ? Mode.PUSH : null;
    }

    // ------------------------------------------------------------------ description

    private void describe(Progress progress) throws IOException {
        long start = System.nanoTime();
        boolean album = mode == Mode.ALBUM;
        String[] greetings = talks ? new String[] {RECENT, VIEWFINDER, ALBUM} : new String[] {VIEWFINDER, RECENT, ALBUM};
        int greeting = 0;
        int refusals = 0;
        Http.Reply r = null;
        while (r == null) {
            boolean late = System.nanoTime() - start > START_MS * 1000000L;
            String[] at = Http.split(described.length() > 0 ? described : "http://" + host + ":" + UPNP_PORT + "/smp_2_", host, UPNP_PORT);
            long asked = System.nanoTime();
            try {
                r = greet(at, greetings[greeting], progress);
            } catch (IOException e) {
                Log.d("description: " + e);
                if (late) {
                    throw e;
                }
                // not ready, or somewhere else: a camera also answers to a search
                Search.Found found = Search.camera(host, phone, 1000);
                if (found != null) {
                    described = found.url;
                    if (found.old && !talks) {
                        album = true;
                        greeting = 2;
                    }
                } else if (!talks) {
                    hello(1);
                    if (mode == Mode.PUSH) {
                        return;
                    } else if (talks) {
                        greetings = new String[] {RECENT, VIEWFINDER, ALBUM};
                        greeting = 0;
                        album = mode == Mode.ALBUM;
                    }
                }
                continue;
            }
            Log.d("description: " + r.head.replace('\n', '|'));
            if (r.ok()) {
                break;
            }
            long took = (System.nanoTime() - asked) / 1000000;
            if (r.status == 401) {
                if (took > QUICK_MS || late) {
                    throw new Refused(Refused.NOT_ALLOWED, "401 after " + took + " ms");
                }
                refusals++;
                if (!talks || refusals % 3 == 0) {
                    greeting = (greeting + 1) % greetings.length;
                }
                if (refusals >= greetings.length && progress != null) {
                    progress.waitingForPermission();
                }
            } else if (r.status == 503 && System.nanoTime() - start > 8000000000L) {
                throw new Refused(Refused.OTHER_PHONE, "503");
            } else if (late) {
                throw new IOException("description: " + r.status);
            }
            r = null;
            Camera.sleep(talks || refusals >= greetings.length ? 1500 : 500);
        }
        read(r.text(), album);
    }

    private Http.Reply greet(String[] at, String greeting, final Progress progress) throws IOException {
        Socket s = Http.open(host, Integer.parseInt(at[1]), PAIRING_MS);
        final boolean[] waiting = {true};
        if (progress != null) {
            // no answer after a moment: the camera is asking its owner
            Thread notice = new Thread("notice") {
                @Override
                public void run() {
                    Camera.sleep(QUICK_MS);
                    synchronized (waiting) {
                        if (waiting[0]) {
                            progress.waitingForPermission();
                        }
                    }
                }
            };
            notice.setDaemon(true);
            notice.start();
        }
        try {
            return Http.ask(s, "GET " + at[2] + " HTTP/1.0\r\nUser-Agent: " + greeting + id
                    + "\r\nAccess-Method: manual\r\nHOST: " + host + "\r\nConnection: close\r\n", "");
        } finally {
            synchronized (waiting) {
                waiting[0] = false;
            }
        }
    }

    private void read(String description, boolean album) throws IOException {
        String scpd = "/smp_3_";
        Element root = Xml.parse(description);
        for (Element s : Xml.all(root, "service")) {
            if (Xml.text(s, "serviceType").contains("ContentDirectory")) {
                control = or(Xml.text(s, "controlURL"), control);
                events = or(Xml.text(s, "eventSubURL"), events);
                scpd = or(Xml.text(s, "SCPDURL"), scpd);
            }
        }
        for (Element e : Xml.all(root, "friendlyName")) {
            name = Xml.text(e).replace("[Camera]", "").trim();
        }
        for (Element e : Xml.all(root, "UDN")) {
            device = Xml.text(e);
        }
        String[] at = Http.split(scpd, host, port());
        Http.Reply r = Http.ask(host, Integer.parseInt(at[1]), "GET " + at[2] + " HTTP/1.0\r\nHOST: " + host + "\r\nConnection: close\r\n", "", READ_MS);
        for (Element action : Xml.all(Xml.parse(r.text()), "action")) {
            List<String> in = new ArrayList<String>();
            for (Element arg : Xml.all(action, "argument")) {
                if (Xml.text(arg, "direction").equalsIgnoreCase("in")) {
                    in.add(Xml.text(arg, "name"));
                }
            }
            actions.put(Xml.text(action, "name"), in);
        }
        Log.d(name + ": " + actions);
        if (mode == null) {
            mode = !album && can("GetInfomation") ? Mode.VIEWFINDER : Mode.ALBUM;
        }
        if (!can(mode == Mode.VIEWFINDER ? "GetInfomation" : "Browse")) {
            throw new Refused(Refused.OTHER_MODE, "nothing for " + mode);
        }
    }

    // ------------------------------------------------------------------- once there

    public Mode mode() {
        return mode;
    }

    /** "NX3000", or "" when the camera did not say. */
    public String name() {
        return name;
    }

    /** Identifies this camera among the others in what it announces. */
    String device() {
        return device;
    }

    boolean talks() {
        return talks;
    }

    String events() {
        return events;
    }

    /** Port of the commands. */
    int port() {
        return Integer.parseInt(Http.split(described, host, UPNP_PORT)[1]);
    }

    boolean can(String action) {
        return actions.containsKey(action);
    }

    boolean takes(String action, String argument) {
        List<String> declared = actions.get(action);
        return declared != null && declared.contains(argument);
    }

    /** Told when the camera changes its mode. */
    void watch(Leaving l) {
        leaving = l;
        if (l != null && operation.length() > 0 && mode(operation) != mode) {
            l.left("mode " + operation);
        }
    }

    public void close(boolean goodbye) {
        leaving = null;
        if (goodbye && talks) {
            try {
                knock(false);
            } catch (IOException e) {
                Log.d("goodbye: " + e);
            }
        }
        if (modeServer != null) {
            modeServer.close();
        }
        Log.d("contact closed");
    }

    /**
     * Runs an action. given: names and values. Every argument the camera declares is sent,
     * empty when it is not given, and no other one: some cameras stop for less.
     */
    Element call(String action, int readMs, String... given) throws IOException {
        List<String> declared = actions.get(action);
        if (declared == null) {
            throw new Fault(0, 0, action + " is not known by this camera");
        }
        StringBuilder args = new StringBuilder();
        for (String a : declared) {
            String value = "";
            for (int i = 0; i < given.length; i += 2) {
                if (given[i].equals(a)) {
                    value = given[i + 1];
                }
            }
            args.append('<').append(a).append('>').append(Xml.escape(value)).append("</").append(a).append('>');
        }
        String body = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\""
                + " s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body><u:" + action + " xmlns:u=\"" + SERVICE + "\">"
                + args + "</u:" + action + "></s:Body></s:Envelope>";
        String[] at = Http.split(control, host, port());
        long t = System.nanoTime();
        Http.Reply r = Http.ask(host, Integer.parseInt(at[1]), "POST " + at[2] + " HTTP/1.0\r\nContent-Type: text/xml; charset=\"utf-8\"\r\nHOST: "
                + host + ":" + at[1] + "\r\nContent-Length: " + Http.bytes(body).length + "\r\nSOAPACTION: \"" + SERVICE + "#" + action
                + "\"\r\n", body, readMs);
        String text = r.text();
        Log.d(action + " " + args.toString().replaceAll("</[^>]*>", "") + " -> " + r.status + " in " + (System.nanoTime() - t) / 1000000 + " ms"
                + (text.length() < 900 ? " " + brief(text) : ""));
        if (!r.ok()) {
            String code = Camera.between(text, "<errorCode>", "<");
            throw new Fault(r.status, code.matches("\\d{1,5}") ? Integer.parseInt(code) : 0,
                    action + ": " + (code.length() > 0 ? code + " " + Camera.between(text, "<errorDescription>", "<") : "HTTP " + r.status));
        }
        Element root = Xml.parse(text);
        for (Element e : Xml.all(root, action + "Response")) {
            return e;
        }
        return root;
    }

    /** The answer without its envelope. */
    private static String brief(String text) {
        String s = Camera.between(text, "Response", "</u:");
        s = s.length() > 0 ? s.substring(s.indexOf('>') + 1) : Camera.between(text, "<errorCode>", "</UPnPError>");
        return s.replaceAll("</[^>]*>", "").replaceAll("\\s+", " ").trim();
    }

    private static String or(String s, String otherwise) {
        return s.length() > 0 ? s : otherwise;
    }
}
