package io.github.ahhj93.nxmanualremote

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import io.github.ahhj93.nxmanualremote.app.Whereabouts
import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.cam.Position

/** Asks Android where the phone is. */
internal class Locator(private val c: Context, private val to: Whereabouts) : LocationListener, Whereabouts.Source {
    private val lm = c.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    override fun allowed(): Boolean = allowed(c) && lm != null

    /** The phone itself can have it off. */
    fun on(): Boolean = try {
        lm != null && (lm.isProviderEnabled(LocationManager.GPS_PROVIDER) || lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER))
    } catch (e: RuntimeException) {
        false
    }

    override fun run(on: Boolean) {
        val from = lm ?: return
        if (!on) {
            try {
                from.removeUpdates(this)
            } catch (e: SecurityException) {
                Log.d("gps: ${e.message}")
            }
            return
        }
        for (name in arrayOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            try {
                if (from.getProvider(name) != null) {
                    from.getLastKnownLocation(name)?.let { onLocationChanged(it) }
                    from.requestLocationUpdates(name, if (name == LocationManager.NETWORK_PROVIDER) NETWORKS_MS else EVERY_MS, 0f, this, Looper.getMainLooper())
                }
            } catch (e: SecurityException) {
                Log.d("gps: ${e.message}")
            } catch (e: IllegalArgumentException) {
                Log.d("gps: no $name")
            }
        }
        if (!on()) {
            Log.d("gps: the phone has it off")
        }
    }

    override fun onLocationChanged(l: Location) {
        // the date given by the satellites is wrong by years on some old phones
        val age = (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1000000
        to.take(Position(l.latitude, l.longitude, if (l.hasAltitude()) l.altitude else Double.NaN, if (l.hasAccuracy()) l.accuracy.toDouble() else Double.NaN,
            System.currentTimeMillis() - age), l.provider ?: "")
    }

    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {
    }

    override fun onProviderEnabled(provider: String) = Log.d("gps: $provider on")

    override fun onProviderDisabled(provider: String) = Log.d("gps: $provider off")

    companion object {
        private const val EVERY_MS = 3000L

        /** To find itself by the networks the phone looks for them. It probably hears nothing of the camera meanwhile. */
        private const val NETWORKS_MS = 120000L

        fun allowed(c: Context): Boolean =
            Build.VERSION.SDK_INT < 23 || c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }
}
