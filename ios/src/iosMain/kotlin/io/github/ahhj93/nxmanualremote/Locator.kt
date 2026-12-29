@file:OptIn(ExperimentalForeignApi::class)

package io.github.ahhj93.nxmanualremote

import io.github.ahhj93.nxmanualremote.app.Whereabouts
import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.cam.Position
import kotlin.concurrent.Volatile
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
import platform.Foundation.NSError
import platform.Foundation.timeIntervalSince1970
import platform.darwin.NSObject

/** Asks the iPhone where it is. Main thread, unless it says otherwise. */
internal object Locator : Whereabouts.Source {
    enum class Access { UNKNOWN, REFUSED, ROUGH, GIVEN }

    /** To find itself the phone looks for the networks around it, and probably hears nothing of the camera meanwhile: it is asked now and then only. */
    private const val EVERY_MS = 60000

    /** Then it stops as soon as it is that precise, or after that long. */
    private const val PRECISE_M = 15.0
    private const val PATIENCE_MS = 20000

    val whereabouts = Whereabouts(Phone, Store.made(Phone.folder(NSApplicationSupportDirectory)) + "/places").also { it.source = this }
    private val ears = Ears()
    private val manager = CLLocationManager().apply {
        desiredAccuracy = kCLLocationAccuracyBest
        delegate = ears
    }
    private var turn = 0
    private var looking = false
    @Volatile
    private var given = access() == Access.GIVEN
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
    override fun allowed(): Boolean = given

    override fun run(on: Boolean) {
        turn++
        if (on) look(turn) else rest()
    }

    private fun look(now: Int) {
        if (now != turn) {
            return
        }
        looking = true
        manager.startUpdatingLocation()
        Phone.later(PATIENCE_MS) {
            if (now == turn && whereabouts.known()) {
                rest()
            }
        }
        Phone.later(EVERY_MS) { look(now) }
    }

    private fun rest() {
        if (looking) {
            looking = false
            manager.stopUpdatingLocation()
        }
    }

    private fun take(l: CLLocation) {
        if (l.horizontalAccuracy < 0) {
            return
        }
        val time = (l.timestamp.timeIntervalSince1970 * 1000).toLong()
        whereabouts.take(l.coordinate.useContents { Position(latitude, longitude, if (l.verticalAccuracy > 0) l.altitude else Double.NaN, l.horizontalAccuracy, time) }, "the iPhone")
        if (l.horizontalAccuracy <= PRECISE_M && whereabouts.known()) {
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
            given = now == Access.GIVEN
            val then = asked
            if (then != null && now != Access.UNKNOWN) {
                asked = null
                then(now)
            }
        }
    }
}
