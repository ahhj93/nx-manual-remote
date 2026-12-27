package io.github.ahhj93.nxmanualremote.cam

/**
 * How far the live view is behind. What waits to be read is not seen in the time that an
 * image needs in the decoder: without this the delay can grow and stay, while all looks well.
 */
class Late {
    /** Of an image, and of what waits, both smoothed: a complete image is many times larger than the others. */
    private var size = 0.0
    private var queue = 0.0
    private var sum = 0.0
    private var count = 0
    private var lasted = 0
    private var skipping = false

    /**
     * An image of the stream was read. bytes: what waits behind it. key: it stands alone.
     * False when it must not be shown, because the ones that wait are newer.
     */
    fun take(length: Int, bytes: Int, key: Boolean): Boolean {
        size = if (size == 0.0) length.toDouble() else size + (length - size) / 30
        queue += (bytes - queue) / 15
        sum += bytes
        count++
        val waiting = (bytes / maxOf(1.0, size)).toInt()
        if (skipping) {
            // the next ones make no sense before a complete one
            skipping = !key || waiting >= MANY
            lasted = 0
            return !skipping
        }
        lasted = if (waiting >= MANY) lasted + 1 else 0
        skipping = lasted >= LASTS
        return !skipping
    }

    /** Whether take() just began to leave images out. */
    fun skips(): Boolean = skipping

    /** What waits now, in milliseconds of live view. */
    fun ms(): Int = (queue / maxOf(1.0, size) * FRAME_MS).toInt()

    /** What waited on average since the last call, in milliseconds. */
    fun average(): Int {
        val ms = if (count == 0) 0 else (sum / count / maxOf(1.0, size) * FRAME_MS).toInt()
        sum = 0.0
        count = 0
        return ms
    }

    private companion object {
        /** Behind for that many images in a row: it does not catch up by itself. */
        const val LASTS = 45
        /** Two images often arrive together, so a few that wait mean nothing. */
        const val MANY = 5
        const val FRAME_MS = 1001 / 30.0
    }
}
