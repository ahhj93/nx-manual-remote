package io.github.ahhj93.nxmanualremote.cam;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import org.w3c.dom.Element;

/**
 * A session with a camera in Remote Viewfinder mode. See docs/PROTOCOL.md.
 *
 * Commands are sent one at a time from one thread. The listener is called from
 * any thread.
 */
public final class Camera {
    private static final String SERVICE = "urn:schemas-upnp-org:service:ContentDirectory:1";
    private static final int MODE_PORT = 7788;
    private static final int UPNP_PORT = 7676;
    private static final int READ_MS = 15000;
    /** The owner has to press a button on the camera the first time. */
    private static final int PAIRING_MS = 60000;
    /** An exposure of 30 s, then as much to reduce the noise. */
    private static final int SHOT_MS = 90000;
    private static final int HOLD_MS = 60000;
    /** Given to gone(): the camera does this in the dark. */
    public static final String LEFT_AFTER_FOCUS = "focus";

    public interface Listener {
        /** Something of the state, the phase or the focus changed. */
        void changed();

        /** The live view must be opened again: its size or its ratio changed. */
        void reopen();

        /** The live view may not be opened nor closed while the camera takes a photo. */
        void liveView(boolean allowed);

        void photo(Photo photo);

        void failed(Problem problem, String detail);

        /** The camera is no longer there. */
        void gone(String detail);
    }

    /** While connecting. */
    public interface Progress {
        void waitingForPermission();
    }

    public enum Phase { READY, FOCUSING, FOCUSED, COUNTDOWN, SHOOTING, BURST, RECORDING }

    public enum Focus { NONE, BUSY, GOOD, BAD }

    public enum Problem { SETTING, FOCUS, SHOT, NO_PHOTO, RAW_NOT_SENT, MOVIE, NO_ANSWER }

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

    private final String host;
    private final String phone;
    private final String id;
    private final State state = new State();
    /** What was asked and not answered yet. */
    private final Map<Setting, String> asked = new EnumMap<Setting, String>(Setting.class);
    /** Arguments of each action the camera declares. */
    private final Map<String, List<String>> actions = new LinkedHashMap<String, List<String>>();
    private String control = "/smp_4_";
    private String eventPath = "/smp_5_";
    private String name = "";

    private final ExecutorService worker = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "camera");
            t.setDaemon(true);
            return t;
        }
    });

    private volatile Listener listener;
    private volatile boolean closed, gone;
    private volatile Phase phase = Phase.READY;
    private volatile Focus focus = Focus.NONE;
    /** In percent of the photo. */
    private volatile int focusX = 50, focusY = 50;
    private volatile int countdown;
    private volatile long recordingSince;
    private volatile int pending;
    private volatile boolean held, cancelled, wantPhoto = true;
    private int silent;
    private volatile int taps;
    private volatile long blurredAt;

    private Callback modeServer, eventServer;
    private volatile String subscription = "";
    private volatile long renewAt = Long.MAX_VALUE;
    private volatile String mode = "", described = "";

    private Camera(String host, String phone, String id) {
        this.host = host;
        this.phone = phone;
        this.id = id;
    }

    // -------------------------------------------------------------------- connection

    /**
     * Takes a few seconds, or as long as the owner needs to allow the phone.
     *
     * @param id looks like a MAC address, always the same for this phone
     */
    public static Camera connect(String host, String phone, String id, Progress progress) throws IOException {
        Camera c = new Camera(host, phone, id);
        try {
            c.hello();
            c.describe(progress);
            c.listen();
            c.refresh();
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
        Http.open(host, MODE_PORT, 1000).close();
    }

    private String knock(boolean alive) throws IOException {
        return Http.ask(host, MODE_PORT, "HEAD /mode/control HTTP/1.1\r\nUser-Agent: SEC_MODE_" + id
                + "\r\nConnection: Close\r\nNTS : " + (alive ? "alive" : "byebye") + "\r\nHOST-Mac : " + id
                + "\r\nHOST-Address : " + phone + "\r\nHOST-port : " + MODE_PORT + "\r\nHOST-PNumber : none"
                + "\r\nCALLBACK: <http://" + phone + ":" + (modeServer == null ? 7789 : modeServer.port())
                + "/eventCallback>\r\n", "", READ_MS).head;
    }

    private void hello() throws IOException {
        final Object lock = this;
        modeServer = new Callback(7789, "mode", new Callback.Listener() {
            @Override
            public void received(String method, String body) {
                Log.d("mode: " + body);
                String now = between(body, "<CurrentMode>", "<");
                if (now.length() == 0) {
                    return;
                }
                synchronized (lock) {
                    mode = now;
                    described = between(body, "<DescriptionURL>", "<");
                    lock.notifyAll();
                }
                if (listener != null && !now.equalsIgnoreCase("RVF")) {
                    leave("mode " + now);
                }
            }
        });
        String head = null;
        for (int turn = 0; head == null; turn++) {
            try {
                head = knock(true);
            } catch (IOException e) {
                // its server starts a moment after its network
                Log.d("hello: " + e);
                if (turn >= 9) {
                    throw e;
                }
                sleep(700);
            }
        }
        Log.d("hello: " + head.replace('\n', '|'));
        String now = Http.header(head, "Operation-Mode");
        String url = Http.header(head, "Default-URL");
        if (now.length() > 0 && !now.toUpperCase(Locale.ENGLISH).contains("RVF")) {
            throw new Refused(Refused.OTHER_MODE, now);
        }
        if (url.startsWith("http")) {
            described = url;
        }
        // the camera calls back when its server is ready
        long end = System.nanoTime() + 6000000000L;
        synchronized (lock) {
            while (described.length() == 0 && System.nanoTime() < end) {
                pause(lock, 200);
            }
        }
        if (described.length() == 0) {
            Log.d("no call back, using the usual address");
            described = "http://" + host + ":" + UPNP_PORT + "/smp_2_";
        }
    }

    private void describe(Progress progress) throws IOException {
        String[] at = Http.split(described, host, UPNP_PORT);
        int port = Integer.parseInt(at[1]);
        long end = System.nanoTime() + PAIRING_MS * 1000000L;
        Http.Reply r = null;
        boolean told = false;
        while (r == null) {
            final boolean[] waiting = {true};
            final Progress p = progress;
            Thread notice = null;
            if (!told && p != null) {
                // no answer after a moment: the camera is asking its owner
                notice = new Thread("notice") {
                    @Override
                    public void run() {
                        Camera.sleep(1500);
                        synchronized (waiting) {
                            if (waiting[0]) {
                                p.waitingForPermission();
                            }
                        }
                    }
                };
                notice.setDaemon(true);
                notice.start();
            }
            try {
                r = Http.ask(host, port, "GET " + at[2] + " HTTP/1.0\r\nUser-Agent: SEC_RVF_ML_" + id
                        + "\r\nAccess-Method: manual\r\nHOST: " + host + ":" + port + "\r\nConnection: close\r\n", "", PAIRING_MS);
            } catch (IOException e) {
                Log.d("description: " + e);
                if (System.nanoTime() > end) {
                    throw e;
                }
                sleep(700);
                continue;
            } finally {
                synchronized (waiting) {
                    waiting[0] = false;
                }
            }
            Log.d("description: " + r.head.replace('\n', '|'));
            if (r.status == 401) {
                throw new Refused(Refused.NOT_ALLOWED, "401");
            } else if (r.status == 503) {
                throw new Refused(Refused.OTHER_PHONE, "503");
            } else if (!r.ok()) {
                if (System.nanoTime() > end) {
                    throw new IOException("description: " + r.status);
                }
                told = true;
                r = null;
                sleep(700);
            }
        }
        String scpd = "/smp_3_";
        Element root = Xml.parse(r.text());
        for (Element s : Xml.all(root, "service")) {
            if (Xml.text(s, "serviceType").contains("ContentDirectory")) {
                control = or(Xml.text(s, "controlURL"), control);
                eventPath = or(Xml.text(s, "eventSubURL"), eventPath);
                scpd = or(Xml.text(s, "SCPDURL"), scpd);
            }
        }
        for (Element e : Xml.all(root, "friendlyName")) {
            name = Xml.text(e).replace("[Camera]", "").trim();
        }
        String[] list = Http.split(scpd, host, port);
        Http.Reply a = Http.ask(host, port, "GET " + list[2] + " HTTP/1.0\r\nHOST: " + host + ":" + port
                + "\r\nConnection: close\r\n", "", READ_MS);
        for (Element action : Xml.all(Xml.parse(a.text()), "action")) {
            List<String> in = new ArrayList<String>();
            for (Element arg : Xml.all(action, "argument")) {
                if (Xml.text(arg, "direction").equalsIgnoreCase("in")) {
                    in.add(Xml.text(arg, "name"));
                }
            }
            actions.put(Xml.text(action, "name"), in);
        }
        Log.d(name + ": " + actions);
        if (!can("GetInfomation")) {
            throw new Refused(Refused.OTHER_MODE, "no GetInfomation");
        }
    }

    /** Events are not vital: the session goes on without them. */
    private void listen() {
        try {
            eventServer = new Callback(8059, "events", new Callback.Listener() {
                @Override
                public void received(String method, String body) {
                    event(body);
                }
            });
            subscribe("CALLBACK: <http://" + phone + ":" + eventServer.port() + "/events>\r\nNT: upnp:event");
        } catch (IOException e) {
            Log.d("no events: " + e);
        }
    }

    private void subscribe(String who) {
        try {
            String[] at = Http.split(eventPath, host, UPNP_PORT);
            Http.Reply r = Http.ask(host, Integer.parseInt(at[1]), "SUBSCRIBE " + at[2] + " HTTP/1.0\r\nHOST: " + host + ":" + at[1]
                    + "\r\n" + who + "\r\nTIMEOUT: Second-1800\r\nContent-Length: 0\r\nConnection: close\r\n", "", 5000);
            Log.d("events: " + r.head.replace('\n', '|'));
            if (r.ok()) {
                subscription = r.header("SID");
                String seconds = r.header("TIMEOUT").replaceAll("[^0-9]", "");
                if (seconds.length() > 0 && seconds.length() < 7) {
                    renewAt = System.nanoTime() + Math.max(60, Long.parseLong(seconds) * 2 / 3) * 1000000000L;
                }
            }
        } catch (IOException e) {
            Log.d("no events: " + e);
        }
    }

    private void event(String body) {
        try {
            boolean some = false;
            StringBuilder news = new StringBuilder();
            for (Element p : Xml.all(Xml.parse(body), "property")) {
                for (Element v : Xml.children(p)) {
                    String value = Xml.text(v);
                    if (value.length() == 0 || value.equals("NULL")) {
                        continue;
                    }
                    news.append(' ').append(Xml.name(v)).append('=').append(value);
                    some |= state.put(Xml.name(v), value);
                }
            }
            if (news.length() > 0) {
                Log.d("event:" + news);
            }
            if (some) {
                changed();
            }
        } catch (IOException e) {
            Log.d("event: " + e);
        }
    }

    private void refresh() throws IOException {
        Element answer = call("GetInfomation", READ_MS, "GPSINFO", "UNKNOWN");
        state.read(answer);
        Log.d("state: version " + state.version() + ", mode " + state.current(Setting.MODE) + ", " + state.streamUrl());
    }

    /** From now on the listener is told what happens. */
    public void start(Listener l) {
        listener = l;
        if (gone) {
            l.gone("");
        } else if (mode.length() > 0 && !mode.equalsIgnoreCase("RVF")) {
            leave("mode " + mode);
        }
    }

    /** Ends the session. goodbye: the camera may leave the mode. */
    public void close(final boolean goodbye) {
        if (closed) {
            return;
        }
        closed = true;
        held = false;
        cancelled = true;
        listener = null;
        final boolean recording = phase == Phase.RECORDING;
        try {
            worker.execute(new Runnable() {
                @Override
                public void run() {
                    end(goodbye, recording);
                }
            });
        } catch (RejectedExecutionException e) {
            Log.d("close: " + e);
        }
        worker.shutdown();
    }

    private void end(boolean goodbye, boolean recording) {
        try {
            if (!gone) {
                if (recording) {
                    call("StopRecord", READ_MS);
                }
                if (subscription.length() > 0) {
                    String[] at = Http.split(eventPath, host, UPNP_PORT);
                    Http.ask(host, Integer.parseInt(at[1]), "UNSUBSCRIBE " + at[2] + " HTTP/1.0\r\nHOST: " + host + ":" + at[1]
                            + "\r\nSID: " + subscription + "\r\nContent-Length: 0\r\nConnection: close\r\n", "", 2000);
                }
                if (goodbye) {
                    knock(false);
                }
            }
        } catch (IOException e) {
            Log.d("end: " + e);
        } finally {
            if (modeServer != null) {
                modeServer.close();
            }
            if (eventServer != null) {
                eventServer.close();
            }
            Log.d("session closed");
        }
    }

    // ------------------------------------------------------------------------ state

    public State state() {
        return state;
    }

    public String name() {
        return name;
    }

    public Phase phase() {
        return phase;
    }

    public Focus focus() {
        return focus;
    }

    public int focusX() {
        return focusX;
    }

    public int focusY() {
        return focusY;
    }

    /** Seconds left before the photo. */
    public int countdown() {
        return countdown;
    }

    /** Seconds of movie recorded so far. */
    public int recorded() {
        return phase == Phase.RECORDING ? (int) ((System.nanoTime() - recordingSince) / 1000000000L) : 0;
    }

    /** The camera has not answered the last command yet. */
    public boolean working() {
        return pending > 0;
    }

    public boolean can(String action) {
        return actions.containsKey(action);
    }

    /** {host, port, path} of the live view now. */
    public String[] stream() {
        return Http.split(state.streamUrl(), host, 7679);
    }

    /** Whether each photo is wanted on the phone, to be shown or kept. */
    public void wantPhotos(boolean on) {
        wantPhoto = on;
    }

    // --------------------------------------------------------------------- commands

    /** One line of work at a time. */
    private interface Job {
        void run() throws IOException;
    }

    private void queue(final Problem problem, final Job job) {
        if (closed) {
            return;
        }
        synchronized (this) {
            pending++;
        }
        changed();
        try {
            worker.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (!closed) {
                            job.run();
                        }
                    } catch (Fault e) {
                        Log.d(problem + ": " + e.getMessage());
                        if (e.status == 404) {
                            leave("404");
                        } else {
                            failed(problem, e.getMessage());
                        }
                    } catch (IOException e) {
                        Log.d(problem + ": " + e);
                        if (++silent >= 2) {
                            leave(e.toString());
                        } else {
                            failed(Problem.NO_ANSWER, e.toString());
                        }
                    } catch (RuntimeException e) {
                        Log.d(problem + ": " + e);
                        failed(problem, e.toString());
                    } finally {
                        synchronized (Camera.this) {
                            pending--;
                        }
                        changed();
                    }
                }
            });
        } catch (RejectedExecutionException e) {
            Log.d("closed: " + problem);
        }
    }

    /** The value of a setting, or the one it will have once the camera has answered. */
    public String value(Setting s) {
        synchronized (asked) {
            String v = asked.get(s);
            return v == null ? state.current(s) : v;
        }
    }

    public void set(final Setting s, final String value) {
        synchronized (asked) {
            asked.put(s, value);
        }
        queue(Problem.SETTING, new Job() {
            @Override
            public void run() throws IOException {
                synchronized (asked) {
                    if (asked.get(s) != value) {
                        return; // another value was chosen since
                    }
                }
                try {
                    change(s, value);
                } finally {
                    synchronized (asked) {
                        if (asked.get(s) == value) {
                            asked.remove(s);
                        }
                    }
                }
            }

            private void change(Setting s, String value) throws IOException {
                Element answer = call(s.action, READ_MS, s.argument, value);
                state.set(s, value);
                boolean reopen = s == Setting.STREAM;
                for (Element e : Xml.children(answer)) {
                    String n = Xml.name(e);
                    if (n.equals("GETINFORMATIONRESULT")) {
                        state.read(answer);
                    } else if (n.equals("RatioChangeStatus")) {
                        reopen |= Xml.text(e).equals("1");
                    } else {
                        state.put(n, Xml.text(e));
                    }
                }
                if (reopen && listener != null) {
                    listener.reopen();
                }
            }
        });
    }

    /** Asks the camera whether it is still there, and for its state. */
    public void check() {
        if (phase == Phase.READY && pending == 0) {
            queue(Problem.SETTING, new Job() {
                @Override
                public void run() throws IOException {
                    refresh();
                }
            });
        }
    }

    /** From time to time: the events stop when nobody asks for them again. */
    public void keepListening() {
        if (System.nanoTime() > renewAt && subscription.length() > 0 && phase == Phase.READY && pending == 0) {
            renewAt = Long.MAX_VALUE;
            queue(Problem.SETTING, new Job() {
                @Override
                public void run() {
                    subscribe("SID: " + subscription);
                }
            });
        }
    }

    /** Once the live view runs. */
    public void settle() {
        if (can("ReleaseSelfTimer")) {
            queue(Problem.SETTING, new Job() {
                @Override
                public void run() throws IOException {
                    letGo();
                }
            });
        }
    }

    /** Where the next photo will be focused, in percent of the photo. */
    public void focusPoint(int x, int y) {
        focusX = x;
        focusY = y;
    }

    /** Focuses there now, in percent of the photo. */
    public void focusAt(final int x, final int y) {
        if (phase != Phase.READY || state.manualFocus()) {
            return;
        }
        focusPoint(x, y);
        String option = state.current(Setting.TOUCH).toUpperCase(Locale.ENGLISH).replace(" ", "");
        final boolean only = option.equals("AFPOINT");
        final String action = only && can("touchAFPoint") ? "touchAFPoint" : "touchAF";
        if (option.equals("OFF") || !can(action)) {
            return;
        }
        focus = only ? Focus.NONE : Focus.BUSY;
        final int tap;
        synchronized (this) {
            tap = ++taps;
        }
        queue(Problem.FOCUS, new Job() {
            @Override
            public void run() throws IOException {
                if (tap != taps) {
                    return; // another place was touched since
                }
                try {
                    Element answer = call(action, READ_MS, "AFPOSITION", x + "x" + y);
                    if (!only) {
                        focus = failed(answer) ? Focus.BAD : Focus.GOOD;
                        letGo();
                    }
                } catch (Fault e) {
                    focus = Focus.BAD;
                    throw e;
                }
            }
        });
    }

    private static boolean failed(Element answer) {
        String s = (Xml.text(answer, "TOUCHAF_RESULT") + Xml.text(answer, "AFSTATUS")).toUpperCase(Locale.ENGLISH);
        return s.contains("FAIL") || s.equals("0");
    }

    private void letGo() throws IOException {
        if (can("ReleaseSelfTimer")) {
            call("ReleaseSelfTimer", READ_MS, "RELEASETIMER", "0");
        }
    }

    /** The finger is on the release button. */
    public void press() {
        if (phase == Phase.COUNTDOWN) {
            cancelled = true; // a second press stops the self-timer
            return;
        }
        if (phase != Phase.READY) {
            return;
        }
        held = true;
        cancelled = false;
        phase(Phase.FOCUSING);
        queue(Problem.SHOT, new Job() {
            @Override
            public void run() throws IOException {
                try {
                    shoot();
                } finally {
                    countdown = 0;
                    if (focus == Focus.BAD) {
                        blurredAt = System.nanoTime();
                    }
                    focus = Focus.NONE;
                    phase(Phase.READY);
                }
            }
        });
    }

    /** The finger left the release button. shoot: it was still on it. */
    public void release(boolean shoot) {
        if (!shoot) {
            cancelled = true;
        }
        held = false;
    }

    private void shoot() throws IOException {
        if (!state.manualFocus()) {
            focus = Focus.BUSY;
            changed();
            boolean sharp;
            try {
                sharp = !failed(focusForPhoto());
            } catch (Fault e) {
                sharp = false;
                Log.d("focus: " + e.getMessage());
            }
            focus = sharp ? Focus.GOOD : Focus.BAD;
            if (!sharp) {
                letGo();
                failed(Problem.FOCUS, "");
                waitWhileHeld();
                return;
            }
        }
        phase(Phase.FOCUSED);
        String drive = state.current(Setting.DRIVE).toUpperCase(Locale.ENGLISH);
        if (drive.contains("CONTINUOUS") && can("StartShot")) {
            burst();
            return;
        }
        waitWhileHeld();
        int seconds = seconds(drive);
        if (!cancelled && seconds > 0) {
            phase(Phase.COUNTDOWN);
            long end = System.nanoTime() + seconds * 1000000000L;
            while (!cancelled && System.nanoTime() < end) {
                int left = (int) ((end - System.nanoTime() + 999999999L) / 1000000000L);
                if (left != countdown) {
                    countdown = left;
                    changed();
                }
                sleep(40);
            }
        }
        if (cancelled || closed) {
            letGo();
            return;
        }
        phase(Phase.SHOOTING);
        takeOne();
    }

    private Element focusForPhoto() throws IOException {
        String area = state.current(Setting.AREA).toUpperCase(Locale.ENGLISH);
        if (can("touchAF") && !area.startsWith("MULTI")) {
            return call("touchAF", READ_MS, "AFPOSITION", focusX + "x" + focusY);
        }
        return call(can("MULTIAF") ? "MULTIAF" : "AF", READ_MS);
    }

    /** "TIMER (2SEC)" */
    static int seconds(String drive) {
        if (!drive.contains("TIMER")) {
            return 0;
        }
        String digits = drive.replaceAll("[^0-9]", "");
        return digits.length() == 0 || digits.length() > 2 ? 10 : Integer.parseInt(digits);
    }

    private void waitWhileHeld() {
        long end = System.nanoTime() + HOLD_MS * 1000000L;
        while (held && !cancelled && !closed && System.nanoTime() < end) {
            sleep(10);
        }
    }

    private void takeOne() throws IOException {
        Listener l = listener;
        if (l != null) {
            l.liveView(false);
        }
        try {
            Element answer = call("Shot", SHOT_MS, "REQUESTIMAGE", "1", "GPSINFO", "UNKNOWN");
            keep(answer);
            String url = Xml.text(answer, "AFSHOTRESULT");
            String quality = state.current(Setting.QUALITY).trim();
            Log.d("photo: " + url + ", " + quality + ", " + state.current(Setting.STORAGE));
            changed();
            if (l == null || !wantPhoto) {
                return;
            }
            if (quality.equalsIgnoreCase("RAW")) {
                failed(Problem.RAW_NOT_SENT, "");
            } else if (!url.startsWith("http")) {
                failed(Problem.NO_PHOTO, "no address");
            } else {
                try {
                    l.photo(Photo.download(url));
                } catch (IOException e) {
                    failed(Problem.NO_PHOTO, String.valueOf(e.getMessage()));
                }
            }
        } finally {
            if (l != null) {
                l.liveView(true);
            }
        }
    }

    private void burst() throws IOException {
        phase(Phase.BURST);
        Listener l = listener;
        if (l != null) {
            l.liveView(false);
        }
        try {
            call("StartShot", READ_MS);
            try {
                waitWhileHeld();
            } finally {
                keep(call("StopShot", SHOT_MS));
            }
        } finally {
            if (l != null) {
                l.liveView(true);
            }
        }
    }

    private void keep(Element answer) {
        for (Element e : Xml.children(answer)) {
            state.put(Xml.name(e), Xml.text(e));
        }
    }

    /** Starts or ends a movie. */
    public void movie() {
        if (pending > 0) {
            return;
        }
        if (phase == Phase.READY) {
            queue(Problem.MOVIE, new Job() {
                @Override
                public void run() throws IOException {
                    // the existing app chooses the stream again and opens it before each movie
                    letGo();
                    if (can(Setting.STREAM.action) && state.current(Setting.STREAM).length() > 0) {
                        keep(call(Setting.STREAM.action, READ_MS, Setting.STREAM.argument, state.current(Setting.STREAM)));
                        Listener l = listener;
                        if (l != null) {
                            l.reopen();
                            sleep(400);
                        }
                    }
                    keep(call("StartRecord", READ_MS));
                    recordingSince = System.nanoTime();
                    phase(Phase.RECORDING);
                }
            });
        } else if (phase == Phase.RECORDING) {
            queue(Problem.MOVIE, new Job() {
                @Override
                public void run() throws IOException {
                    try {
                        keep(call("StopRecord", SHOT_MS));
                    } finally {
                        phase(Phase.READY);
                    }
                }
            });
        }
    }

    public void zoom(boolean in, final boolean on) {
        final String way = in ? "Tele" : "Wide";
        queue(Problem.SETTING, new Job() {
            @Override
            public void run() throws IOException {
                keep(call(on ? "StartZoom" : "StopZoom", READ_MS, "ZoomDirection", way));
            }
        });
    }

    // ------------------------------------------------------------------------- SOAP

    /**
     * given: names and values. Every argument the camera declares is sent, empty when it
     * is not given, and no other one.
     */
    private Element call(String action, int readMs, String... given) throws IOException {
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
        String[] at = Http.split(control, host, UPNP_PORT);
        long t = System.nanoTime();
        Http.Reply r = Http.ask(host, Integer.parseInt(at[1]), "POST " + at[2] + " HTTP/1.0\r\nContent-Type: text/xml; charset=\"utf-8\"\r\nHOST: "
                + host + ":" + at[1] + "\r\nContent-Length: " + Http.bytes(body).length + "\r\nSOAPACTION: \"" + SERVICE + "#" + action
                + "\"\r\n", body, readMs);
        silent = 0;
        String text = r.text();
        Log.d(action + " " + args.toString().replaceAll("</[^>]*>", "") + " -> " + r.status + " in " + (System.nanoTime() - t) / 1000000 + " ms"
                + (text.length() < 900 ? " " + brief(text) : ""));
        if (!r.ok()) {
            String code = between(text, "<errorCode>", "<");
            throw new Fault(r.status, code.matches("\\d{1,5}") ? Integer.parseInt(code) : 0,
                    action + ": " + (code.length() > 0 ? code + " " + between(text, "<errorDescription>", "<") : "HTTP " + r.status));
        }
        Element root = Xml.parse(text);
        for (Element e : Xml.all(root, action + "Response")) {
            return e;
        }
        return root;
    }

    /** The answer without its envelope. */
    private static String brief(String text) {
        String s = between(text, "Response", "</u:");
        s = s.length() > 0 ? s.substring(s.indexOf('>') + 1) : between(text, "<errorCode>", "</UPnPError>");
        return s.replaceAll("</[^>]*>", "").replaceAll("\\s+", " ").trim();
    }

    // ----------------------------------------------------------------------- helpers

    private void phase(Phase p) {
        phase = p;
        changed();
    }

    private void changed() {
        Listener l = listener;
        if (l != null) {
            l.changed();
        }
    }

    private void failed(Problem p, String detail) {
        Listener l = listener;
        if (l != null) {
            l.failed(p, detail);
        }
    }

    private void leave(String detail) {
        synchronized (this) {
            if (gone) {
                return;
            }
            gone = true;
        }
        Log.d("gone: " + detail);
        if (focus == Focus.BAD || blurredAt != 0 && System.nanoTime() - blurredAt < 5000000000L) {
            detail = LEFT_AFTER_FOCUS;
        }
        held = false;
        cancelled = true;
        Listener l = listener;
        if (l != null) {
            l.gone(detail);
        }
    }

    private static String or(String s, String otherwise) {
        return s.length() > 0 ? s : otherwise;
    }

    static String between(String s, String start, String end) {
        int i = s.indexOf(start);
        if (i < 0) {
            return "";
        }
        i += start.length();
        int j = s.indexOf(end, i);
        return j < 0 ? "" : s.substring(i, j).trim();
    }

    static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void pause(Object lock, long ms) {
        try {
            lock.wait(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
