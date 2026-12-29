package io.github.ahhj93.nxmanualremote.app

import kotlin.math.roundToInt

/** A line of a page of photos: the title of a day, or photos beside one another. */
class Line<T>(val title: String?) {
    val photos = ArrayList<T>()

    companion object {
        /** How many photos beside one another. width: of the screen, in the unit that is the same on all of them. */
        fun columns(width: Float): Int = maxOf(3, (width / 120).roundToInt())

        /** The photos come sorted. day: "" when nobody knows. */
        fun <T> all(photos: List<T>, columns: Int, day: (T) -> String): List<Line<T>> {
            val all = ArrayList<Line<T>>()
            var before = ""
            var line: Line<T>? = null
            for (i in photos) {
                val d = day(i)
                if (d != before) {
                    before = d
                    all.add(Line(d))
                    line = null
                }
                if (line == null || line.photos.size == columns) {
                    line = Line(null)
                    all.add(line)
                }
                line.photos.add(i)
            }
            return all
        }
    }
}
