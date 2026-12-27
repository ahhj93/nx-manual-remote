import io.github.ahhj93.nxmanualremote.cam.Aim;
import io.github.ahhj93.nxmanualremote.cam.Album;
import io.github.ahhj93.nxmanualremote.cam.AviReader;
import io.github.ahhj93.nxmanualremote.cam.Camera;
import io.github.ahhj93.nxmanualremote.cam.Contact;
import io.github.ahhj93.nxmanualremote.cam.Gps;
import io.github.ahhj93.nxmanualremote.cam.H264;
import io.github.ahhj93.nxmanualremote.cam.Http;
import io.github.ahhj93.nxmanualremote.cam.Late;
import io.github.ahhj93.nxmanualremote.cam.Log;
import io.github.ahhj93.nxmanualremote.cam.Nudge;
import io.github.ahhj93.nxmanualremote.cam.Peaks;
import io.github.ahhj93.nxmanualremote.cam.Photo;
import io.github.ahhj93.nxmanualremote.cam.Places;
import io.github.ahhj93.nxmanualremote.cam.Position;
import io.github.ahhj93.nxmanualremote.cam.Push;
import io.github.ahhj93.nxmanualremote.cam.Setting;
import io.github.ahhj93.nxmanualremote.cam.State;
import io.github.ahhj93.nxmanualremote.cam.Tagger;
import java.io.BufferedInputStream;
import java.io.InputStream;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** A whole session with fake_camera.py, without Android. Run by test.sh. */
public final class SessionTest implements Camera.Listener {
    private static final List<String> seen = Collections.synchronizedList(new ArrayList<String>());
    private static int failures;
    private static Camera camera;

    private static void check(String what, boolean ok) {
        System.out.println((ok ? "ok    " : "FAIL  ") + what);
        failures += ok ? 0 : 1;
    }

    /** What the listener was told since the last time. */
    private static volatile String exposure = "";
    private static volatile Photo sent;
    private static volatile String taken = "";
    /** The small image of the photo that arrives, and how much of it was there. */
    private static volatile Photo small;
    private static volatile int smallAt = -1;

    private static String told() {
        String s = seen.toString();
        seen.clear();
        return s;
    }

    private static void idle() throws InterruptedException {
        Thread.sleep(60);
        for (int i = 0; i < 500 && (camera.working() || camera.phase() != Camera.Phase.READY); i++) {
            Thread.sleep(20);
        }
    }

    private static void set(Setting s, String value) throws InterruptedException {
        camera.set(s, value);
        check(s + " = " + value + " at once", camera.value(s).equals(value));
        idle();
        check(s + " = " + value, camera.state().current(s).equals(value));
    }

    /** Two contours of the same contrast, one sharp and one blurred, in an image with some noise. */
    private static void contours() {
        int w = 640;
        int h = 480;
        int stride = 672;
        int start = 5;
        Random random = new Random(1);
        byte[] y = new byte[start + stride * h];
        for (int v = 0; v < h; v++) {
            for (int u = 0; u < w; u++) {
                double sharp = u < 200 ? 0 : 1;
                double blurred = Math.min(1, Math.max(0, (u - 440) / 12.0));
                y[start + v * stride + u] = (byte) (50 + 60 * sharp + 60 * blurred + 2 * random.nextGaussian());
            }
        }
        Peaks peaks = new Peaks();
        byte[] mask = new byte[w * h];
        int before = 0;
        for (int level = Peaks.LOW; level <= Peaks.HIGH; level++) {
            int all = peaks.find(y, start, stride, w, h, level, mask, w);
            int near = 0;
            for (int i = 0; i < mask.length; i++) {
                near += mask[i] != 0 && Math.abs(i % w - 200) < 4 ? 1 : 0;
            }
            check("contours, level " + level + ": " + near + " pixels on the sharp one, " + (all - near) + " elsewhere",
                    near > h * 3 / 2 && all - near < h / 20 && all >= before);
            before = all;
        }
    }

    /** The first image of an NX3000 has its headers twice. */
    private static void headers() {
        byte[] image = {0, 0, 0, 1, 0x67, 1, 2, 3, 0, 0, 0, 1, 0x68, 4, 0, 0, 1, 0x67, 1, 2, 3, 0, 0, 1, 0x68, 4, 0, 0, 1, 0x65, 5, 6, 9, 9};
        byte[] wanted = {0, 0, 0, 1, 0x67, 7, 0, 0, 0, 1, 0x68, 4, 0, 0, 1, 0x67, 7, 0, 0, 1, 0x68, 4, 0, 0, 1, 0x65, 5, 6};
        check("both headers replaced", java.util.Arrays.equals(H264.replace(image, image.length - 2, new byte[] {0x67, 7}), wanted));
        byte[] none = {0, 0, 1, 0x41, 5, 6, 9};
        check("no header", java.util.Arrays.equals(H264.replace(none, 6, new byte[] {0x67, 7}), java.util.Arrays.copyOf(none, 6)));
    }

    /** The lens is switched to manual focus during the session. */
    private static void byHand(State state, boolean told) throws Exception {
        camera.focusAt(30, 30);
        idle();
        check("focus", camera.focus() == Camera.Focus.GOOD && !state.manualFocus());
        Thread.sleep(1000);
        if (told) {
            check("manual focus was told", state.manualFocus());
            Thread.sleep(2200);
            check("and automatic again", !state.manualFocus());
            camera.focusAt(40, 40);
            idle();
            check("focus again", camera.focus() == Camera.Focus.GOOD);
        } else {
            camera.focusAt(40, 40);
            idle();
            check("manual focus is known from the answer", state.manualFocus() && camera.focus() == Camera.Focus.NONE);
        }
        check("speeds without a flash", !state.values(Setting.SHUTTER).contains("1/4000"));
        set(Setting.FLASH, "Fill-in");
        set(Setting.FLASH, "Off");
        Thread.sleep(300);
        check("the fast speeds are there", state.values(Setting.SHUTTER).contains("1/4000"));
        set(Setting.FLASH, "2nd_Curtain");
        Thread.sleep(300);
        check("not with a flash", !state.values(Setting.SHUTTER).contains("1/4000"));
        camera.close(true);
        end();
    }

    /** The camera leaves during a focus and comes back with other settings. */
    private static void comeBack(String[] a) throws Exception {
        set(Setting.ISO, "1600");
        set(Setting.MODE, "A");
        set(Setting.APERTURE, "F8.0");
        told();
        camera.focusAt(20, 60);
        for (int i = 0; i < 60 && !seen.contains("gone focus"); i++) {
            Thread.sleep(50);
        }
        check("left while it focused", seen.contains("gone focus"));
        java.util.Map<Setting, String> before = camera.choices();
        check("what was chosen: " + before, before.toString().equals("{MODE=A, APERTURE=F8.0, ISO=1600}"));
        camera.close(false);
        // the camera still is without a mode: the contact waits for it
        Thread.sleep(2000);
        Contact again = new Contact(a[0], a[1], "02:12:34:56:78:9a");
        again.open(null);
        camera = Camera.connect(again);
        camera.start(new SessionTest());
        check("its first settings", camera.value(Setting.ISO).equals("400") && camera.value(Setting.MODE).equals("M"));
        camera.choose(before);
        idle();
        check("the same as before", camera.value(Setting.ISO).equals("1600") && camera.value(Setting.MODE).equals("A") && camera.value(Setting.APERTURE).equals("F8.0"));
        check("for the next time too", camera.choices().equals(before));
        camera.close(true);
        end();
    }

    /** The position in a photo, whole or as it comes from the card. */
    private static void position(final byte[] photo) throws Exception {
        final Position there = new Position(-33.8567844, 151.2152967, 12.3, 5, 1798299494000L);
        byte[] out = Gps.tag(photo, photo.length, there);
        Position read = Gps.of(out);
        check("position in the photo", Gps.of(photo) == null && Math.abs(read.latitude - there.latitude) < 1e-7 && Math.abs(read.longitude - there.longitude) < 1e-7);
        byte[] end = java.util.Arrays.copyOfRange(photo, photo.length - 50000, photo.length);
        check("the image is the same", out.length == photo.length + Gps.ADDED
                && java.util.Arrays.equals(end, java.util.Arrays.copyOfRange(out, out.length - end.length, out.length)));
        check("a position is never replaced", Gps.tag(out, out.length, there) == null);
        check("a photo cut short", Gps.tag(photo, 12, there) == null && Gps.tag(new byte[] {1, 2, 3, 4, 5}, 5, there) == null);
        for (final boolean known : new boolean[] {true, false}) {
            java.io.ByteArrayOutputStream file = new java.io.ByteArrayOutputStream();
            Tagger t = new Tagger(file, new Tagger.Places() {
                @Override
                public Position at(String date) {
                    return known && date.equals("2026:12:26 15:28:14") ? there : null;
                }
            });
            for (int i = 0; i < photo.length; i += 4096) {
                t.write(photo, i, Math.min(4096, photo.length - i));
            }
            t.end();
            check("copied " + (known ? "with its position" : "as it is"), java.util.Arrays.equals(file.toByteArray(), known ? out : photo));
        }
    }

    /** Which photo of the card was taken where. */
    private static void places() throws Exception {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy:MM:dd HH:mm:ss", java.util.Locale.ENGLISH);
        java.io.File file = java.io.File.createTempFile("places", "");
        long t = f.parse("2026:12:26 15:00:00").getTime();
        Position one = new Position(1, 1, Double.NaN, 5, t);
        Position two = new Position(2, 2, 100, 5, t);
        Places p = new Places(file.getPath());
        p.taken("SAM_0001.SRW", t, one);
        check("before the clock is known", p.of("SAM_0001.JPG", "2026:12:26 14:00:02") != null && p.of("SAM_0001.JPG", "2026:12:29 15:00:00") == null);
        p.taken("SAM_0002.JPG", t + 60000, two);
        p.dated("SAM_0002.JPG", "2026:12:26 14:01:01"); // an hour late
        p.taken("SAM_0003.JPG", t + 120000, null);
        check("not known yet", p.of("SAM_0003.JPG", "2026:12:26 14:02:01") == null);
        p.found(two, t + 150000);
        p.taken("", t + 200000, one);
        p = new Places(file.getPath());
        check("exact", p.of("SAM_0002_SMALL.JPG", "2026:12:26 14:01:01").latitude == 2);
        check("same name, another day", p.of("SAM_0002.JPG", "2026:12:20 14:01:01") == null && p.of("SAM_0001.JPG", "2026:12:26 15:00:02") == null);
        check("by the clock", p.of("SAM_0001.JPG", "2026:12:26 14:00:02").latitude == 1);
        check("known a little later", p.of("SAM_0003.JPG", "2026:12:26 14:02:01").latitude == 2);
        check("burst", p.of("SAM_0004.JPG", "2026:12:26 14:03:18").latitude == 1 && p.of("SAM_0009.JPG", "2026:12:26 14:10:00") == null);
        check("no date", p.of("SAM_0001.JPG", "") == null);
        p.taken("SAM_0010.JPG", t + 70L * 24 * 3600000, one);
        check("forgotten after two months", p.of("SAM_0002.JPG", "2026:12:26 14:01:01") == null);
        file.delete();
    }

    public static void main(String[] a) throws Exception {
        final boolean verbose = System.getenv("VERBOSE") != null;
        Log.to(new Log.Sink() {
            @Override
            public void write(String line) {
                if (verbose) {
                    System.out.println("      " + line);
                }
            }
        });
        late();
        aim();
        contours();
        headers();
        places();
        givenUp(a);
        Contact contact = new Contact(a[0], a[1], "02:12:34:56:78:9a");
        contact.open(null);
        List<String> options = java.util.Arrays.asList(a);
        String change = options.contains("--switch") ? options.get(options.indexOf("--switch") + 1) : "";
        String flash = options.contains("--flash") ? options.get(options.indexOf("--flash") + 1) : "";
        if (contact.mode() == Contact.Mode.ALBUM && change.length() > 0) {
            Album album = new Album(contact);
            boolean refused = refused(null, album);
            check("change to the viewfinder", refused == change.matches("refuse|stay"));
            if (refused) {
                album(contact);
            }
            contact.again(null);
        } else if (contact.mode() == Contact.Mode.ALBUM) {
            album(contact);
        } else if (contact.mode() == Contact.Mode.PUSH) {
            push(contact);
        }
        camera = Camera.connect(contact);
        camera.start(new SessionTest());
        State state = camera.state();
        if (options.contains("--back")) {
            comeBack(a);
        }
        if (flash.equals("off")) {
            check("no flash", state.noFlash() && !state.available(Setting.FLASH) && camera.value(Setting.FLASH).equals("Off"));
            camera.close(true);
            end();
        } else if (flash.equals("moves")) {
            check("a flash", !state.noFlash() && state.available(Setting.FLASH));
            set(Setting.FLASH, "2nd_Curtain");
            for (int i = 0; i < 60 && !state.noFlash(); i++) {
                Thread.sleep(50);
            }
            check("taken off", state.noFlash() && !state.available(Setting.FLASH) && camera.value(Setting.FLASH).equals("Off"));
            Thread.sleep(700);
            check("still off once asked", state.noFlash());
            for (int i = 0; i < 80 && !camera.value(Setting.FLASH).equals("Fill-in"); i++) {
                Thread.sleep(50);
            }
            check("put back, with the mode of the camera: " + camera.value(Setting.FLASH), state.available(Setting.FLASH) && camera.value(Setting.FLASH).equals("Fill-in"));
            camera.close(true);
            end();
        }
        if (options.contains("--by-hand")) {
            byHand(state, options.contains("told"));
        }
        if (!camera.has(Setting.SHUTTER)) {
            simple(state);
        }
        check("name", camera.name().equals("NX3000"));
        check("mode", state.current(Setting.MODE).equals("M"));
        check("speeds", state.available(Setting.SHUTTER) && state.values(Setting.SHUTTER).size() == 17);
        check("no compensation in M", !state.available(Setting.EV));
        check("bars of 3:2", state.bars()[0] == 0 && state.bars()[1] == 28);
        liveView();
        nudged();
        if (options.contains("--photo-speed")) {
            slowly(options.contains("--photo-cut"));
            return;
        }

        set(Setting.ISO, "1600");
        set(Setting.SHUTTER, "1/60");
        set(Setting.STORAGE, "Smartphone+Camera");
        check("nothing told", told().equals("[]"));
        set(Setting.STREAM, "low");
        check("live view opened again", told().equals("[reopen]") && camera.stream()[2].contains("qvga"));

        camera.focusAt(25, 21);
        idle();
        check("focus", camera.focus() == Camera.Focus.GOOD && camera.focusX() == 25);

        camera.press();
        Thread.sleep(800);
        check("waits for the finger", camera.phase() == Camera.Phase.FOCUSED);
        camera.release(true);
        idle();
        check("photo", told().equals("[live false, photo SAM_8843.JPG, live true]"));
        check("what the photo says: " + exposure, exposure.equals("1/40 F4.5 1600"));
        check("its small image before it", small != null && small.shutter.equals("1/40") && small.name.equals("SAM_8843.JPG") && small.data.length < 20000
                && small.data[1] == (byte) 0xD8 && camera.loading() == -1);
        check("the name of the photo: " + taken, taken.startsWith("SAM_") && sent.date.equals("2026:12:26 15:28:14"));
        position(sent.data);
        camera.press();
        Thread.sleep(600);
        camera.release(false);
        idle();
        check("finger moved away", told().equals("[]"));

        set(Setting.DRIVE, "Timer (2sec)");
        camera.press();
        camera.release(true);
        Thread.sleep(900);
        check("countdown", camera.countdown() == 2 && camera.phase() == Camera.Phase.COUNTDOWN);
        idle();
        check("photo after it", told().equals("[live false, photo SAM_8844.JPG, live true]"));
        camera.press();
        camera.release(true);
        Thread.sleep(900);
        camera.press();
        idle();
        check("countdown stopped", told().equals("[]"));

        set(Setting.DRIVE, "Continuous");
        camera.press();
        Thread.sleep(1200);
        check("burst", camera.phase() == Camera.Phase.BURST);
        camera.release(true);
        idle();
        check("end of the burst", told().equals("[live false, live true]"));

        set(Setting.DRIVE, "Single");
        set(Setting.QUALITY, "RAW");
        camera.press();
        camera.release(true);
        idle();
        check("RAW is not sent", told().equals("[live false, failed RAW_NOT_SENT, live true]"));

        camera.movie();
        Thread.sleep(1800);
        check("movie", camera.phase() == Camera.Phase.RECORDING && camera.recorded() == 1);
        camera.movie();
        idle();
        check("end of the movie", state.movieSeconds() == 1190);

        set(Setting.MODE, "Auto");
        check("nothing to set in Auto", !state.available(Setting.ISO) && !state.available(Setting.SHUTTER));
        check("no trust in what Auto says", !state.known(Setting.ISO) && !state.known(Setting.SHUTTER) && !state.known(Setting.APERTURE));
        set(Setting.MODE, "P");
        check("compensation in P", state.available(Setting.EV) && !state.available(Setting.SHUTTER) && state.known(Setting.SHUTTER));

        check("can change its mode", contact.switches());
        told();
        if (refused(camera, null)) {
            check("change refused", change.matches("refuse|stay") && !contact.left() && !camera.gone());
            set(Setting.ISO, "800"); // the session goes on
            camera.close(true);
            end();
        }
        contact.again(null);
        check("photos on the card", contact.mode() == Contact.Mode.ALBUM && !change.matches("refuse|stay"));
        check("nothing told by the session before", told().matches("\\[(gone byebye)?\\]"));
        Album album = new Album(contact);
        check("and back", !refused(null, album));
        contact.again(null);
        camera = Camera.connect(contact);
        camera.start(new SessionTest());
        liveView();
        set(Setting.ISO, "400");
        check("nothing else told", told().equals("[]"));
        camera.close(true);
        end();
    }

    /** Asks for the other mode. */
    private static boolean refused(Camera from, Album or) throws Exception {
        long t = System.nanoTime();
        try {
            if (from != null) {
                from.change();
            } else {
                or.change();
            }
            System.out.println("      changed in " + (System.nanoTime() - t) / 1000000 + " ms");
            return false;
        } catch (Contact.Refused e) {
            System.out.println("      " + e.getMessage() + " after " + (System.nanoTime() - t) / 1000000 + " ms");
            return e.reason == Contact.Refused.NO_CHANGE;
        }
    }

    /** Somebody who no longer wants to connect does not leave an attempt behind. */
    private static void givenUp(final String[] a) throws InterruptedException {
        final Contact c = new Contact(a[0], a[1], "02:12:34:56:78:9a");
        final String[] end = {"nothing"};
        Thread t = new Thread() {
            @Override
            public void run() {
                try {
                    c.open(null);
                    end[0] = "open";
                } catch (java.io.IOException e) {
                    end[0] = "stopped";
                }
            }
        };
        t.start();
        Thread.sleep(150);
        c.giveUp();
        t.join(2500);
        check("given up: " + end[0], end[0].equals("stopped"));
    }

    private static void end() throws InterruptedException {
        Thread.sleep(700);
        System.out.println(failures == 0 ? "all fine" : failures + " failures");
        System.exit(failures == 0 ? 0 : 1);
    }

    /** A camera without settings for the exposure. */
    private static void simple(State state) throws Exception {
        boolean nx = camera.name().startsWith("NX");
        check("name " + camera.name(), camera.name().equals("NX1000") || camera.name().equals("WB250F"));
        check("flash", camera.has(Setting.FLASH) && state.current(Setting.FLASH).equals("off"));
        check("self-timer of the phone", state.available(Setting.DRIVE) && camera.value(Setting.DRIVE).equals("Single"));
        check("nothing else", !camera.has(Setting.ISO) && !camera.has(Setting.MODE) && !camera.has(Setting.STORAGE));
        check("zoom", camera.zooms() != nx);
        liveView();
        set(Setting.FLASH, "auto");
        camera.press();
        camera.release(true);
        idle();
        check("photo", told().equals(nx ? "[live false, photo SAM_8843_SMALL.JPG, live true]" : "[live false, photo SAM_8843.JPG, live true]"));
        if (!nx) {
            camera.zoom(true, true);
            Thread.sleep(700);
            camera.zoom(true, false);
            idle();
        }
        set(Setting.DRIVE, "Timer (2sec)");
        camera.press();
        camera.release(true);
        Thread.sleep(900);
        check("countdown", camera.countdown() == 2);
        idle();
        check("photo after it", photosTold(1));
        for (int i = 0; i < 40 && state.rotation() != 'L'; i++) {
            Thread.sleep(100);
        }
        check("turned", state.rotation() == 'L');
        camera.close(true);
        end();
    }

    /** A weak Wi-Fi: 60 KB/s. cut: the first connection ends before the photo does. */
    private static void slowly(boolean cut) throws Exception {
        long t = System.nanoTime();
        camera.press();
        camera.release(true);
        while (small == null && System.nanoTime() - t < 8000000000L) {
            Thread.sleep(10);
        }
        long first = (System.nanoTime() - t) / 1000000;
        idle();
        long all = (System.nanoTime() - t) / 1000000;
        check("the small image after " + first + " ms, the photo after " + all, smallAt >= 0 && smallAt < 60 && all - first > 1500);
        check("photo", told().equals("[live false, photo SAM_8843.JPG, live true]"));
        if (cut) {
            camera.close(true);
            end();
            return;
        }
        small = null;
        camera.press();
        camera.release(true);
        while (small == null) {
            Thread.sleep(10);
        }
        Thread.sleep(400);
        int here = camera.loading();
        camera.press();
        check("the button does nothing by itself while a photo arrives: " + here + " %", here > 0 && here < 100 && camera.phase() == Camera.Phase.SHOOTING);
        camera.skipPhoto();
        camera.press();
        camera.release(true);
        idle();
        check("another photo instead", told().equals("[live false, live true, live false, photo SAM_8845.JPG, live true]"));
        camera.close(true);
        end();
    }

    private static boolean photosTold(int n) {
        String s = told();
        return s.split("photo ").length == n + 1 && !s.contains("failed");
    }

    private static void album(Contact contact) throws Exception {
        final List<Album.Item> items = Collections.synchronizedList(new ArrayList<Album.Item>());
        Album album = new Album(contact);
        album.start(new Album.Listener() {
            @Override
            public void found(List<Album.Item> more, boolean all) {
                items.addAll(more);
                seen.add(more.size() + (all ? " all" : ""));
            }

            @Override
            public void failed(String detail) {
                seen.add("failed " + detail);
            }

            @Override
            public void gone(String detail) {
                seen.add("gone " + detail);
            }
        });
        for (int i = 0; i < 100 && !seen.contains("0 all"); i++) {
            Thread.sleep(50);
        }
        check("list " + items.size(), told().equals("[100, 100, 30, 0 all]"));
        Album.Item first = items.get(0);
        Album.Item movie = items.get(21);
        check("photo", first.name.equals("SAM_0001.JPG") && first.type.equals("image/jpeg") && first.date.startsWith("20") && !first.movie());
        check("movie", movie.name.equals("SAM_0022.MP4") && movie.movie() && movie.size == 3000000 && album.thumbnail(movie) == null);
        check("small image", album.thumbnail(first) != null);
        album.announce(2);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        check("copy", album.copy(first, out, null) == first.size && out.size() == first.size);
        final int[] steps = {0};
        out.reset();
        album.copy(movie, out, new Album.Copying() {
            @Override
            public boolean copied(long bytes) {
                steps[0]++;
                return true;
            }
        });
        check("copy of a movie", out.size() == 3000000 && steps[0] > 10);
        try {
            album.copy(movie, out, new Album.Copying() {
                @Override
                public boolean copied(long bytes) {
                    return bytes < 1000000;
                }
            });
            check("stopped", false);
        } catch (java.io.IOException e) {
            check("stopped", e.getMessage().equals("stopped"));
        }
        album.close(true);
        end();
    }

    private static void push(Contact contact) throws Exception {
        final Push push = new Push(contact);
        push.start(new Push.Listener() {
            @Override
            public Push.Target begin(final String name, final long size) {
                final java.io.ByteArrayOutputStream file = new java.io.ByteArrayOutputStream();
                return new Push.Target() {
                    @Override
                    public java.io.OutputStream out() {
                        return file;
                    }

                    @Override
                    public void received(long bytes) {
                    }

                    @Override
                    public void end(boolean complete) {
                        seen.add(name + (complete && file.size() == size ? "" : " incomplete"));
                    }
                };
            }

            @Override
            public void over(String detail) {
                seen.add("over");
            }
        });
        for (int i = 0; i < 100 && !seen.contains("over"); i++) {
            Thread.sleep(50);
        }
        check("received", told().equals("[SAM_0001.JPG, SAM_0002.JPG, SAM_0003.MP4, over]"));
        push.close(true);
        end();
    }

    /** The live view that stays behind, and the one that only waits for a moment. */
    private static void late() {
        Late l = new Late();
        boolean all = true;
        for (int i = 0; i < 300; i++) {
            all &= l.take(10000, i % 2 * 12000, i % 20 == 0);
        }
        check("live view in time", all && l.average() < 30);
        for (int i = 0; i < 20; i++) {
            all &= l.take(10000, (20 - i) * 10000, i % 20 == 0);
        }
        check("a pause", all && l.average() > 300);
        int shown = 0;
        int i = 0;
        while (l.take(10000, 80000, i % 20 == 0)) {
            i++;
        }
        check("behind for " + i + " images", i > 40 && i < 50 && l.skips() && l.ms() > 200);
        for (int n = 0; n < 7; n++) {
            shown += l.take(10000, 70000 - n * 10000, false) ? 1 : 0; // not without a complete one
        }
        check("leaves some out", shown == 0 && !l.take(10000, 60000, true));
        check("goes on with a complete one", l.take(10000, 0, true) && !l.skips() && l.take(10000, 0, false));
    }

    /** What there is to see around a place. */
    private static void aim() {
        int[] p = new int[160 * 120];
        java.util.Random r = new java.util.Random(1);
        for (int i = 0; i < p.length; i++) {
            int v = i % 160 < 80 ? 20 + r.nextInt(5) : i % 160 < 100 ? 60 : 180; // plain, with noise, then an edge
            p[i] = 0xFF000000 | v << 16 | v << 8 | v;
        }
        float[] whole = {0, 0, 1, 1};
        int[] plain = Aim.look(p, 160, 120, whole, 0.2f, 0.5f);
        int[] edge = Aim.look(p, 160, 120, whole, 0.62f, 0.5f);
        check("plain: " + plain[0] + ", " + plain[1], plain[0] < Aim.POOR && plain[1] > 18 && plain[1] < 26);
        check("an edge: " + edge[0], edge[0] > 100);
        check("without the black bars", Aim.look(p, 160, 120, new float[] {0.6f, 0, 0.62f, 1}, 0.62f, 0.5f)[0] == 0);
        check("in a corner", Aim.look(p, 160, 120, whole, 0, 1)[0] < Aim.POOR && Aim.look(p, 160, 120, whole, 1.2f, -0.3f)[0] <= 255);
    }

    /** Empty images between those of the camera: another decoder must show the same, each image several times. */
    private static void nudged() throws Exception {
        String[] at = camera.stream();
        Socket s = Http.open(at[0], Integer.parseInt(at[1]), 5000);
        s.getOutputStream().write(Http.bytes("GET " + at[2] + " HTTP/1.0\r\n\r\n"));
        InputStream in = new BufferedInputStream(s.getInputStream());
        Http.readHead(in);
        AviReader avi = new AviReader(in);
        java.io.File before = new java.io.File("build/test/before.h264");
        java.io.File after = new java.io.File("build/test/after.h264");
        java.io.OutputStream a = new java.io.FileOutputStream(before);
        java.io.OutputStream b = new java.io.FileOutputStream(after);
        Nudge nudge = null;
        List<Integer> times = new ArrayList<Integer>();
        for (int i = 0; i < 50; i++) {
            int len = avi.next();
            a.write(avi.data(), 0, len);
            byte[] d = java.util.Arrays.copyOf(avi.data(), len);
            byte[] sps = H264.unit(d, len, H264.SPS);
            if (sps != null) {
                sps = H264.live(sps, true);
                d = H264.replace(d, len, sps);
                nudge = nudge == null ? Nudge.of(sps, H264.unit(d, d.length, H264.PPS)) : nudge;
            }
            b.write(d);
            byte[][] more = nudge.after(d, d.length);
            for (byte[] m : more) {
                b.write(m);
            }
            times.add(1 + more.length);
        }
        a.close();
        b.close();
        s.close();
        List<String> once = sums(before);
        List<String> wanted = new ArrayList<String>();
        for (int i = 0; i < once.size(); i++) {
            wanted.addAll(Collections.nCopies(times.get(i), once.get(i)));
        }
        check("empty images change nothing: " + once.size() + " and " + wanted.size(), once.size() == 50 && times.contains(3) && times.contains(2) && sums(after).equals(wanted));
        check("too special", Nudge.of(new byte[] {0x67, 77, 0}, null) == null && nudge.after(new byte[] {0, 0, 1, 9, 48}, 5) == null);
    }

    /** What ffmpeg makes of each image of a stream. */
    private static List<String> sums(java.io.File f) throws Exception {
        Process p = new ProcessBuilder("ffmpeg", "-v", "error", "-f", "h264", "-i", f.getPath(), "-fps_mode", "passthrough", "-f", "framemd5", "-").redirectErrorStream(true).start();
        List<String> all = new ArrayList<String>();
        java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream()));
        for (String l = r.readLine(); l != null; l = r.readLine()) {
            if (!l.startsWith("#")) {
                all.add(l.substring(l.lastIndexOf(',') + 1).trim());
            }
        }
        return all;
    }

    private static void liveView() throws Exception {
        String[] at = camera.stream();
        Socket s = Http.open(at[0], Integer.parseInt(at[1]), 5000);
        s.getOutputStream().write(Http.bytes("GET " + at[2] + " HTTP/1.0\r\n\r\n"));
        InputStream in = new BufferedInputStream(s.getInputStream());
        Http.readHead(in);
        AviReader avi = new AviReader(in);
        int images = 0;
        while (images < 45 && avi.next() > 0) {
            images++;
        }
        check("live view", images == 45 && avi.codec().equals("H264") && avi.width() == 640 && avi.skipped() == 0);
        s.close();
    }

    @Override
    public void changed() {
    }

    @Override
    public void reopen() {
        seen.add("reopen");
    }

    @Override
    public void liveView(boolean allowed) {
        seen.add("live " + allowed);
    }

    @Override
    public void coming(Photo photo) {
        small = photo;
        smallAt = camera.loading();
    }

    @Override
    public void photo(Photo photo) {
        seen.add("photo " + photo.name);
        exposure = photo.shutter + " " + photo.aperture + " " + photo.iso;
        sent = photo;
    }

    @Override
    public void taken(String file) {
        taken = file;
    }

    @Override
    public void failed(Camera.Problem problem, String detail) {
        seen.add("failed " + problem);
    }

    @Override
    public void gone(String detail) {
        seen.add("gone " + detail);
    }
}
