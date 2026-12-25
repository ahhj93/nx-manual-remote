package com.samsungimaging.connectionmanager.app.pullservice.demo.rvf;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.MediaScannerConnection;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.SystemClock;
import android.util.Log;
import android.widget.Toast;
import com.samsungimaging.connectionmanager.app.cm.Main;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.Writer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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

    /** The last lines, for the report shown after a session that ended too soon. */
    private static final int REPORT_LINES = 300;
    /** Lines that say nothing about the connection: they stay in the file, not in the report. */
    private static final Pattern NOISE = Pattern.compile("setImageResource|isDimMenu|text size :|setSmartPanel|getDriveValue"
            + "|\\[HTTPStatus\\]|HTTPRequest\\.java|shutterSpeed W :|action Name :|OptionsMenu\\(\\)|requeryForGroupCursor"
            + "|isSupportZoomButton|isAvailShot\\(\\)|start setTimer\\(\\)|>>>>>|\\tat |FFmpegNative\\]:\\s*$|System\\.out:\\s*$");
    private static final long SHORT_SESSION_MS = 25000;
    /** A goodbye this close to a failed focus comes from it. */
    private static final long FOCUS_MS = 2000;
    private static final String PREFS = "nxmr";
    private static final String SESSION = "session";

    private static final ArrayDeque<String> last = new ArrayDeque<String>();
    private static boolean crashed;
    private static long sessionStart;
    /** The camera is looking for focus; when it answered that it could not; when it said goodbye. */
    private static boolean focusing;
    private static long focusFailedAt, goodbyeAt;

    private static boolean started;
    private static int activities;
    private static Writer out;
    private static File file;
    private static long written;
    private static long flushedAt;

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
                checkLastSession(c);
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
        String masked = mask(line);
        watchFocus(line);
        if (NOISE.matcher(line).find() && !crashed) {
            toFile(masked);
            return;
        }
        last.add(masked.length() > 260 ? masked.substring(0, 260) : masked);
        if (last.size() > REPORT_LINES) {
            last.remove();
        }
        toFile(masked);
    }

    /** The NX3000 answers error 501 when it cannot focus, then leaves the remote viewfinder. */
    private static void watchFocus(String line) {
        if (line.contains("FOCUS_ACTION_START")) {
            focusing = true;
        } else if (focusing && line.contains("<errorCode>501</errorCode>")) {
            focusFailedAt = SystemClock.elapsedRealtime();
        } else if (line.contains("FOCUS_ACTION_END")) {
            focusing = false;
        } else if (line.contains("subType : ssdp:byebye")) {
            goodbyeAt = SystemClock.elapsedRealtime();
        }
    }

    private static void toFile(String masked) {
        if (out == null || written > MAX_BYTES) {
            return;
        }
        try {
            String s = masked + "\n";
            out.write(s);
            written += s.length();
            long now = SystemClock.elapsedRealtime();
            if (now - flushedAt > 1000) {
                flushedAt = now;
                out.flush();
            }
        } catch (IOException e) {
            out = null;
        }
    }

    private static synchronized void flush() {
        try {
            if (out != null) {
                out.flush();
            }
        } catch (IOException e) {
            out = null;
        }
    }

    /** Make the file show up in the file pickers. */
    private static void publish(Context c) {
        flush();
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

    // ------------------------------------------------------------------- report

    private static String tr(String french, String english) {
        return "fr".equals(Locale.getDefault().getLanguage()) ? french : english;
    }

    private static File reportFile(Context c) {
        return new File(c.getFilesDir(), "nxmr-report.txt");
    }

    /** A report to copy at once: the details, then the last lines of the log. */
    static synchronized String snapshot(String title, String details) {
        StringBuilder b = new StringBuilder(title).append('\n').append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(", Android ").append(Build.VERSION.RELEASE).append('\n').append(details).append("----\n");
        for (String line : last) {
            b.append(line).append('\n');
        }
        return b.toString();
    }

    static void copy(Context c, String text) {
        ClipboardManager cb = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
        cb.setPrimaryClip(ClipData.newPlainText("NX Manual Remote", text));
        Toast.makeText(c, tr("Rapport copié", "Report copied"), Toast.LENGTH_SHORT).show();
    }

    private static synchronized void saveReport(Context c, String title, Iterable<String> lines) {
        try {
            Writer w = new OutputStreamWriter(new FileOutputStream(reportFile(c)), "UTF-8");
            w.write(title + "\n" + Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + "\n");
            for (String line : lines) {
                w.write(line + "\n");
            }
            w.close();
        } catch (IOException e) {
            Log.w(TAG, "report", e);
        }
    }

    private static List<String> read(File f) {
        ArrayList<String> lines = new ArrayList<String>();
        try {
            BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
            for (String line = in.readLine(); line != null; line = in.readLine()) {
                lines.add(line);
            }
            in.close();
        } catch (IOException e) {
            // no file, no lines
        }
        return lines;
    }

    /** A crash in native code leaves no Java trace: the session mark is all that is left of it. */
    private static void checkLastSession(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!p.contains(SESSION)) {
            return;
        }
        p.edit().remove(SESSION).commit();
        if (!reportFile(c).exists() && file != null) {
            List<String> old = read(name(file.getParentFile(), 1));
            saveReport(c, tr("L'app s'est arrêtée d'un coup pendant la connexion.", "The app stopped suddenly while connected."),
                    old.subList(Math.max(0, old.size() - REPORT_LINES), old.size()));
        }
    }

    private static void sessionStarted(Context c) {
        sessionStart = SystemClock.elapsedRealtime();
        focusFailedAt = 0;
        goodbyeAt = 0;
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(SESSION, System.currentTimeMillis()).commit();
    }

    private static void sessionEnded(final Context c) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(SESSION).commit();
        synchronized (Journal.class) {
            long ms = SystemClock.elapsedRealtime() - sessionStart;
            if (crashed) {
                return;
            }
            if (focusFailedAt != 0 && goodbyeAt != 0 && Math.abs(goodbyeAt - focusFailedAt) < FOCUS_MS) {
                saveReport(c, tr("L'appareil photo n'a pas réussi à faire la mise au point et a fermé la connexion. "
                        + "Vérifie le capuchon et la lumière, puis relance la télécommande sur l'appareil.",
                        "The camera could not focus and closed the connection. "
                        + "Check the lens cap and the light, then start the remote mode on the camera again."), new ArrayList<String>());
            } else if (ms < SHORT_SESSION_MS) {
                saveReport(c, tr("La connexion a été fermée au bout de ", "The connection was closed after ")
                        + ms / 1000 + " s.", new ArrayList<String>(last));
            }
        }
    }

    /** On the first screen: what happened, with a button to copy it. */
    private static void showReport(final Activity a) {
        final File f = reportFile(a);
        List<String> lines = read(f);
        if (lines.isEmpty()) {
            return;
        }
        f.delete();
        AlertDialog.Builder box = new AlertDialog.Builder(a).setTitle("NX Manual Remote");
        if (lines.size() <= 2) {
            // no log: the first line already says why
            box.setMessage(lines.get(0)).setPositiveButton(android.R.string.ok, null).show();
            return;
        }
        final StringBuilder all = new StringBuilder();
        for (String line : lines) {
            all.append(line).append('\n');
        }
        box.setMessage(lines.get(0) + "\n\n" + tr("Copie le rapport et colle-le dans la conversation pour trouver la cause. "
                        + "Position, mots de passe et autres Wi-Fi sont masqués.",
                        "Copy the report and send it to find the cause. Position, passwords and other Wi-Fi names are masked."))
                .setPositiveButton(tr("Copier le rapport", "Copy the report"), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        copy(a, all.toString());
                    }
                })
                .setNegativeButton(tr("Fermer", "Close"), null)
                .show();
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
                        if (line.contains("FFmpegNative")) {
                            // these come with almost every frame
                            if (line.contains("framedrop!") || line.contains("Skip pictq put")) {
                                LiveView.late++;
                                continue;
                            }
                            if (line.contains("picture queue overflow") || LiveDelay.read(line)) {
                                continue;
                            }
                        }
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
                    crashed = true;
                    StringWriter s = new StringWriter();
                    e.printStackTrace(new PrintWriter(s, true));
                    // let the log reader catch up
                    Thread.sleep(400);
                    write("**** CRASH in thread " + t.getName());
                    for (String line : s.toString().split("\n")) {
                        write(line);
                    }
                    synchronized (Journal.class) {
                        saveReport(c, tr("L'app a planté : ", "The app crashed: ") + e.getClass().getSimpleName(),
                                new ArrayList<String>(last));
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
            /** The home screen while it is in front: it comes back before the session is destroyed. */
            private Activity home;

            private void log(String what, Activity a) {
                Log.i(TAG, what + " " + a.getClass().getSimpleName() + "@" + Integer.toHexString(System.identityHashCode(a))
                        + (a.isFinishing() ? " finishing" : "") + (a.isChangingConfigurations() ? " changing configuration" : ""));
            }

            @Override
            public void onActivityCreated(Activity a, Bundle b) {
                activities++;
                log("created", a);
                if (a instanceof LiveShutter) {
                    sessionStarted(app);
                }
                WifiKeeper.start(app);
            }

            @Override
            public void onActivityDestroyed(Activity a) {
                activities--;
                log("destroyed", a);
                if (a instanceof LiveShutter) {
                    sessionEnded(app);
                    report();
                }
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
                if (a instanceof Main) {
                    home = a;
                    report();
                }
            }

            private void report() {
                if (home == null || home.isFinishing()) {
                    return;
                }
                try {
                    showReport(home);
                } catch (RuntimeException e) {
                    Log.w(TAG, "report", e);
                }
            }

            @Override
            public void onActivityPaused(Activity a) {
                log("paused", a);
                if (a == home) {
                    home = null;
                }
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
