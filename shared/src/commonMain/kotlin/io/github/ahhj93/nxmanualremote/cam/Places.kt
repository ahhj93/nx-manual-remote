package io.github.ahhj93.nxmanualremote.cam

import kotlin.math.abs

/**
 * Where the phone was for each photo it took, so that the photos can be copied from the card
 * days later. The camera uses a name again after a while, so its date must fit too.
 *
 * file: the path where they are kept.
 */
class Places(private val file: String) {
    private class Shot(
        val name: String,
        /** By the phone. */
        val time: Long,
        /** By the camera, or "". */
        var date: String,
        /** null: not known yet. */
        var position: Position?
    )

    private val lock = Monitor()
    private val shots = ArrayList<Shot>()

    init {
        val text = readFile(file)
        if (text == null) {
            Log.d("places: none yet")
        } else {
            for (line in text.lineSequence()) {
                if (line.isNotEmpty()) {
                    read(line)
                }
            }
        }
    }

    private fun read(line: String) {
        val v = line.cut('\t')
        try {
            shots.add(Shot(v[0], v[1].toLong(), v[2], Position(v[3].toDouble(), v[4].toDouble(), v[5].toDouble(), v[6].toDouble(), v[7].toLong())))
        } catch (e: RuntimeException) {
            Log.d("places: a line is not complete")
        }
    }

    /** A photo was taken now. name: "SAM_8842.SRW", or "" for a burst. position: null when it is not known yet. */
    fun taken(name: String, now: Long, position: Position?) {
        lock.hold {
            val i = shots.iterator()
            while (i.hasNext()) {
                val old = i.next()
                if (old.time < now - KEPT_MS || old.position == null && old.time < now - LATE_MS || shots.size > MOST && old === shots[0]) {
                    i.remove()
                }
            }
            shots.add(Shot(base(name), now, "", position))
            write()
        }
    }

    /** The photo was sent to the phone: its date tells about the clock of the camera. */
    fun dated(name: String, date: String) {
        lock.hold {
            val base = base(name)
            val s = shots.takeLast(5).lastOrNull { it.name == base }
            if (s != null && date.isNotEmpty()) {
                s.date = date
                write()
            }
        }
    }

    /** For the photos that were taken just before the position was known. */
    fun found(position: Position, now: Long) {
        lock.hold {
            var some = false
            for (s in shots) {
                if (s.position == null && now - s.time < LATE_MS) {
                    s.position = position
                    some = true
                }
            }
            if (some) {
                write()
            }
        }
    }

    /** Of a photo of the card, or null. date: as the photo says it. */
    fun of(name: String, date: String): Position? = lock.hold { search(base(name), date) }

    private fun search(base: String, date: String): Position? {
        val at = localTime(date)
        if (at == 0L) {
            return null
        }
        var clock: Long? = null
        for (s in shots) {
            if (s.name == base && s.date == date) {
                return s.position
            }
            if (s.date.isNotEmpty()) {
                clock = localTime(s.date) - s.time
            }
        }
        var best: Shot? = null
        var least = Long.MAX_VALUE
        for (s in shots) {
            val gap = abs(at - s.time - (clock ?: 0))
            val most = if (s.name.isEmpty()) {
                if (clock != null) BURST_MS else -1
            } else if (s.name != base || s.date.isNotEmpty()) {
                -1
            } else {
                if (clock != null) DRIFT_MS else ZONES_MS
            }
            if (gap <= most && gap < least) {
                best = s
                least = gap
            }
        }
        return best?.position
    }

    private fun write() {
        val b = StringBuilder()
        for (s in shots) {
            val p = s.position ?: continue
            b.append("${s.name}\t${s.time}\t${s.date}\t${p.latitude}\t${p.longitude}\t${p.altitude}\t${p.error}\t${p.time}\n")
        }
        try {
            if (!writeFile(file, b.toString())) {
                Log.d("places: not kept")
            }
        } catch (e: IOException) {
            Log.d("places: not kept, ${e.message}")
        }
    }

    private companion object {
        const val KEPT_MS = 60L * 24 * 3600000
        const val MOST = 3000
        /** A position found that long after a photo still counts for it. */
        const val LATE_MS = 180000L
        /** The clock of the camera compared with the one of the phone, from one photo to another. */
        const val DRIFT_MS = 120000L
        /** Before that is known: both may be set to another time zone. */
        const val ZONES_MS = 26L * 3600000
        /** The photos of a burst have no name when they are taken. */
        const val BURST_MS = 15000L

        val ENDS = Regex("(_SMALL)?(\\.[A-Z0-9]+)?(_SM)?$")

        /** "SAM_8842" for the photo, its RAW file and its small copy. */
        fun base(name: String): String = name.uppercase().replace(ENDS, "")
    }
}
