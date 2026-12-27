package io.github.ahhj93.nxmanualremote.cam

/** What the camera says about itself. Filled by the network threads, read by the screen. */
class State internal constructor() {
    private class Option {
        var values: List<String> = emptyList()
        var current = ""
        /** Values of other settings with which this one is not available. */
        var disabled: Map<String, List<String>> = emptyMap()
    }

    private val lock = Monitor()
    private val options = Array(SETTINGS.size) { Option() }
    /** Ratio of each photo size, and black bars {left, top} of the live view for each ratio. */
    private val ratios = HashMap<String, String>()
    private val bars = HashMap<String, IntArray>()

    /**
     * What the camera chooses itself and may not be true any more. An NX3000 in Auto gives a
     * speed and an aperture measured before it opened its live view, and never others.
     */
    private val doubtful = HashSet<Setting>()
    /** The mode of the last answer that named everything. */
    private var modeRead = ""

    private var highUrl = ""
    private var lowUrl = ""
    private var shots = -1
    private var movieSeconds = -1
    private var rotation = 'D'
    private var manualFocus = false
    /** The camera told that no flash is on it. Many never tell. */
    private var flashOff = false
    /** What the camera shows for its flash on its own screen, or "". */
    private var flashShown = ""
    private var minZoom = 0
    private var maxZoom = 0
    private var zoom = 0
    private var version = ""

    private fun option(s: Setting): Option = options[s.ordinal]

    // ---------------------------------------------------------------- for the screen

    fun values(s: Setting): List<String> = lock.hold { option(s).values }

    /** "" when it is not known. */
    fun current(s: Setting): String = lock.hold {
        // it may keep the value that was chosen, but does not use it
        if (s == Setting.FLASH && noFlash()) "Off" else option(s).current
    }

    /**
     * Whether there is no flash to choose for. A camera that says so but still shows a flash
     * has one of its own.
     */
    fun noFlash(): Boolean = lock.hold { flashOff && (flashShown.isEmpty() || flashShown.equals("Off", ignoreCase = true)) }

    internal fun flashOff(): Boolean = lock.hold { flashOff }

    /** Whether the camera offers a choice now. */
    fun available(s: Setting): Boolean = lock.hold {
        val o = option(s)
        if (o.values.size < 2 || s == Setting.FLASH && noFlash()) {
            false
        } else if (o.disabled.any { rule -> other(rule.key).let { now -> rule.value.any { it.equals(now, ignoreCase = true) } } }) {
            false
        } else {
            byHand(s)
        }
    }

    /** The lists of the speeds and the apertures are also sent when the camera chooses them. */
    private fun byHand(s: Setting): Boolean {
        val mode = current(Setting.MODE).uppercase()
        if (mode.length == 1) {
            return when (s) {
                Setting.SHUTTER -> mode == "M" || mode == "S"
                Setting.APERTURE -> mode == "M" || mode == "A"
                Setting.EV -> mode != "M"
                else -> true
            }
        }
        return s != Setting.SHUTTER && s != Setting.APERTURE || mode.isEmpty()
    }

    /** Whether current() is what the camera uses now. */
    fun known(s: Setting): Boolean = lock.hold { option(s).current.isNotEmpty() && s !in doubtful }

    private fun chosen(s: Setting): Boolean = option(s).current.isNotEmpty() && !byHand(s)

    /** After an answer that names everything. */
    private fun doubt(modeBefore: String, shutter: String, aperture: String) {
        val mode = current(Setting.MODE)
        if (mode == modeBefore) {
            if (shutter != current(Setting.SHUTTER) || aperture != current(Setting.APERTURE)) {
                doubtful.clear()
            }
            return
        }
        doubtful.clear()
        // at the start it has not seen anything yet
        if (modeBefore.isEmpty() || mode.length > 1) {
            otherMode()
        }
    }

    /** What the camera chooses from now on is not known yet. */
    private fun otherMode() {
        doubtful.clear()
        for (s in arrayOf(Setting.SHUTTER, Setting.APERTURE)) {
            if (chosen(s)) {
                doubtful.add(s)
            }
        }
    }

    private fun other(name: String): String {
        if (name == "AFMode") {
            return if (manualFocus) "MF" else "AF"
        }
        val s = SETTINGS.firstOrNull { it.block == name || it.block == name + "Value" }
        return if (s == null) "" else option(s).current
    }

    /** For a setting that only this app knows. */
    internal fun offer(s: Setting, values: List<String>) {
        lock.hold {
            option(s).values = values
            option(s).current = values[0]
        }
    }

    /** The cameras of 2012 do not send whole photos in this mode. They also give no version. */
    internal fun onlySmallPhotos(): Boolean = lock.hold {
        val digits = version.filter { it in '0'..'9' || it == '.' }
        digits.isEmpty() || digits.startsWith("0")
    }

    /** Photos left on the card, or -1. */
    fun shots(): Int = lock.hold { shots }

    /** Seconds of movie left on the card, or -1. */
    fun movieSeconds(): Int = lock.hold { movieSeconds }

    /** D: level, L and R: on its side, U: upside down. */
    fun rotation(): Char = lock.hold { rotation }

    fun manualFocus(): Boolean = lock.hold { manualFocus }

    fun powerZoom(): Boolean = lock.hold { maxZoom > minZoom }

    fun version(): String = lock.hold { version }

    /**
     * Black bars {left, top} of the live view, for an image of 640x480. The photo fills
     * the rest.
     */
    fun bars(): IntArray = lock.hold { ratios[current(Setting.SIZE)]?.let { bars[it] }?.copyOf() ?: intArrayOf(0, 0) }

    internal fun streamUrl(): String = lock.hold {
        if (current(Setting.STREAM).equals("low", ignoreCase = true) && lowUrl.isNotEmpty()) lowUrl else highUrl
    }

    // --------------------------------------------------------------- for the network

    /** The answer to GetInfomation or SetDialMode: replaces everything it names. */
    internal fun read(answer: Element, model: String) {
        lock.hold { readAll(answer, model) }
    }

    private fun readAll(answer: Element, model: String) {
        val info = if (answer.name == "GETINFORMATIONRESULT") answer else Xml.all(answer, "GETINFORMATIONRESULT").firstOrNull()
        val urls = Xml.all(answer, "StreamUrl").firstOrNull()
        if (urls != null) {
            val high = Xml.text(urls, "QualityHighUrl")
            highUrl = if (high.isNotEmpty()) high else Xml.text(urls)
            lowUrl = Xml.text(urls, "QualityLowUrl")
        }
        for (e in Xml.all(answer, "GETIPRESULT")) {
            // the cameras of 2012
            if (highUrl.isEmpty() && Xml.text(e).startsWith("http")) {
                highUrl = Xml.text(e)
            }
        }
        if (info == null) {
            return
        }
        val mode = modeRead
        val shutter = current(Setting.SHUTTER)
        val aperture = current(Setting.APERTURE)
        for (s in SETTINGS) {
            val block = Xml.child(info, s.block)
            if (block != null) {
                options[s.ordinal] = option(s, block)
            }
        }
        modeRead = current(Setting.MODE)
        doubt(mode, shutter, aperture)
        version = Xml.text(info, "Version")
        shots = number(Xml.text(info, "AVAILSHOTS"), shots)
        movieSeconds = number(Xml.text(info, "RemainRecTime"), movieSeconds)
        val focus = Xml.text(info, "DefaultFocusState")
        if (focus.isNotEmpty()) {
            manualFocus = focus.equals("mf", ignoreCase = true)
        }
        put("RVF_FLASH_STROBE_STATUS", Xml.text(info, "FlashStrobeStatus"))
        val display = Xml.child(info, "FlashDisplay")
        flashShown = if (display == null) "" else Xml.text(display, "CurrentFlashDisplay")
        turn(Xml.text(info, "ROTATION"), model)
        val z = Xml.child(info, "ZoomInfo")
        if (z != null) {
            minZoom = number(Xml.text(z, "MinZoom"), 0)
            maxZoom = number(Xml.text(z, "MaxZoom"), 0)
            zoom = number(Xml.text(z, "DefaultZoom"), 0)
        }
        val offsets = Xml.child(info, "RatioOffset")
        if (offsets != null) {
            for (e in offsets.children) {
                if (Xml.text(e, "Ratio").isNotEmpty()) {
                    bars[Xml.text(e, "Ratio")] = intArrayOf(number(Xml.text(e, "Width"), 0), number(Xml.text(e, "Height"), 0))
                }
            }
        }
    }

    private fun option(s: Setting, block: Element): Option {
        val o = Option()
        val values = ArrayList<String>()
        for (e in block.children) {
            if (s == Setting.SIZE) {
                if (e.name == "Resolution") {
                    val size = Xml.text(e, "Width") + "x" + Xml.text(e, "Height")
                    values.add(size)
                    ratios[size] = Xml.text(e, "Ratio")
                }
            } else if (e.name == "Supports" || e.name == "Quality") {
                for (v in e.children) {
                    if (v.name == "S" || v.name == "Support" || v.name == "Option") {
                        values.add(Xml.text(v))
                    }
                }
            }
            // "Default", but also "Defaultflash"
            if (e.name.startsWith("DEFAULT", ignoreCase = true)) {
                o.current = Xml.text(e)
            }
        }
        o.values = values
        val d = Xml.child(block, "Disable")
        if (d != null) {
            o.disabled = d.children.groupBy({ it.name }, { Xml.text(it) })
        }
        return o
    }

    internal fun set(s: Setting, value: String) {
        lock.hold {
            val other = s == Setting.MODE && value != option(s).current
            option(s).current = value
            if (other) {
                otherMode()
            }
        }
    }

    /** One value of an answer or of an event. False when nothing is known about it. */
    internal fun put(name: String, value: String): Boolean = lock.hold { value.isEmpty() || value == "NULL" || note(name, value) }

    private fun note(name: String, value: String): Boolean {
        for (s in SETTINGS) {
            if (name == s.variable || name == s.block && s != Setting.SIZE) {
                set(s, value)
                if (chosen(s)) {
                    doubtful.clear()
                }
                return true
            }
        }
        when (name) {
            // it depends on the zoom of the lens
            "RVF_APERTURE_LIST" -> option(Setting.APERTURE).values = list(value)
            // the fastest ones are not there with a flash
            "RVF_SHUTTER_SPEED_LIST" -> option(Setting.SHUTTER).values = list(value)
            "AVAILSHOTS", "RVF_REMAIN_SHOT_COUNT_VALUE" -> shots = number(value, shots)
            "RemainRecTime", "RVF_REMAIN_REC_TIME_VALUE" -> movieSeconds = number(value, movieSeconds)
            "RVF_FOCUS_STATUS" -> manualFocus = value == "1"
            "RVF_FLASH_STROBE_STATUS" -> {
                val off = value.equals("DETACHED", ignoreCase = true)
                flashShown = if (off == flashOff) flashShown else "" // of the time before
                flashOff = off
            }
            "CurrentFlashDisplay" -> flashShown = value
            "RVF_ROTATION_STATUS" -> turn(value)
            "CURRENTZOOM", "RVF_CURRENT_ZOOM_VALUE" -> zoom = number(value, zoom)
            else -> return false
        }
        return true
    }

    /** A number at the start of the session. The recent models only announce a letter, later. */
    private fun turn(value: String, model: String) {
        val n = number(value, -1)
        if (n < 0) {
            turn(value)
        } else if (model.startsWith("WB850")) {
            rotation = if (n == 1) 'R' else if (n == 2) 'U' else if (n == 3) 'L' else 'D'
        } else if (!version.startsWith("CSC")) {
            rotation = if (n == 2) 'L' else if (n == 3) 'U' else if (n == 4) 'R' else 'D'
        }
    }

    private fun turn(value: String) {
        if (value.isNotEmpty() && value.last() in "DULR") {
            rotation = value.last()
        }
    }

    private companion object {
        val SETTINGS = Setting.values()

        fun number(s: String, otherwise: Int): Int = s.trimmed().toIntOrNull() ?: otherwise

        /** "1/60, 1/50" */
        fun list(value: String): List<String> = value.cut(',').map { it.trimmed() }.dropLastWhile { it.isEmpty() }
    }
}
