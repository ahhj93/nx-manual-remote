package com.samsungimaging.connectionmanager.app.pullservice.demo.rvf;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.util.Arrays;

/**
 * How long a frame stays in the phone, from the moment it is received to the moment it
 * is drawn. The player logs both: "8123 byte(dts:1234)" and "33.10, msec, pts(41.17)".
 * What the camera and the Wi-Fi add cannot be seen from here.
 */
final class LiveDelay {
    /** Frames per second of the camera's time stamps. */
    private static final double RATE = 30000 / 1001.0;
    private static final int SAMPLES = 90;

    // journal thread only
    private static final long[] numbers = new long[128];
    private static final int[] times = new int[128];
    private static final int[] delays = new int[SAMPLES];
    private static final int[] gaps = new int[SAMPLES];
    private static int shown, received, before = -1, waiting;

    private static volatile int median = -1;
    private static volatile String details = "no delay measured";

    private LiveDelay() {
    }

    static String text() {
        int ms = median;
        return ms < 0 ? "" : ReflexHud.french() ? ", " + ms + " ms dans le téléphone" : ", " + ms + " ms in the phone";
    }

    static String details() {
        return details;
    }

    /** A line of the player's log. Returns true when it was one of these two. */
    static boolean read(String line) {
        int dts = line.indexOf(" byte(dts:");
        int pts = line.indexOf("msec, pts(");
        if (dts < 0 && pts < 0 || line.contains("pictq len")) {
            return false;
        }
        try {
            int now = time(line);
            if (dts >= 0) {
                received(Long.parseLong(line.substring(dts + 10, line.indexOf(')', dts))), now);
            } else {
                shown(Math.round(Double.parseDouble(line.substring(pts + 10, line.indexOf(')', pts))) * RATE), now);
            }
        } catch (RuntimeException e) {
            // half a line
        }
        return true;
    }

    /** Milliseconds since midnight, from "12-24 20:15:33.123 ...". */
    static int time(String line) {
        return ((Integer.parseInt(line.substring(6, 8)) * 60 + Integer.parseInt(line.substring(9, 11))) * 60
                + Integer.parseInt(line.substring(12, 14))) * 1000 + Integer.parseInt(line.substring(15, 18));
    }

    private static void received(long n, int now) {
        int i = (int) (n & 127);
        numbers[i] = n;
        times[i] = now;
        if (before >= 0) {
            gaps[received++ % SAMPLES] = now - before;
        }
        before = now;
        if (received % 15 == 0) {
            waiting = Math.max(waiting, waitingBytes());
        }
    }

    private static void shown(long n, int now) {
        int i = (int) (n & 127);
        if (numbers[i] != n || times[i] == 0) {
            return;
        }
        delays[shown++] = now - times[i];
        if (shown == SAMPLES) {
            Arrays.sort(delays);
            int[] g = gaps.clone();
            Arrays.sort(g);
            median = delays[SAMPLES / 2];
            details = "in the phone " + median + " ms, 95% " + delays[SAMPLES * 95 / 100] + ", worst " + delays[SAMPLES - 1]
                    + "; received every " + g[SAMPLES / 2] + " ms, 95% " + g[SAMPLES * 95 / 100] + ", worst " + g[SAMPLES - 1]
                    + "; unread " + waiting / 1024 + " KB";
            shown = 0;
            waiting = 0;
        }
    }

    /** What the system has received from the live view address (port 7679) and the player has not read yet. */
    private static int waitingBytes() {
        int sum = 0;
        for (String file : new String[] {"/proc/net/tcp", "/proc/net/tcp6"}) {
            try {
                BufferedReader in = new BufferedReader(new FileReader(file));
                try {
                    for (String line = in.readLine(); line != null; line = in.readLine()) {
                        String[] f = line.trim().split(" +");
                        if (f.length > 4 && f[2].endsWith(":1DFF")) {
                            sum += (int) Long.parseLong(f[4].substring(f[4].indexOf(':') + 1), 16);
                        }
                    }
                } finally {
                    in.close();
                }
            } catch (IOException e) {
                // not readable on this phone
            }
        }
        return sum;
    }
}
