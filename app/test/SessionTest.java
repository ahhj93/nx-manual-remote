import io.github.ahhj93.nxmanualremote.cam.AviReader;
import io.github.ahhj93.nxmanualremote.cam.Camera;
import io.github.ahhj93.nxmanualremote.cam.Http;
import io.github.ahhj93.nxmanualremote.cam.Log;
import io.github.ahhj93.nxmanualremote.cam.Photo;
import io.github.ahhj93.nxmanualremote.cam.Setting;
import io.github.ahhj93.nxmanualremote.cam.State;
import java.io.BufferedInputStream;
import java.io.InputStream;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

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
        camera = Camera.connect(a[0], a[1], "02:12:34:56:78:9a", null);
        camera.start(new SessionTest());
        State state = camera.state();
        check("name", camera.name().equals("NX3000"));
        check("mode", state.current(Setting.MODE).equals("M"));
        check("speeds", state.available(Setting.SHUTTER) && state.values(Setting.SHUTTER).size() == 17);
        check("no compensation in M", !state.available(Setting.EV));
        check("bars of 3:2", state.bars()[0] == 0 && state.bars()[1] == 28);
        liveView();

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
        set(Setting.MODE, "P");
        check("compensation in P", state.available(Setting.EV) && !state.available(Setting.SHUTTER));
        camera.close(true);
        Thread.sleep(600);
        System.out.println(failures == 0 ? "all fine" : failures + " failures");
        System.exit(failures == 0 ? 0 : 1);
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
    public void photo(Photo photo) {
        seen.add("photo " + photo.name);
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
