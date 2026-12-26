package io.github.ahhj93.nxmanualremote.cam;

/** A place on Earth, and when it was measured. */
public final class Position {
    /** Degrees: north and east are positive. */
    public final double latitude, longitude;
    /** Metres. NaN: not known. */
    public final double altitude, error;
    /** Milliseconds since 1970. */
    public final long time;

    public Position(double latitude, double longitude, double altitude, double error, long time) {
        this.latitude = latitude;
        this.longitude = longitude;
        this.altitude = altitude;
        this.error = error;
        this.time = time;
    }
}
