package com.samsungimaging.connectionmanager.app.pullservice.demo.rvf;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.MediaScannerConnection;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.util.Log;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.Writer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Copies the app's own log to Download/nx-remote-journal.txt, so that a problem
 * seen in the field can be understood without a computer.
 *
 * Nothing is sent anywhere. Position, hardware addresses, passwords and the names
 * of networks other than the camera's are masked.
 */
public final class Journal {
    static final String TAG = "NXMR";

    /** 0 is the current file, then the previous runs. */
    private static final int FILES = 4;
    private static final long MAX_BYTES = 3L * 1024 * 1024;

    private static final Pattern PRIVATE = Pattern.compile(
            "gps|(?<!al)location|latitude|longitude|passw|security_info|preshared|psk=|wepkey|line1number|imei|deviceid",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern POSITION = Pattern.compile("\\b[NS]\\d{1,6}X[EW]\\d{1,6}\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern MAC = Pattern.compile("\\b(?:[0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}\\b");
    /** Date, tag and source line, which are kept when the message is masked. */
    private static final Pattern PREFIX = Pattern.compile("^.*?: (?:\\[[\\w.]+ : \\d+\\] )?");
    private static final Pattern SSID = Pattern.compile(
            "((?:(?<!B)SSID\\w*(?:\\(\\))?\\s*(?:[=:]|is )|\\bextra:)\\s*)(\"[^\"]*\"|[^,;\\]\\s][^,;\\]]*)",
            Pattern.CASE_INSENSITIVE);

    private static boolean started;
    private static int activities;
    private static Writer out;
    private static File file;
    private static long written;

    private Journal() {
    }

    /** From the first screen and from each camera service; only the first call does something. */
    public static synchronized void start(Context context) {
        final Context c = context.getApplicationContext();
        try {
            if (!started) {
                started = true;
                // called from onCreate(): this screen was created before the callbacks below
                activities = context instanceof Activity ? 1 : 0;
                watchActivities((Application) c);
                watchCrashes(c);
                open(c);
                readLog();
            } else if (file != null && !inDownloads(file) && canWriteDownloads(c)) {
                // the storage permission has been granted since
                open(c);
            }
        } catch (RuntimeException e) {
            Log.e(TAG, "journal", e);
        }
        WifiKeeper.start(c);
    }

    // --------------------------------------------------------------------- file

    private static boolean canWriteDownloads(Context c) {
        return Build.VERSION.SDK_INT < 23
                || c.checkSelfPermission("android.permission.WRITE_EXTERNAL_STORAGE") == PackageManager.PERMISSION_GRANTED;
    }

    private static File downloads() {
        return Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
    }

    private static boolean inDownloads(File f) {
        return f.getParentFile().equals(downloads());
    }

    private static synchronized void open(Context c) {
        File before = file;
        File dir = canWriteDownloads(c) ? downloads() : null;
        if (dir == null || !openIn(dir)) {
            dir = c.getExternalFilesDir(null);
            if (dir == null || !openIn(dir)) {
                openIn(c.getFilesDir());
            }
        }
        write("==== NX Manual Remote | " + Build.MANUFACTURER + " " + Build.MODEL + " | Android " + Build.VERSION.RELEASE
                + " (API " + Build.VERSION.SDK_INT + ") | " + new java.util.Date());
        if (before != null && !before.equals(file)) {
            write("continues " + before);
        }
        Log.i(TAG, "journal in " + file);
    }

    private static boolean openIn(File dir) {
        try {
            dir.mkdirs();
            File f = rotate(dir);
            Writer w = new OutputStreamWriter(new FileOutputStream(f), "UTF-8");
            if (out != null) {
                out.close();
            }
            out = w;
            file = f;
            written = 0;
            return true;
        } catch (IOException e) {
            Log.w(TAG, "cannot write in " + dir, e);
            return false;
        }
    }

    private static File name(File dir, int n) {
        return new File(dir, "nx-remote-journal" + (n == 0 ? "" : "-" + n) + ".txt");
    }

    /** Make room for a new file and keep the last runs: 0 becomes 1, 1 becomes 2... */
    static File rotate(File dir) {
        if (name(dir, 0).exists()) {
            name(dir, FILES - 1).delete();
            for (int n = FILES - 1; n > 0; n--) {
                name(dir, n - 1).renameTo(name(dir, n));
            }
        }
        return name(dir, 0);
    }

    private static synchronized void write(String line) {
        if (out == null || written > MAX_BYTES) {
            return;
        }
        try {
            String s = mask(line) + "\n";
            out.write(s);
            out.flush();
            written += s.length();
        } catch (IOException e) {
            out = null;
        }
    }

    /** Make the file show up in the file pickers. */
    private static void publish(Context c) {
        File f = file;
        if (f != null && inDownloads(f)) {
            String[] paths = new String[FILES];
            for (int n = 0; n < FILES; n++) {
                paths[n] = name(f.getParentFile(), n).getPath();
            }
            MediaScannerConnection.scanFile(c, paths, null, null);
        }
    }

    static String mask(String line) {
        boolean stackFrame = line.contains("\tat ") || line.startsWith("at ");
        if (!stackFrame && PRIVATE.matcher(line).find()) {
            Matcher prefix = PREFIX.matcher(line);
            return (prefix.find() ? prefix.group() : "") + "(masked)";
        }
        String s = POSITION.matcher(line).replaceAll("(position)");
        s = MAC.matcher(s).replaceAll("xx:xx:xx:xx:xx:xx");
        Matcher m = SSID.matcher(s);
        StringBuffer b = new StringBuffer();
        while (m.find()) {
            String v = m.group(2);
            boolean keep = v.contains("AP_SSC") || v.contains("unknown ssid") || v.startsWith("null") || v.equals("\"\"");
            m.appendReplacement(b, Matcher.quoteReplacement(m.group(1) + (keep ? v : "(other wifi)")));
        }
        m.appendTail(b);
        return b.toString();
    }

    // ------------------------------------------------------------------ sources

    /** An app may read its own log lines, native ones included, without any permission. */
    private static void readLog() {
        Thread t = new Thread("journal") {
            @Override
            public void run() {
                try {
                    Process p = Runtime.getRuntime().exec(new String[] {"logcat", "-v", "threadtime"});
                    BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"), 8192);
                    for (String line = in.readLine(); line != null; line = in.readLine()) {
                        write(line);
                    }
                    write("logcat ended");
                } catch (IOException e) {
                    write("logcat: " + e);
                }
            }
        };
        t.setDaemon(true);
        t.start();
    }

    private static void watchCrashes(final Context c) {
        final Thread.UncaughtExceptionHandler next = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread t, Throwable e) {
                try {
                    StringWriter s = new StringWriter();
                    e.printStackTrace(new PrintWriter(s, true));
                    write("**** CRASH in thread " + t.getName());
                    for (String line : s.toString().split("\n")) {
                        write(line);
                    }
                    publish(c);
                } catch (Throwable ignored) {
                    // never hide the original crash
                }
                if (next != null) {
                    next.uncaughtException(t, e);
                }
            }
        });
    }

    private static void watchActivities(final Application app) {
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            private void log(String what, Activity a) {
                Log.i(TAG, what + " " + a.getClass().getSimpleName() + "@" + Integer.toHexString(System.identityHashCode(a))
                        + (a.isFinishing() ? " finishing" : "") + (a.isChangingConfigurations() ? " changing configuration" : ""));
            }

            @Override
            public void onActivityCreated(Activity a, Bundle b) {
                activities++;
                log("created", a);
                WifiKeeper.start(app);
            }

            @Override
            public void onActivityDestroyed(Activity a) {
                activities--;
                log("destroyed", a);
                publish(app);
                if (activities <= 0 && !a.isChangingConfigurations()) {
                    activities = 0;
                    WifiKeeper.stop(app);
                }
            }

            @Override
            public void onActivityStarted(Activity a) {
            }

            @Override
            public void onActivityResumed(Activity a) {
                log("resumed", a);
            }

            @Override
            public void onActivityPaused(Activity a) {
                log("paused", a);
            }

            @Override
            public void onActivityStopped(Activity a) {
                log("stopped", a);
                publish(app);
            }

            @Override
            public void onActivitySaveInstanceState(Activity a, Bundle b) {
            }
        });
    }
}
