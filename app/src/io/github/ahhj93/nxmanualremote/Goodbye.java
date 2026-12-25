package io.github.ahhj93.nxmanualremote;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/**
 * Says goodbye when the app is swiped away from the recent ones. A camera that never hears it
 * believes that the phone is still there, and may give no live view the next time.
 */
public final class Goodbye extends Service {
    private static final int LEAVE_MS = 1500;

    private static boolean leaving;

    /** Whether there is a camera to say goodbye to. */
    static void to(Context c, boolean camera) {
        if (leaving) {
            return; // the app has to live until the goodbye is said
        }
        Intent i = new Intent(c, Goodbye.class);
        try {
            if (camera) {
                c.startService(i);
            } else {
                c.stopService(i);
            }
        } catch (RuntimeException e) {
            Journal.d("goodbye: " + e); // the app is no longer in front
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int id) {
        return START_NOT_STICKY;
    }

    @Override
    public void onTaskRemoved(Intent root) {
        Journal.d("swiped away");
        leaving = true;
        Link.get(this).quit();
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                leaving = false;
                stopSelf();
            }
        }, LEAVE_MS);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
