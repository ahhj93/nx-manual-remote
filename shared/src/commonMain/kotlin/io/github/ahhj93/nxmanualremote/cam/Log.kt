package io.github.ahhj93.nxmanualremote.cam

import kotlin.concurrent.Volatile
import kotlin.jvm.JvmStatic

/** Where this package writes what happens. It knows nothing of the phone, so that it can be tested without. */
object Log {
    interface Sink {
        fun write(line: String)
    }

    @Volatile
    private var sink: Sink = object : Sink {
        override fun write(line: String) = println(line)
    }

    @JvmStatic
    fun to(s: Sink) {
        sink = s
    }

    @JvmStatic
    fun d(line: String) = sink.write(line)
}
