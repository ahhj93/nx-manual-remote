package io.github.ahhj93.nxmanualremote.cam

import kotlin.jvm.JvmField

/**
 * A place on Earth, and when it was measured.
 *
 * latitude, longitude: degrees, north and east are positive. altitude, error: metres, NaN
 * when they are not known. time: milliseconds since 1970.
 */
class Position(
    @JvmField val latitude: Double,
    @JvmField val longitude: Double,
    @JvmField val altitude: Double,
    @JvmField val error: Double,
    @JvmField val time: Long
)
