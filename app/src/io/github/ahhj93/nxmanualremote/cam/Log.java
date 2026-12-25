package io.github.ahhj93.nxmanualremote.cam;

/** Where this package writes what happens. It knows nothing of Android, so that it can be tested without. */
public final class Log {
    public interface Sink {
        void write(String line);
    }

    private static volatile Sink sink = new Sink() {
        @Override
        public void write(String line) {
            System.out.println(line);
        }
    };

    private Log() {
    }

    public static void to(Sink s) {
        sink = s;
    }

    public static void d(String line) {
        sink.write(line);
    }
}
