package io.github.ahhj93.nxmanualremote;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import io.github.ahhj93.nxmanualremote.cam.Album;
import io.github.ahhj93.nxmanualremote.cam.Camera;
import io.github.ahhj93.nxmanualremote.cam.Contact;
import io.github.ahhj93.nxmanualremote.cam.Gps;
import io.github.ahhj93.nxmanualremote.cam.Photo;
import io.github.ahhj93.nxmanualremote.cam.Position;
import io.github.ahhj93.nxmanualremote.cam.Push;
import io.github.ahhj93.nxmanualremote.cam.Setting;
import io.github.ahhj93.nxmanualremote.cam.State;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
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

        void photo(Review review);

        void failed(Camera.Problem problem);
    }

    /** The list of what is on the card, as it is read. Main thread. */
    interface Photos {
        void photos(List<Album.Item> more, boolean end);
    }

    /** The photo just taken, or why there is none. */
    static final class Review {
        Bitmap bitmap;
        String name = "";
        /** What the photo says of its exposure, or "". */
        String shutter = "", aperture = "", iso = "";
        /** Its position is known. */
        boolean place;
        /** The camera only sends a reduced copy. */
        boolean small;
        /** null when it is on the phone or was not to be kept. */
        volatile String notSaved;
        volatile Uri saved;
    }

    /** The viewfinder is left when nobody looks at it for that long. */
    private static final long AWAY_MS = 120000;
    /** Between the end of the live view and the change of mode. */
    private static final int CLOSED_MS = 200;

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
        message = "";
        help = Help.NONE;
        end(true);
        go(Step.IDLE);
    }

    private void end(boolean goodbye) {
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
        if (old != null || oldAlbum != null || oldPush != null || unfinished != null) {
            if (old != null) {
                old.close(goodbye);
            } else if (oldAlbum != null) {
                oldAlbum.close(goodbye);
            } else if (oldPush != null) {
                oldPush.close(goodbye);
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
        } else {
            wifi.stop();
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
                stopped(Ui.tr("Aucun appareil trouvé. Vérifie que « Remote Viewfinder » ou « MobileLink » est ouvert sur l'appareil photo.",
                        "No camera found. Check that “Remote Viewfinder” or “MobileLink” is open on the camera."), Help.RETRY);
                break;
            default:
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
        stopped(Ui.tr("Le Wi-Fi de l'appareil photo a disparu.", "The Wi-Fi of the camera is gone."), Help.RETRY);
    }

    @Override
    public void joined(final String host, final String phone) {
        if (step == Step.CONTACT || step == Step.PERMISSION || step == Step.READY || step == Step.CHANGING) {
            return;
        }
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
        if (step != Step.READY || !switches()) {
            return;
        }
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
                    if (viewfinder == null) {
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
            notice = before == null ? Ui.tr("L'appareil photo n'a pas ouvert le viseur. Vérifie son objectif.", "The camera did not open the viewfinder. Check its lens.")
                    : Ui.tr("L'appareil photo n'a pas ouvert les photos de sa carte.", "The camera did not open the photos on its card.");
            go(Step.READY);
        }
    }

    /** What the next screen has to say when it opens, once. */
    String notice() {
        String s = notice;
        notice = "";
        return s;
    }

    private void refused(IOException e) {
        int why = e instanceof Contact.Refused ? ((Contact.Refused) e).reason : 0;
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
                if (detail.equals(Camera.LEFT_AFTER_FOCUS)) {
                    stopped(Ui.tr("L'appareil photo n'a pas pu faire la mise au point et a quitté le mode. Cela arrive quand il fait trop sombre.",
                            "The camera could not focus and left the mode. This happens when it is too dark."), Help.RETRY);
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
    public void photo(final Photo p) {
        Camera cam = camera;
        final boolean keep = cam != null && keeps(cam);
        final Review r = new Review();
        r.name = p.name;
        r.shutter = p.shutter;
        r.aperture = p.aperture;
        r.iso = p.iso;
        r.small = p.name.endsWith("_SMALL.JPG");
        Position place = null;
        if (Locator.wanted(c)) {
            locator.places.dated(p.name, p.date);
            place = locator.places.of(p.name, p.date);
        }
        r.place = place != null;
        final byte[] tagged = place == null ? null : Gps.tag(p.data, p.data.length, place);
        if (keep) {
            disk.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        r.saved = Store.save(c, p.name, tagged == null ? p.data : tagged);
                        Journal.d("saved: " + p.name + (tagged == null ? "" : " with its position"));
                    } catch (IOException e) {
                        Journal.e("not saved", e);
                        r.notSaved = String.valueOf(e.getMessage());
                    } catch (RuntimeException e) {
                        Journal.e("not saved", e);
                        r.notSaved = String.valueOf(e.getMessage());
                    }
                    main.post(new Runnable() {
                        @Override
                        public void run() {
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
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(p.data, 0, p.data.length, o);
            int side = Math.min(c.getResources().getDisplayMetrics().widthPixels, c.getResources().getDisplayMetrics().heightPixels);
            o = Store.reduced(Math.max(o.outWidth, o.outHeight), Math.min(o.outWidth, o.outHeight), side, side * 2 / 3);
            r.bitmap = Store.upright(BitmapFactory.decodeByteArray(p.data, 0, p.data.length, o), p.rotation);
        } catch (OutOfMemoryError e) {
            Journal.d("photo: " + e);
        }
        main.post(new Runnable() {
            @Override
            public void run() {
                Screen s = screen;
                if (s != null) {
                    s.photo(r);
                }
            }
        });
    }
}
