package io.github.ahhj93.nxmanualremote;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * What the app and the camera said to each other, kept on the phone so that a problem can
 * be understood later. Nothing is sent unless its owner shares it.
 */
final class Journal {
    static final String TAG = "NXMR";
    static final String NAME = "nx-manual-remote-journal.txt";
    private static final long MAX = 700 * 1024;

    private static File now, before;
    private static OutputStream out;
    private static long size;
    private static final SimpleDateFormat clock = new SimpleDateFormat("MM-dd HH:mm:ss.SSS ", Locale.ENGLISH);

    private Journal() {
    }

    static synchronized void open(final Context c) {
        now = new File(c.getFilesDir(), "journal.txt");
        before = new File(c.getFilesDir(), "journal-before.txt");
        start();
        d("---- NX Manual Remote " + Ui.version(c) + " (" + Ui.build(c) + "), " + Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE
                + " (" + Build.VERSION.SDK_INT + "), " + Build.HARDWARE);
        final Thread.UncaughtExceptionHandler next = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread t, Throwable e) {
                e("the app stopped, thread " + t.getName(), e);
                if (next != null) {
                    next.uncaughtException(t, e);
                }
            }
        });
    }

    private static void start() {
        try {
            size = now.length();
            out = new FileOutputStream(now, true);
        } catch (IOException e) {
            Log.w(TAG, "journal", e);
            out = null;
        }
    }

    static synchronized void d(String line) {
        // the address given to the camera instead of the one of the phone stays, the others do not
        String s = line.replaceAll("(?i)\\b(?!02:)(?:[0-9a-f]{2}:){5}[0-9a-f]{2}\\b", "(mac)");
        Log.d(TAG, s);
        if (out == null) {
            return;
        }
        try {
            byte[] b = (clock.format(new Date()) + s + "\n").getBytes("UTF-8");
            out.write(b);
            size += b.length;
            if (size > MAX) {
                out.close();
                before.delete();
                now.renameTo(before);
                start();
            }
        } catch (IOException e) {
            Log.w(TAG, "journal", e);
        }
    }

    static void e(String what, Throwable e) {
        StringWriter w = new StringWriter();
        e.printStackTrace(new PrintWriter(w));
        d(what + ": " + w);
    }

    private static synchronized byte[] read() throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        for (File f : new File[] {before, now}) {
            if (f.exists()) {
                InputStream in = new FileInputStream(f);
                try {
                    for (int n = in.read(b); n > 0; n = in.read(b)) {
                        all.write(b, 0, n);
                    }
                } finally {
                    in.close();
                }
            }
        }
        return all.toByteArray();
    }

    /** Writes it to the Downloads folder. Returns its address, or null. */
    static Uri save(Context c) {
        try {
            return Store.download(c, NAME, "text/plain", read());
        } catch (IOException e) {
            e("journal not saved", e);
            return null;
        }
    }

    static Intent share(Uri uri) {
        return new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }
}
