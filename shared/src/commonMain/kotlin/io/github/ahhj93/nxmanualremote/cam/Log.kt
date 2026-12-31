package io.github.ahhj93.nxmanualremote.cam

import kotlin.concurrent.Volatile

/** Where this package writes what happens. It knows nothing of the phone, so that it can be tested without. */
object Log {
    interface Sink {
        fun write(line: String)
    }

    @Volatile
    private var sink: Sink = object : Sink {
        override fun write(line: String) = println(line)
    }

    fun to(s: Sink) {
        sink = s
    }

    /** Without the addresses of devices. The one given to the camera instead of that of the phone stays. */
    private val ADDRESSES = Regex("\\b(?!02:)(?:[0-9a-f]{2}:){5}[0-9a-f]{2}\\b", RegexOption.IGNORE_CASE)

    /** A position, as Stamp gives it to the camera. */
    private val PLACES = Regex("\\b[NS]\\d+X[EW]\\d+\\b")

    fun d(line: String) = sink.write(line.replace(ADDRESSES, "(mac)").replace(PLACES, "(place)"))

    fun e(what: String, e: Throwable) = d(what + ": " + e.stackTraceToString())
}
