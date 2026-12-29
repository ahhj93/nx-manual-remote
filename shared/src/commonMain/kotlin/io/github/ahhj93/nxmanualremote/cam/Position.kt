package io.github.ahhj93.nxmanualremote.cam


/**
 * A place on Earth, and when it was measured.
 *
 * latitude, longitude: degrees, north and east are positive. altitude, error: metres, NaN
 * when they are not known. time: milliseconds since 1970.
 */
class Position(
    val latitude: Double,
    val longitude: Double,
    val altitude: Double,
    val error: Double,
    val time: Long
)
