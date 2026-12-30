package io.github.ahhj93.nxmanualremote.screen

/** The last places of a finger, for its speed when it leaves. */
internal class Trail {
    private val times = ArrayList<Long>()
    private val places = ArrayList<Float>()

    fun begin(time: Long, at: Float) {
        times.clear()
        places.clear()
        add(time, at)
    }

    fun add(time: Long, at: Float) {
        times.add(time)
        places.add(at)
        if (times.size > 40) {
            times.removeAt(0)
            places.removeAt(0)
        }
    }

    /** In a second, over the last tenth of one. */
    fun speed(): Float {
        val end = times.size - 1
        val from = times.indexOfFirst { times[end] - it <= 100 }
        val ms = times[end] - times[from]
        return if (ms < 5) 0f else (places[end] - places[from]) * 1000 / ms
    }
}
