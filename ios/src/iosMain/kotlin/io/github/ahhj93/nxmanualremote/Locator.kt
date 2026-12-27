@file:OptIn(ExperimentalForeignApi::class)

package io.github.ahhj93.nxmanualremote

import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.cam.Places
import io.github.ahhj93.nxmanualremote.cam.Position
import io.github.ahhj93.nxmanualremote.screen.Viewfinder.Fix
import kotlin.concurrent.Volatile
import kotlin.math.roundToInt
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreLocation.CLAccuracyAuthorization
import platform.CoreLocation.CLLocation
import platform.CoreLocation.CLLocationManager
import platform.CoreLocation.CLLocationManagerDelegateProtocol
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedAlways
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedWhenInUse
import platform.CoreLocation.kCLAuthorizationStatusNotDetermined
import platform.CoreLocation.kCLLocationAccuracyBest
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSDate
import platform.Foundation.NSError
import platform.Foundation.timeIntervalSince1970
import platform.darwin.NSObject

/**
 * Where the phone is, while the camera takes photos. Only when the option is on. What it finds
 * goes to the photos and nowhere else: never to the journal. Main thread, unless it says otherwise.
 */
internal object Locator {
    enum class Access { UNKNOWN, REFUSED, ROUGH, GIVEN }

    /** The option. */
    const val PLACE = "place"

    /** An older position is not the one of the photo. */
    private const val FRESH_MS = 180000
    /** To find itself the phone looks for the networks around it, and probably hears nothing of the camera meanwhile: it is asked now and then only. */
    private const val EVERY_MS = 60000
    /** Then it stops as soon as it is that precise, or after that long. */
    private const val PRECISE_M = 15.0
    private const val PATIENCE_MS = 20000

    /** Any thread. */
    val places by lazy { Places(Store.made(Phone.folder(NSApplicationSupportDirectory)) + "/places") }

    private val ears = Ears()
    private val manager by lazy {
        CLLocationManager().apply {
            desiredAccuracy = kCLLocationAccuracyBest
            delegate = ears
        }
    }
    private var running = false
    private var turn = 0
    private var looking = false
    @Volatile
    private var last: Position? = null
    /** Told when the position becomes known. */
    var watcher: (() -> Unit)? = null
    private var asked: ((Access) -> Unit)? = null

    fun access(): Access = when (manager.authorizationStatus) {
        kCLAuthorizationStatusNotDetermined -> Access.UNKNOWN
        kCLAuthorizationStatusAuthorizedAlways, kCLAuthorizationStatusAuthorizedWhenInUse ->
            if (manager.accuracyAuthorization == CLAccuracyAuthorization.CLAccuracyAuthorizationFullAccuracy) Access.GIVEN else Access.ROUGH
        else -> Access.REFUSED
    }

    /** then: with what the person answered, once. */
    fun ask(then: (Access) -> Unit) {
        val now = access()
        if (now != Access.UNKNOWN) {
            then(now)
            return
        }
        asked = then
        manager.requestWhenInUseAuthorization()
    }

    /** Any thread. */
    fun wanted(): Boolean = Phone.on(PLACE, false)

    fun run(yes: Boolean) {
        val on = yes && wanted() && access() == Access.GIVEN
        if (on == running) {
            return
        }
        running = on
        turn++
        Log.d("gps: " + if (on) "on" else "off")
        if (on) {
            look(turn)
        } else {
            rest()
            last = null
        }
    }

    private fun look(now: Int) {
        if (now != turn) {
            return
        }
        looking = true
        manager.startUpdatingLocation()
        Link.after(PATIENCE_MS) {
            if (now == turn && known()) {
                rest()
            }
        }
        Link.after(EVERY_MS) { look(now) }
    }

    private fun rest() {
        if (looking) {
            looking = false
            manager.stopUpdatingLocation()
        }
    }

    fun fix(): Fix = if (!running) Fix.OFF else if (known()) Fix.KNOWN else Fix.SEARCHING

    private fun now(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()

    private fun known(): Boolean = position() != null

    /** Any thread. null when it is not known. */
    fun position(): Position? = last?.let { if (now() - it.time < FRESH_MS) it else null }

    /** The camera took this photo now. Any thread. */
    fun taken(file: String) {
        if (wanted()) {
            places.taken(file, now(), position())
        }
    }

    /** Where this photo was taken, or null. date: as the photo says it. Any thread. */
    fun of(file: String, date: String): Position? = if (wanted()) places.of(file, date) else null

    private fun take(l: CLLocation) {
        val time = (l.timestamp.timeIntervalSince1970 * 1000).toLong()
        if (!running || l.horizontalAccuracy < 0 || now() - time > FRESH_MS) {
            return
        }
        val before = known()
        val p = l.coordinate.useContents { Position(latitude, longitude, if (l.verticalAccuracy > 0) l.altitude else Double.NaN, l.horizontalAccuracy, time) }
        last = p
        if (!before) {
            Log.d("gps: known, to ${p.error.roundToInt()} m")
            places.found(p, now())
            watcher?.invoke()
        }
        if (p.error <= PRECISE_M) {
            rest()
        }
    }

    private class Ears : NSObject(), CLLocationManagerDelegateProtocol {
        override fun locationManager(manager: CLLocationManager, didUpdateLocations: List<*>) {
            (didUpdateLocations.lastOrNull() as? CLLocation)?.let { take(it) }
        }

        override fun locationManager(manager: CLLocationManager, didFailWithError: NSError) = Log.d("gps: error ${didFailWithError.code}")

        override fun locationManagerDidChangeAuthorization(manager: CLLocationManager) {
            val now = access()
            val then = asked
            if (then != null && now != Access.UNKNOWN) {
                asked = null
                then(now)
            }
        }
    }
}
