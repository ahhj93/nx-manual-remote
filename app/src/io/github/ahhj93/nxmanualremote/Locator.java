package io.github.ahhj93.nxmanualremote;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import io.github.ahhj93.nxmanualremote.cam.Places;
import io.github.ahhj93.nxmanualremote.cam.Position;
import io.github.ahhj93.nxmanualremote.screen.Viewfinder;
import java.io.File;

/**
 * Where the phone is, while the camera takes photos. Only when the option is on. What it
 * finds goes to the photos and nowhere else: never to the journal.
 */
final class Locator implements LocationListener {
    private static final int EVERY_MS = 3000;
    /** To find itself by the networks the phone looks for them. It probably hears nothing of the camera meanwhile. */
    private static final int NETWORKS_MS = 120000;
    /** An older position is not the one of the photo. */
    private static final long FRESH_MS = 180000;
    /** The satellites are more precise than the networks: they are preferred for that long. */
    private static final long PRECISE_MS = 30000;

    final Places places;
    private final Context c;
    private final LocationManager lm;
    private boolean running;
    private volatile Location last;
    private Runnable watcher;

    Locator(Context c) {
        this.c = c;
        lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        places = new Places(new File(c.getFilesDir(), "places").getPath());
    }

    static boolean allowed(Context c) {
        return Build.VERSION.SDK_INT < 23 || c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean wanted(Context c) {
        return Ui.on(c, Ui.PLACE) && allowed(c);
    }

    /** The phone itself can have it off. */
    boolean on() {
        try {
            return lm != null && (lm.isProviderEnabled(LocationManager.GPS_PROVIDER) || lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER));
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Main thread. */
    void run(boolean yes) {
        yes &= wanted(c) && lm != null;
        if (yes == running) {
            return;
        }
        running = yes;
        if (!yes) {
            last = null;
            try {
                lm.removeUpdates(this);
            } catch (SecurityException e) {
                Journal.d("gps: " + e.getMessage());
            }
            Journal.d("gps: off");
            return;
        }
        for (String from : new String[] {LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
            try {
                if (lm.getProvider(from) != null) {
                    take(lm.getLastKnownLocation(from));
                    lm.requestLocationUpdates(from, from.equals(LocationManager.NETWORK_PROVIDER) ? NETWORKS_MS : EVERY_MS, 0, this, Looper.getMainLooper());
                }
            } catch (SecurityException e) {
                Journal.d("gps: " + e.getMessage());
            } catch (IllegalArgumentException e) {
                Journal.d("gps: no " + from);
            }
        }
        Journal.d("gps: on" + (on() ? "" : ", but the phone has it off"));
    }

    /** Told when the position becomes known. null: nobody. Main thread. */
    void watch(Runnable r) {
        watcher = r;
    }

    Viewfinder.Fix fix() {
        return !running ? Viewfinder.Fix.OFF : fresh(last) ? Viewfinder.Fix.KNOWN : Viewfinder.Fix.SEARCHING;
    }

    /** Any thread. null when it is not known. */
    Position position() {
        Location l = last;
        return running && fresh(l) ? position(l) : null;
    }

    private static Position position(Location l) {
        return new Position(l.getLatitude(), l.getLongitude(), l.hasAltitude() ? l.getAltitude() : Double.NaN, l.hasAccuracy() ? l.getAccuracy() : Double.NaN,
                System.currentTimeMillis() - age(l)); // the date given by the satellites is wrong by years on some old phones
    }

    private static long age(Location l) {
        return (SystemClock.elapsedRealtimeNanos() - l.getElapsedRealtimeNanos()) / 1000000;
    }

    private static boolean fresh(Location l) {
        return l != null && age(l) < FRESH_MS;
    }

    private void take(Location l) {
        Location old = last;
        if (!fresh(l) || fresh(old) && age(old) < PRECISE_MS && l.getAccuracy() > 2 * old.getAccuracy()) {
            return;
        }
        last = l;
        if (!fresh(old)) {
            Journal.d("gps: known by " + l.getProvider() + ", to " + Math.round(l.getAccuracy()) + " m");
            places.found(position(l), System.currentTimeMillis());
            if (watcher != null) {
                watcher.run();
            }
        }
    }

    @Override
    public void onLocationChanged(Location l) {
        take(l);
    }

    @Override
    public void onStatusChanged(String provider, int status, Bundle extras) {
    }

    @Override
    public void onProviderEnabled(String provider) {
        Journal.d("gps: " + provider + " on");
    }

    @Override
    public void onProviderDisabled(String provider) {
        Journal.d("gps: " + provider + " off");
    }
}
