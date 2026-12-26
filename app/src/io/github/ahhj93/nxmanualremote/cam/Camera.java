package io.github.ahhj93.nxmanualremote.cam;

import java.io.IOException;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import org.w3c.dom.Element;

/**
 * A session with a camera in Remote Viewfinder mode. See docs/PROTOCOL.md.
 *
 * Commands are sent one at a time from one thread. The listener is called from
 * any thread.
 */
public final class Camera {
    private static final int READ_MS = Contact.READ_MS;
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

        /** The camera took a photo, "SAM_8842.JPG", that is not always sent. Or a burst: "". */
        void taken(String file);

        void photo(Photo photo);

        void failed(Problem problem, String detail);

        /** The camera is no longer there. */
        void gone(String detail);
    }

    public enum Phase { READY, FOCUSING, FOCUSED, COUNTDOWN, SHOOTING, BURST, RECORDING }

    public enum Focus { NONE, BUSY, GOOD, BAD }

    public enum Problem { SETTING, FOCUS, SHOT, NO_PHOTO, RAW_NOT_SENT, MOVIE, NO_ANSWER }

    private final Contact contact;
    private final State state = new State();
    /** What was asked and not answered yet. */
    private final Map<Setting, String> asked = new EnumMap<Setting, String>(Setting.class);
    /** What was chosen in this session. An EnumMap starts with the mode, on which the others depend. */
    private final Map<Setting, String> choices = new EnumMap<Setting, String>(Setting.class);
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
    /** The contact goes on without this session. */
    private volatile boolean handedOver;
    private volatile Phase phase = Phase.READY;
    private volatile boolean flashMoved;
    private boolean told;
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

    private volatile boolean zooming;

    private Camera(Contact contact) {
        this.contact = contact;
    }

    // -------------------------------------------------------------------- connection

    /** The contact is closed when this fails. */
    public static Camera connect(Contact contact) throws IOException {
        final Camera c = new Camera(contact);
        try {
            contact.watch(new Contact.Listener() {
                @Override
                public void told(Map<String, String> values) {
                    c.keep(values);
                }

                @Override
                public void left(String detail) {
                    c.leave(detail);
                }
            });
            c.refresh();
            if (!c.can(Setting.DRIVE.action)) {
                // the phone counts anyway, so it can offer the self-timer when the camera does not
                c.state.offer(Setting.DRIVE, Arrays.asList("Single", "Timer (2sec)", "Timer (10sec)"));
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

    private void keep(Map<String, String> values) {
        boolean some = false;
        boolean flash = state.flashOff();
        // the first event names everything, but says 0 for what it does not know yet
        boolean first = values.containsKey("SystemUpdateID");
        for (Map.Entry<String, String> v : values.entrySet()) {
            if (!first || !v.getKey().equals("RVF_FOCUS_STATUS")) {
                some |= state.put(v.getKey(), v.getValue());
            }
        }
        if (flash != state.flashOff()) {
            flashMoved = true;
            readFlash();
        }
        if (some) {
            changed();
        }
    }

    /** A flash was put on the camera or taken off it: only the camera knows what it does then. */
    private void readFlash() {
        if (!flashMoved || phase != Phase.READY) {
            return; // later
        }
        queue(Problem.SETTING, new Job() {
            @Override
            public void run() throws IOException {
                if (!flashMoved || phase != Phase.READY) {
                    return;
                }
                flashMoved = false;
                try {
                    refresh();
                } catch (Contact.Fault e) {
                    if (e.status == 404) {
                        throw e;
                    }
                    Log.d("flash: " + e.getMessage());
                }
                Log.d("flash: " + (state.noFlash() ? "none" : state.current(Setting.FLASH)));
            }
        });
    }

    private void refresh() throws IOException {
        Element answer = call("GetInfomation", READ_MS, "GPSINFO", "UNKNOWN");
        state.read(answer, contact.name());
        Log.d("state: version " + state.version() + ", mode " + state.current(Setting.MODE) + ", " + state.streamUrl()
                + ", flash " + (state.noFlash() ? "none" : state.current(Setting.FLASH)));
        if (!told) {
            told = true;
            StringBuilder names = new StringBuilder("answer:");
            for (Element e : Xml.children(answer)) {
                names.append(' ').append(Xml.name(e));
                for (Element f : Xml.children(e)) {
                    names.append(' ').append(Xml.name(f));
                }
            }
            Log.d(names.toString()); // the names only: what else a camera can tell
        }
    }

    /** From now on the listener is told what happens. */
    public void start(Listener l) {
        listener = l;
        if (gone) {
            l.gone("");
        }
    }

    /**
     * Asks the camera for the photos on its card, after the commands already given. Takes a
     * while, with the live view closed. The contact then goes on without this session; or
     * with it, when this is refused.
     */
    public void change() throws IOException {
        try {
            Future<Void> done = worker.submit(new Callable<Void>() {
                @Override
                public Void call() throws IOException {
                    contact.change(Contact.Mode.ALBUM);
                    handedOver = true;
                    return null;
                }
            });
            done.get();
            close(false);
            worker.awaitTermination(4, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            throw e.getCause() instanceof IOException ? (IOException) e.getCause() : new IOException(e.toString());
        } catch (RejectedExecutionException e) {
            throw new IOException("closed");
        } catch (InterruptedException e) {
            throw new IOException("interrupted");
        }
    }

    /** The camera said that it leaves. */
    public boolean gone() {
        return gone;
    }

    /** Ends the session. goodbye: the camera may leave the mode. */
    public void close(final boolean goodbye) {
        if (closed) {
            return;
        }
        closed = true;
        held = false;
        cancelled = true;
        zooming = false;
        listener = null;
        if (!handedOver) {
            contact.giveUp();
        }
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
            }
        } catch (IOException e) {
            Log.d("end: " + e);
        } finally {
            if (!handedOver) {
                contact.close(goodbye && !gone);
            }
            Log.d("session closed");
        }
    }

    // ------------------------------------------------------------------------ state

    public State state() {
        return state;
    }

    public String name() {
        return contact.name();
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
        return contact.can(action);
    }

    /** Whether the user can choose it, sometimes: some values depend on the mode. */
    public boolean has(Setting s) {
        return can(s.action) && (state.values(s).size() > 1 || can(Setting.MODE.action)) || s == Setting.DRIVE;
    }

    /** One of the models with every exposure setting, that also like to be told goodbye. */
    public boolean recent() {
        return contact.talks();
    }

    /** Not the interchangeable lenses of 2012: these declare a zoom that only a hand can turn. */
    public boolean zooms() {
        return state.powerZoom() && (can("StartZoom") && can("StopZoom") || can("ZoomIN") && can("ZoomOUT"))
                && !contact.name().matches("(?i)NX(20|210|1000|1100)\\b.*");
    }

    /** {host, port, path} of the live view now. */
    public String[] stream() {
        return Http.split(state.streamUrl(), contact.host, 7679);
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
                    } catch (Contact.Fault e) {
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
                    choose(s, value);
                } finally {
                    synchronized (asked) {
                        if (asked.get(s) == value) {
                            asked.remove(s);
                        }
                    }
                }
            }
        });
    }

    private void choose(Setting s, String value) throws IOException {
        if (can(s.action)) {
            Element answer = call(s.action, READ_MS, s.argument, value);
            state.set(s, value);
            boolean reopen = s == Setting.STREAM;
            for (Element e : Xml.children(answer)) {
                String n = Xml.name(e);
                if (n.equals("GETINFORMATIONRESULT")) {
                    state.read(answer, contact.name());
                } else if (n.equals("RatioChangeStatus")) {
                    reopen |= Xml.text(e).equals("1");
                } else {
                    state.put(n, Xml.text(e));
                }
            }
            Listener l = listener;
            if (reopen && l != null) {
                l.reopen();
            }
        } else {
            state.set(s, value); // only for this app
        }
        synchronized (choices) {
            choices.put(s, value);
        }
    }

    /** What was chosen here, for the session that comes after this one. */
    public Map<Setting, String> choices() {
        synchronized (choices) {
            return new EnumMap<Setting, String>(choices);
        }
    }

    /**
     * Chooses the same again, as a camera that left starts with other settings. What it does
     * not offer any more is left out.
     */
    public void choose(final Map<Setting, String> before) {
        queue(Problem.SETTING, new Job() {
            @Override
            public void run() throws IOException {
                for (Map.Entry<Setting, String> e : before.entrySet()) {
                    Setting s = e.getKey();
                    if (!state.available(s) || !state.values(s).contains(e.getValue()) || e.getValue().equals(state.current(s))) {
                        continue;
                    }
                    try {
                        choose(s, e.getValue());
                    } catch (Contact.Fault f) {
                        if (f.status == 404) {
                            throw f;
                        }
                        Log.d("again: " + f.getMessage());
                    }
                }
                synchronized (choices) {
                    for (Map.Entry<Setting, String> e : before.entrySet()) {
                        if (!choices.containsKey(e.getKey())) {
                            choices.put(e.getKey(), e.getValue());
                        }
                    }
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
        if (contact.listensNoLonger() && phase == Phase.READY && pending == 0) {
            queue(Problem.SETTING, new Job() {
                @Override
                public void run() {
                    contact.keepListening();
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
                focus = only ? Focus.NONE : Focus.BUSY; // the one before may have ended since the touch
                try {
                    Element answer = call(action, READ_MS, "AFPOSITION", x + "x" + y);
                    if (!only) {
                        focus = byHand(answer) ? Focus.NONE : failed(answer) ? Focus.BAD : Focus.GOOD;
                        letGo();
                    }
                } catch (Contact.Fault e) {
                    focus = Focus.BAD;
                    throw e;
                }
            }
        });
    }

    /** The lens was switched to manual focus: the camera takes the photo as it is. */
    private boolean byHand(Element answer) {
        if (!Xml.text(answer, "TOUCHAF_RESULT").equalsIgnoreCase("AF_MF")) {
            return false;
        }
        state.put("RVF_FOCUS_STATUS", "1");
        return true;
    }

    private static boolean failed(Element answer) {
        String s = (Xml.text(answer, "TOUCHAF_RESULT") + Xml.text(answer, "AFSTATUS")).toUpperCase(Locale.ENGLISH);
        return s.contains("FAIL") || s.equals("0");
    }

    /** The camera refuses when there is nothing to let go of. */
    private void letGo() throws IOException {
        if (can("ReleaseSelfTimer")) {
            try {
                call("ReleaseSelfTimer", READ_MS, "RELEASETIMER", "0");
            } catch (Contact.Fault e) {
                if (e.status == 404) {
                    throw e;
                }
            }
        }
    }

    /** The live view is open but nothing comes: chooses the same stream again, which starts it again. */
    public void wake() {
        final String stream = state.current(Setting.STREAM);
        if (!recent() || !can(Setting.STREAM.action) || stream.length() == 0 || phase != Phase.READY || pending > 0) {
            return;
        }
        queue(Problem.SETTING, new Job() {
            @Override
            public void run() throws IOException {
                try {
                    keep(call(Setting.STREAM.action, READ_MS, Setting.STREAM.argument, stream));
                } catch (Contact.Fault e) {
                    Log.d("wake: " + e.getMessage());
                }
            }
        });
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
        if (!state.manualFocus() && (can("touchAF") || can("MULTIAF") || can("AF"))) {
            focus = Focus.BUSY;
            changed();
            boolean sharp;
            boolean byHand = false;
            try {
                Element answer = focusForPhoto();
                byHand = byHand(answer);
                sharp = !failed(answer);
            } catch (Contact.Fault e) {
                sharp = false;
                Log.d("focus: " + e.getMessage());
            }
            focus = byHand ? Focus.NONE : sharp ? Focus.GOOD : Focus.BAD;
            // a compact takes the photo anyway, as with its own button
            if (!sharp && !contact.name().matches("(?i)(WB|ST|DV|EX|MV).*")) {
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
            if (l != null && url.length() > 0) {
                l.taken(url.substring(url.lastIndexOf('/') + 1));
            }
            if (l == null || !wantPhoto) {
                return;
            }
            if (quality.equalsIgnoreCase("RAW")) {
                failed(Problem.RAW_NOT_SENT, "");
            } else if (!url.startsWith("http")) {
                failed(Problem.NO_PHOTO, "no address");
            } else {
                try {
                    l.photo(Photo.download(url, state.onlySmallPhotos()));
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
            if (l != null) {
                l.taken("");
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

    /** on: from the moment a finger is on the button. */
    public void zoom(final boolean in, final boolean on) {
        if (can("StartZoom")) {
            queue(Problem.SETTING, new Job() {
                @Override
                public void run() throws IOException {
                    keep(call(on ? "StartZoom" : "StopZoom", READ_MS, "ZoomDirection", in ? "Tele" : "Wide"));
                }
            });
            return;
        }
        // the others move by one step at a time
        zooming = on;
        if (on) {
            queue(Problem.SETTING, new Job() {
                @Override
                public void run() throws IOException {
                    long end = System.nanoTime() + 20000000000L;
                    do {
                        keep(call(in ? "ZoomIN" : "ZoomOUT", READ_MS));
                    } while (zooming && !closed && System.nanoTime() < end);
                }
            });
        }
    }

    // ------------------------------------------------------------------------- SOAP

    private Element call(String action, int readMs, String... given) throws IOException {
        try {
            Element answer = contact.call(action, readMs, given);
            silent = 0;
            return answer;
        } catch (Contact.Fault e) {
            silent = 0; // it is there, but does not want to
            throw e;
        }
    }

    // ----------------------------------------------------------------------- helpers

    private void phase(Phase p) {
        phase = p;
        changed();
        readFlash();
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
        if (focus == Focus.BAD || focus == Focus.BUSY || blurredAt != 0 && System.nanoTime() - blurredAt < 5000000000L) {
            detail = LEFT_AFTER_FOCUS;
        }
        held = false;
        cancelled = true;
        Listener l = listener;
        if (l != null) {
            l.gone(detail);
        }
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

}
