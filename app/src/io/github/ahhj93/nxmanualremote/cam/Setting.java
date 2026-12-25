package io.github.ahhj93.nxmanualremote.cam;

/** The settings of the camera, with their names in the protocol. See docs/PROTOCOL.md. */
public enum Setting {
    MODE("DialModeValue", "SetDialMode", "DialModeValue", "RVF_DIAL_MODE_SETUP_VALUE"),
    SHUTTER("ShutterSpeedValue", "SetShutterSpeed", "ShutterSpeedValue", "RVF_SHUTTER_SPEED_SETUP_VALUE"),
    APERTURE("ApertureValue", "SetAperture", "ApertureValue", "RVF_APERTURE_SETUP_VALUE"),
    EV("EVValue", "SetEV", "EVValue", "RVF_EV_SETUP_VALUE"),
    ISO("ISOValue", "SetISO", "ISOValue", "RVF_ISO_SETUP_VALUE"),
    WB("WBValue", "SetWB", "WBValue", "RVF_WB_SETUP_VALUE"),
    METERING("MeteringValue", "SetMetering", "MeteringValue", "RVF_METERING_SETUP_VALUE"),
    DRIVE("DriveValue", "SetDrive", "DriveValue", "RVF_DRIVE_SETUP_VALUE"),
    QUALITY("QualityValue", "SetQuality", "QualityValue", "RVF_QUALITY_SETUP_VALUE"),
    SIZE("Resolutions", "SetResolution", "RESOLUTION", "RVF_RESOLUTION_SETUP_VALUE"),
    MOVIE("MovieResolutionValue", "SetMovieResolution", "MovieResolutionValue", "RVF_MOVIE_RESOLUTION_SETUP_VALUE"),
    FLASH("Flash", "SetFlash", "FLASHMODE", "RVF_FLASH_SETUP_VALUE"),
    TOUCH("TouchAF", "setTouchAFOption", "TOUCH_AF_OPTION", "RVF_TOUCH_AF_SETUP_VALUE"),
    AREA("AFAreaValue", "SetAFArea", "AFAreaValue", "RVF_AF_AREA_SETUP_VALUE"),
    STORAGE("FileSaveValue", "SetFileSave", "FileSaveValue", "RVF_FILE_SAVE_SETUP_VALUE"),
    STREAM("StreamQuality", "SetStreamQuality", "Quality", "RVF_STREAMING_QUALITY_SETUP");

    /** Block of the state. */
    final String block;
    final String action;
    final String argument;
    /** Variable of the events. */
    final String variable;

    Setting(String block, String action, String argument, String variable) {
        this.block = block;
        this.action = action;
        this.argument = argument;
        this.variable = variable;
    }
}
