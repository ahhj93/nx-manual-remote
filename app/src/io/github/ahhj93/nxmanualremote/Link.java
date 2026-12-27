package io.github.ahhj93.nxmanualremote;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import io.github.ahhj93.nxmanualremote.cam.Album;
import io.github.ahhj93.nxmanualremote.cam.Camera;
import io.github.ahhj93.nxmanualremote.cam.Contact;
import io.github.ahhj93.nxmanualremote.cam.Gps;
import io.github.ahhj93.nxmanualremote.cam.Photo;
import io.github.ahhj93.nxmanualremote.cam.Position;
import io.github.ahhj93.nxmanualremote.cam.Push;
import io.github.ahhj93.nxmanualremote.cam.Setting;
import io.github.ahhj93.nxmanualremote.cam.State;
import io.github.ahhj93.nxmanualremote.screen.Viewfinder;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The connection with the camera, from the search to the goodbye. It belongs to the app,
 * not to a screen, so it goes on when the phone turns or shows something else for a while.
 * Main thread only, except where it is said.
 */
final class Link implements Wifi.Listener, Camera.Listener {
    enum Step { IDLE, SEARCHING, CHOOSING, JOINING, CONTACT, PERMISSION, READY, CHANGING }

    /** What a button under a message does. */
    enum Help { NONE, RETRY, WIFI, LOCATION, ALLOW, PASSWORD }

    interface Watcher {
        void link();
    }

    /** The viewfinder. Called on the main thread. */
    interface Screen {
        void changed();

        void reopen();

        void liveView(boolean allowed);

        void photo(Viewfinder.Review review);

        void coming(Viewfinder.Review review);

        void failed(Camera.Problem problem);
    }

    /** The list of what is on the card, as it is read. Main thread. */
    interface Photos {
        void photos(List<Album.Item> more, boolean end);
    }

    /** The photo just taken, or why there is none. */
    /** The viewfinder is left when nobody looks at it for that long. */
    private static final long AWAY_MS = 120000;
    /** Between the end of the live view and the change of mode. */
    private static final int CLOSED_MS = 200;
    /**
     * An NX3000 that leaves during a focus ends its mode within 2 s, and does not answer any
     * more after 3 s.
     */
    private static final int CLOSES_MS = 4000;
    /** Since Android 10 the phone has to notice by itself that the network is closed. */
    private static final int CLOSES_PANEL_MS = 12000;
    /** The phone often goes back to the network by itself: it gets that long. */
    private static final int BY_ITSELF_MS = 6000;
    /** Unless it was the camera that left. */
    private static final int GONE_MS = 500;
    /**
     * After that the camera is not expected any more. An NX3000 was not there again after
     * 69 s: its owner needs the time to start its mode again.
     */
    private static final int BACK_MS = 180000;
    /** It leaves again and again: how many times it is followed, when it stays for less than that. */
    private static final int TIMES = 3, SHORT_MS = 20000;

    private static Link one;

    static Link get(Context c) {
        if (one == null) {
            one = new Link(c.getApplicationContext());
        }
        return one;
    }

    private final Context c;
    private final Wifi wifi;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Watcher> watchers = new ArrayList<Watcher>();
    private final ExecutorService disk = Executors.newSingleThreadExecutor();

    private Step step = Step.IDLE;
    private List<Wifi.Spot> spots = Collections.emptyList();
    private Wifi.Spot spot;
    private String message = "";
    private Help help = Help.NONE;
    private volatile Contact contact;
    /** The one that is being made: nobody else may greet the camera meanwhile. */
    private volatile Contact opening;
    /** One of the three, by the mode of the camera. */
    private volatile Camera camera;
    private Album album;
    private Push push;
    private Copier copier;
    private final Locator locator;
    private Photos listing;
    private final List<Album.Item> listed = new ArrayList<Album.Item>();
    private boolean listedAll;
    private volatile Screen screen;
    /** The screen that needs the camera now, or null. */
    private Object present;
    private String notice = "";
    /** The camera that left and is expected to come back, or "". */
    private String expected = "";
    private long leftAt, readyAt;
    /** The viewfinder of the camera was started again, as no image came. Once for each connection. */
    private boolean restarted, restarting;
    private int times;
    /** What was chosen before it left. */
    private Map<Setting, String> choices = Collections.emptyMap();
    /** Changes with each attempt: old answers do not count. */
    private volatile int round;
    private long photos;

    private Link(Context c) {
        this.c = c;
        wifi = new Wifi(c, this);
        locator = new Locator(c);
    }

    // -------------------------------------------------------------------- for screens

    void watch(Watcher w, boolean on) {
        watchers.remove(w);
        if (on) {
            watchers.add(w);
        }
    }

    Step step() {
        return step;
    }

    List<Wifi.Spot> spots() {
        return spots;
    }

    /** The camera being joined, or null. */
    Wifi.Spot spot() {
        return spot;
    }

    /** What went wrong last, or "". */
    String message() {
        return message;
    }

    Help help() {
        return help;
    }

    /** null in the other modes. */
    Camera camera() {
        return camera;
    }

    /** The photos to choose here, or null. */
    Album album() {
        return album;
    }

    /** The photos chosen on the camera, or null. */
    Push push() {
        return push;
    }

    Copier copier() {
        if (copier == null) {
            copier = new Copier(c, locator.places);
        }
        return copier;
    }

    Locator locator() {
        return locator;
    }

    /** Of the camera. */
    String name() {
        String s = camera != null ? camera.name() : album != null ? album.name() : spot != null ? spot.name() : "";
        return s.length() > 0 ? s : Ui.tr("Appareil photo", "Camera");
    }

    /** Gives what was already read, then the rest. */
    void photos(Photos p) {
        listing = p;
        p.photos(new ArrayList<Album.Item>(listed), listedAll);
    }

    void forget(Photos p) {
        if (listing == p) {
            listing = null;
        }
    }

    /** Changes each time a photo arrives on the phone. */
    long photos() {
        return photos;
    }

    void connect() {
        connect(true);
    }

    private void connect(boolean goodbye) {
        expected = "";
        end(goodbye);
        round++;
        message = "";
        help = Help.NONE;
        go(Step.SEARCHING);
        wifi.start();
    }

    /** password: null for an open network. */
    void choose(Wifi.Spot s, String password) {
        spot = s;
        message = "";
        help = Help.NONE;
        String known = passwords(s);
        go(Step.JOINING);
        if (password != null) {
            Ui.options(c).edit().putString("wifi " + s.ssid, password).apply();
        } else if (s.secured && known != null) {
            password = known;
        }
        wifi.join(s, password);
    }

    /** The password used last time, or null. */
    String passwords(Wifi.Spot s) {
        return Ui.options(c).getString("wifi " + s.ssid, null);
    }

    /** Since Android 10: opens the panel of the phone again, for cameras with a password. */
    void ask(String password) {
        message = "";
        help = Help.NONE;
        go(Step.SEARCHING);
        wifi.ask(password);
    }

    void quit() {
        expected = "";
        message = "";
        help = Help.NONE;
        end(true);
        go(Step.IDLE);
    }

    private void end(boolean goodbye) {
        if (!drop(goodbye)) {
            wifi.stop();
            return;
        }
        // the goodbye still needs the network
        final int now = round;
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (now == round) {
                    wifi.stop();
                }
            }
        }, goodbye ? 700 : 0);
    }

    /** Ends the session, but stays on the network. Whether there was one. */
    private boolean drop(boolean goodbye) {
        round++;
        main.removeCallbacks(away);
        Contact unfinished = opening;
        if (unfinished != null) {
            unfinished.giveUp();
        }
        if (contact != null) {
            contact.giveUp();
        }
        spot = null;
        spots = Collections.emptyList();
        final Camera old = camera;
        final Album oldAlbum = album;
        final Push oldPush = push;
        camera = null;
        album = null;
        push = null;
        contact = null;
        notice = "";
        listed.clear();
        listedAll = false;
        if (copier != null) {
            copier.stop();
            copier = null;
        }
        if (old != null) {
            old.close(goodbye);
        } else if (oldAlbum != null) {
            oldAlbum.close(goodbye);
        } else if (oldPush != null) {
            oldPush.close(goodbye);
        }
        return old != null || oldAlbum != null || oldPush != null || unfinished != null;
    }

    /** The live view runs. */
    void live() {
        wifi.signal(); // for the journal: a camera that is hard to hear can leave too
        // chosen while the live view was opening, the mode once left an NX3000 without images
        if (camera != null && !choices.isEmpty()) {
            camera.choose(choices);
        }
        choices = Collections.emptyMap();
        restarted = false;
    }

    /**
     * The live view is open but no image ever came. After an NX3000 left during a focus, this
     * lasts until its viewfinder is started again. The camera can do that without being
     * touched, by way of the photos on its card. False when this was already tried.
     */
    boolean restart() {
        if (step != Step.READY || camera == null || restarted || !switches()) {
            return false;
        }
        Journal.d("link: no image, starts the viewfinder of the camera again");
        restarted = true;
        choices = merged();
        change(true);
        return true;
    }

    /** Whether the viewfinder is being started again. */
    boolean restarting() {
        return step == Step.CHANGING && restarting;
    }

    /** What was chosen here. The older choices count too when the live view did not run since. */
    private Map<Setting, String> merged() {
        Map<Setting, String> all = new EnumMap<Setting, String>(Setting.class);
        all.putAll(choices);
        all.putAll(camera.choices());
        return all;
    }

    // ------------------------------------------------------------ the camera comes back

    /** The camera that left and is expected to come back, or "". */
    String expected() {
        return expected;
    }

    /**
     * The viewfinder was cut although its owner did not ask for it. Waits for the camera, and
     * goes on where it was. false: it is not worth it.
     */
    private boolean follow(int ms, boolean leave) {
        if (camera == null || step != Step.READY || present == null) {
            return false;
        }
        leftAt = SystemClock.elapsedRealtime();
        wifi.signal();
        times = leftAt - readyAt < SHORT_MS ? times + 1 : 1;
        if (times > TIMES) {
            Journal.d("back: it left " + times + " times");
            return false;
        }
        expected = name();
        choices = merged();
        greetIn(ms, leave);
        return true;
    }

    private void greetIn(int ms) {
        greetIn(ms, false);
    }

    /** leave: the network is about to close. */
    private void greetIn(int ms, final boolean leave) {
        drop(false);
        go(Step.SEARCHING);
        final int now = round;
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (now == round && step == Step.SEARCHING && (leave && wifi.leave() || !wifi.again())) {
                    wifi.start();
                }
            }
        }, ms);
    }

    /** Whether the camera is still expected, after an attempt that failed. */
    private boolean retry(int ms) {
        if (expected.length() == 0) {
            return false;
        }
        long gone = SystemClock.elapsedRealtime() - leftAt;
        Journal.d("back: not yet, after " + gone / 1000 + " s");
        // since Android 10 each attempt shows the panel of the phone
        if (Wifi.PANEL || gone > BACK_MS) {
            stopped(Ui.tr("L'appareil photo n'est pas revenu. Relance « Remote Viewfinder » dessus, puis réessaie.",
                    "The camera did not come back. Start “Remote Viewfinder” on it again, then retry."), Help.RETRY);
        } else {
            greetIn(ms);
        }
        return true;
    }

    private void back() {
        readyAt = SystemClock.elapsedRealtime();
        if (expected.length() == 0) {
            choices = Collections.emptyMap();
            return;
        }
        Journal.d("back: after " + (readyAt - leftAt) / 1000 + " s");
        expected = "";
        if (camera != null) {
            notice = Ui.tr("Liaison reprise", "Connected again");
        }
    }

    private void go(Step s) {
        if (s != step) {
            Journal.d("link: " + s);
        }
        if (s == Step.CONTACT || s == Step.IDLE) {
            Goodbye.to(c, s == Step.CONTACT);
        }
        step = s;
        locate();
        look();
        for (Watcher w : new ArrayList<Watcher>(watchers)) {
            w.link();
        }
    }

    /** The phone needs some time to know where it is, so it starts with the connection. Copies do not need it. */
    void locate() {
        locator.run(step != Step.IDLE && album == null && push == null);
    }

    private void stopped(String why, Help what) {
        stopped(why, what, false);
    }

    private void stopped(String why, Help what, boolean goodbye) {
        Journal.d("link: " + why);
        message = why;
        help = what;
        expected = "";
        end(goodbye);
        go(Step.IDLE);
    }

    void show(Screen s) {
        screen = s;
        here(s, true);
    }

    void hide(Screen s) {
        if (screen == s) {
            screen = null;
        }
        here(s, false);
    }

    /** Whether somebody looks at this screen, which needs the camera. A screen can end after the next one began. */
    void here(Object who, boolean yes) {
        if (yes) {
            present = who;
        } else if (present == who) {
            present = null;
        }
        look();
    }

    private void look() {
        main.removeCallbacks(away);
        if (present == null && step == Step.READY) {
            main.postDelayed(away, AWAY_MS);
        }
    }

    private final Runnable away = new Runnable() {
        @Override
        public void run() {
            if (copier != null && copier.running()) {
                look(); // later
                return;
            }
            stopped(Ui.tr("La liaison a été coupée car l'app était en arrière-plan.", "The link was closed because the app was in the background."), Help.NONE, true);
        }
    };

    // -------------------------------------------------------------------------- Wi-Fi

    @Override
    public void found(List<Wifi.Spot> found) {
        if (step != Step.SEARCHING && step != Step.CHOOSING) {
            return;
        }
        spots = found;
        if (found.size() == 1 && step == Step.SEARCHING && (!found.get(0).secured || passwords(found.get(0)) != null)) {
            choose(found.get(0), null);
        } else {
            go(Step.CHOOSING);
        }
    }

    @Override
    public void searching() {
        if (step == Step.JOINING) {
            go(Step.SEARCHING);
        }
    }

    @Override
    public void problem(int what) {
        switch (what) {
            case Wifi.OFF:
                stopped(Ui.tr("Le Wi-Fi du téléphone est éteint.", "The Wi-Fi of the phone is off."), Help.WIFI);
                break;
            case Wifi.NO_PERMISSION:
                stopped(Ui.tr("Android demande l'accès à la position pour chercher un réseau Wi-Fi. L'app ne lit pas ta position, sauf si tu choisis de la mettre dans les photos.",
                        "Android needs the location permission to look for a Wi-Fi network. The app does not read your location, unless you choose to have it in the photos."), Help.ALLOW);
                break;
            case Wifi.LOCATION_OFF:
                stopped(Ui.tr("Active la localisation du téléphone : sans elle, Android ne donne pas la liste des réseaux Wi-Fi.",
                        "Turn on the location of the phone: without it, Android does not give the list of Wi-Fi networks."), Help.LOCATION);
                break;
            case Wifi.PASSWORD: {
                Wifi.Spot s = spot;
                stopped(Ui.tr("Mot de passe refusé.", "The password was refused."), Help.PASSWORD);
                spot = s;
                break;
            }
            case Wifi.NOTHING:
                if (retry(1000)) {
                    break;
                }
                stopped(Ui.tr("Aucun appareil trouvé. Vérifie que « Remote Viewfinder » ou « MobileLink » est ouvert sur l'appareil photo.",
                        "No camera found. Check that “Remote Viewfinder” or “MobileLink” is open on the camera."), Help.RETRY);
                break;
            default:
                if (retry(1000)) {
                    break;
                }
                stopped(Ui.tr("Le téléphone n'a pas réussi à rejoindre le Wi-Fi de l'appareil photo.",
                        "The phone could not join the Wi-Fi of the camera."), Help.RETRY);
                break;
        }
    }

    @Override
    public void lost() {
        if (step == Step.CHANGING) {
            connect(false); // its network starts again too
            return;
        }
        if (expected.length() > 0 && SystemClock.elapsedRealtime() - leftAt < BACK_MS) {
            greetIn(GONE_MS); // it closes its network before it comes back
            return;
        }
        if (follow(BY_ITSELF_MS, false)) {
            return;
        }
        stopped(Ui.tr("Le Wi-Fi de l'appareil photo a disparu.", "The Wi-Fi of the camera is gone."), Help.RETRY);
    }

    @Override
    public void joined(final String host, final String phone) {
        if (step == Step.CONTACT || step == Step.PERMISSION || step == Step.READY || step == Step.CHANGING) {
            return;
        }
        restarted = false;
        go(Step.CONTACT);
        wifi.stayAwake(true);
        final int now = round;
        new Thread("connect") {
            @Override
            public void run() {
                Contact found = null;
                Camera ready = null;
                Push receiving = null;
                IOException why = null;
                for (int turn = 0; turn < 2 && found == null && now == round; turn++) {
                    Contact next = new Contact(host, phone, Ui.id(c));
                    try {
                        opening = next;
                        if (now != round) {
                            next.giveUp();
                        }
                        next.open(progress(now));
                        found = next;
                        Journal.d("connected: " + found.name() + ", " + found.mode());
                        if (found.mode() == Contact.Mode.VIEWFINDER) {
                            Contact there = found;
                            found = null;
                            ready = Camera.connect(there); // closes it when it fails
                            found = there;
                        } else if (found.mode() == Contact.Mode.PUSH) {
                            receiving = new Push(found);
                            receiving.start(copier());
                        }
                    } catch (IOException e) {
                        Journal.d("connect: " + e);
                        why = e;
                        if (receiving != null) {
                            receiving.close(false);
                            receiving = null;
                            found = null;
                        }
                        if (e instanceof Contact.Refused) {
                            break;
                        }
                    } finally {
                        if (opening == next) {
                            opening = null;
                        }
                    }
                }
                final Contact result = found;
                final Camera viewfinder = ready;
                final Push pushed = receiving;
                final IOException reason = why;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (now != round) {
                            if (viewfinder != null) {
                                viewfinder.close(true);
                            } else if (pushed != null) {
                                pushed.close(true);
                            } else if (result != null) {
                                new Album(result).close(true);
                            }
                        } else if (result == null) {
                            refused(reason);
                        } else {
                            ready(result, viewfinder, pushed);
                            if (now == round) {
                                back();
                                go(Step.READY);
                            }
                        }
                    }
                });
            }
        }.start();
    }

    private Contact.Progress progress(final int now) {
        return new Contact.Progress() {
            @Override
            public void waitingForPermission() {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (now == round && (step == Step.CONTACT || step == Step.CHANGING)) {
                            go(Step.PERMISSION);
                        }
                    }
                });
            }
        };
    }

    private void ready(Contact there, Camera viewfinder, Push pushed) {
        final int now = round;
        contact = there;
        if (viewfinder != null) {
            camera = viewfinder;
            viewfinder.start(this);
        } else if (pushed != null) {
            push = pushed;
        } else {
            album = new Album(there);
            album.start(new Album.Listener() {
                @Override
                public void found(final List<Album.Item> more, final boolean all) {
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (now == round) {
                                listed.addAll(more);
                                listedAll |= all;
                                if (listing != null) {
                                    listing.photos(more, all);
                                }
                            }
                        }
                    });
                }

                @Override
                public void failed(String detail) {
                    Journal.d("album: " + detail);
                    found(new ArrayList<Album.Item>(), true); // what was read can still be copied
                }

                @Override
                public void gone(String detail) {
                    Link.this.left(now, detail);
                }
            });
        }
    }

    // ---------------------------------------------------------------- the other screen

    /** Whether the camera can go from the viewfinder to the photos on its card, and back, without being touched. */
    boolean switches() {
        Contact there = contact;
        return there != null && there.switches();
    }

    /**
     * Goes from the one to the other. The live view must be closed. While this lasts,
     * camera() or album() is still the one to be left.
     */
    void change() {
        change(false);
    }

    /** back: only to come back at once. */
    private void change(final boolean back) {
        if (step != Step.READY || !switches()) {
            return;
        }
        restarting = back;
        final Contact there = contact;
        final Camera viewfinder = camera;
        final Album card = album;
        if (copier != null) {
            copier.stop();
        }
        go(Step.CHANGING);
        final int now = round;
        new Thread("change") {
            @Override
            public void run() {
                boolean changed = false;
                Camera ready = null;
                IOException why = null;
                try {
                    if (viewfinder != null) {
                        Thread.sleep(CLOSED_MS);
                        viewfinder.change();
                    } else {
                        card.change();
                    }
                    changed = true;
                    there.again(progress(now));
                    Journal.d("changed: " + there.mode());
                    if (back) {
                        new Album(there).change();
                        there.again(progress(now));
                        Journal.d("changed: " + there.mode());
                    }
                    if (back || viewfinder == null) {
                        ready = Camera.connect(there);
                    }
                } catch (IOException e) {
                    Journal.d("change: " + e);
                    why = e;
                } catch (InterruptedException e) {
                    why = new IOException("interrupted");
                }
                final boolean done = changed;
                final Camera opened = ready;
                final IOException reason = why;
                if (done && reason != null) {
                    there.close(false);
                }
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (now != round) {
                            if (opened != null) {
                                opened.close(true);
                            } else if (done) {
                                new Album(there).close(true);
                            }
                            return;
                        }
                        changed(there, viewfinder, done, opened, reason);
                    }
                });
            }
        }.start();
    }

    private void changed(Contact there, Camera before, boolean done, Camera opened, IOException reason) {
        if (reason == null) {
            round++; // the session before has nothing more to say
            camera = null;
            album = null;
            copier = null;
            listed.clear();
            listedAll = false;
            ready(there, opened, null);
            go(Step.READY);
        } else if (done || !(reason instanceof Contact.Refused)) {
            refused(reason);
        } else if (there.left() || before != null && before.gone()) {
            connect(false);
        } else {
            notice = restarting ? noImage() : before == null ? Ui.tr("L'appareil photo n'a pas ouvert le viseur. Vérifie son objectif.", "The camera did not open the viewfinder. Check its lens.")
                    : Ui.tr("L'appareil photo n'a pas ouvert les photos de sa carte.", "The camera did not open the photos on its card.");
            go(Step.READY);
        }
    }

    static String noImage() {
        return Ui.tr("Pas d'image. Relance « Remote Viewfinder » sur l'appareil photo.", "No image. Start “Remote Viewfinder” on the camera again.");
    }

    /** What the next screen has to say when it opens, once. */
    String notice() {
        String s = notice;
        notice = "";
        return s;
    }

    private void refused(IOException e) {
        int why = e instanceof Contact.Refused ? ((Contact.Refused) e).reason : 0;
        if ((why == 0 || why == Contact.Refused.NO_MODE) && retry(3000)) {
            return;
        }
        if (why == Contact.Refused.OTHER_MODE) {
            stopped(Ui.tr("L'app ne connaît pas le mode Wi-Fi choisi sur l'appareil photo. Choisis « Remote Viewfinder » ou « MobileLink ».",
                    "The app does not know the Wi-Fi mode chosen on the camera. Choose “Remote Viewfinder” or “MobileLink”."), Help.RETRY);
        } else if (why == Contact.Refused.NO_MODE) {
            stopped(Ui.tr("L'appareil photo a quitté son mode Wi-Fi. Relance « Remote Viewfinder » ou « MobileLink » et réessaie.",
                    "The camera left its Wi-Fi mode. Start “Remote Viewfinder” or “MobileLink” again and retry."), Help.RETRY);
        } else if (why == Contact.Refused.NOT_ALLOWED) {
            stopped(Ui.tr("L'appareil photo n'a pas autorisé ce téléphone. Réessaie et accepte sur son écran.",
                    "The camera did not allow this phone. Try again and accept on its screen."), Help.RETRY);
        } else if (why == Contact.Refused.OTHER_PHONE) {
            stopped(Ui.tr("Un autre téléphone est déjà relié à l'appareil photo.", "Another phone is already connected to the camera."), Help.RETRY);
        } else {
            stopped(Ui.tr("L'appareil photo n'a pas répondu. Relance son mode Wi-Fi et réessaie.",
                    "The camera did not answer. Start its Wi-Fi mode again and retry."), Help.RETRY);
        }
    }

    // ------------------------------------------------------------- camera, any thread

    /** One call for many changes. */
    private final Runnable tell = new Runnable() {
        @Override
        public void run() {
            Screen s = screen;
            if (s != null) {
                s.changed();
            }
        }
    };

    @Override
    public void changed() {
        main.removeCallbacks(tell);
        main.post(tell);
    }

    @Override
    public void reopen() {
        Screen s = screen;
        if (s != null) {
            s.reopen();
        }
    }

    @Override
    public void liveView(boolean allowed) {
        Screen s = screen;
        if (s != null) {
            s.liveView(allowed);
        }
    }

    @Override
    public void failed(final Camera.Problem problem, String detail) {
        Journal.d("problem: " + problem + " " + detail);
        main.post(new Runnable() {
            @Override
            public void run() {
                Screen s = screen;
                if (s != null) {
                    s.failed(problem);
                }
            }
        });
    }

    @Override
    public void gone(String detail) {
        left(round, detail);
    }

    private void left(final int now, final String detail) {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (now != round || step == Step.IDLE || step == Step.CHANGING) {
                    return;
                }
                if (follow(Wifi.PANEL ? CLOSES_PANEL_MS : CLOSES_MS, true)) {
                    return;
                }
                if (detail.equals(Camera.LEFT_AFTER_FOCUS)) {
                    stopped(Ui.tr("L'appareil photo coupe la liaison pendant la mise au point. Essaie avec plus de lumière, ou la mise au point manuelle.",
                            "The camera closes the link while it focuses. Try with more light, or focus by hand."), Help.RETRY);
                } else {
                    stopped(Ui.tr("L'appareil photo a coupé la liaison.", "The camera closed the link."), Help.RETRY);
                }
            }
        });
    }

    /** Whether photos are kept on the phone: the camera has a setting for it. */
    static boolean keeps(Camera cam) {
        State s = cam.state();
        return s.values(Setting.STORAGE).isEmpty() || cam.value(Setting.STORAGE).toUpperCase(Locale.ENGLISH).contains("PHONE");
    }

    @Override
    public void taken(String file) {
        if (Locator.wanted(c)) {
            locator.places.taken(file, System.currentTimeMillis(), locator.position());
        }
    }

    @Override
    public void coming(Photo p) {
        Bitmap b = Store.upright(BitmapFactory.decodeByteArray(p.data, 0, p.data.length), p.rotation);
        if (b == null) {
            return;
        }
        final Viewfinder.Review r = new Viewfinder.Review(new Paper.Image(b), p.name, p.shutter, p.aperture, p.iso, false, false, false, false);
        main.post(new Runnable() {
            @Override
            public void run() {
                Screen s = screen;
                if (s != null) {
                    s.coming(r);
                }
            }
        });
    }

    @Override
    public void photo(final Photo p) {
        Camera cam = camera;
        final boolean keep = cam != null && keeps(cam);
        Position place = null;
        if (Locator.wanted(c)) {
            locator.places.dated(p.name, p.date);
            place = locator.places.of(p.name, p.date);
        }
        final byte[] tagged = place == null ? null : Gps.tag(p.data, p.data.length, place);
        // main thread: what became of the copy, and what is on the screen
        final int[] copied = {0};
        final Viewfinder.Review[] shown = {null};
        if (keep) {
            disk.execute(new Runnable() {
                @Override
                public void run() {
                    boolean kept = false;
                    try {
                        Store.save(c, p.name, tagged == null ? p.data : tagged);
                        Journal.d("saved: " + p.name + (tagged == null ? "" : " with its position"));
                        kept = true;
                    } catch (IOException e) {
                        Journal.e("not saved", e);
                    } catch (RuntimeException e) {
                        Journal.e("not saved", e);
                    }
                    final int result = kept ? 1 : -1;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            copied[0] = result;
                            if (shown[0] != null) {
                                shown[0].setSaved(result > 0);
                                shown[0].setNotSaved(result < 0);
                            }
                            photos++;
                            changed();
                        }
                    });
                }
            });
        }
        if (screen == null) {
            return;
        }
        Bitmap b = null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(p.data, 0, p.data.length, o);
            int side = Math.min(c.getResources().getDisplayMetrics().widthPixels, c.getResources().getDisplayMetrics().heightPixels);
            o = Store.reduced(Math.max(o.outWidth, o.outHeight), Math.min(o.outWidth, o.outHeight), side, side * 2 / 3);
            b = Store.upright(BitmapFactory.decodeByteArray(p.data, 0, p.data.length, o), p.rotation);
        } catch (OutOfMemoryError e) {
            Journal.d("photo: " + e);
        }
        final Paper.Image image = b == null ? null : new Paper.Image(b);
        final boolean known = place != null;
        main.post(new Runnable() {
            @Override
            public void run() {
                Screen s = screen;
                if (s != null) {
                    shown[0] = new Viewfinder.Review(image, p.name, p.shutter, p.aperture, p.iso, p.name.endsWith("_SMALL.JPG"), known,
                            copied[0] > 0, copied[0] < 0);
                    s.photo(shown[0]);
                }
            }
        });
    }
}
