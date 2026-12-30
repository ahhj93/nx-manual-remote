package io.github.ahhj93.nxmanualremote.screen

import io.github.ahhj93.nxmanualremote.cam.cut
import kotlin.math.min

// What several parts of the viewfinder and of the pages draw.

/** The size with which it is not wider than that. */
internal fun Pen.fit(s: String, size: Float, bold: Boolean, maxWidth: Float): Float {
    val width = measure(s, size, bold)
    return if (width > maxWidth && width > 0) size * maxWidth / width else size
}

/** Text centred on (cx, cy), the same way whatever its letters are. */
internal fun Pen.centred(s: String, cx: Float, cy: Float, size: Float, bold: Boolean, color: Int) =
    text(s, cx, cy + drop(size, bold), size, bold, color, false)

/** The same in bold, made smaller when it is too wide. */
internal fun Pen.put(s: String, cx: Float, cy: Float, size: Float, color: Int, maxWidth: Float) =
    centred(s, cx, cy, fit(s, size, true, maxWidth), true, color)

/** Points to the right, turned by deg clockwise. */
internal fun Pen.triangle(cx: Float, cy: Float, size: Float, deg: Float, color: Int) {
    save()
    rotate(deg, cx, cy)
    trace(Trace().move(cx + size * 0.6f, cy).line(cx - size * 0.4f, cy - size * 0.6f).line(cx - size * 0.4f, cy + size * 0.6f).close(), color, 0f, false)
    restore()
}

/** To close something. u: the unit of the drawings. */
internal fun Pen.cross(x: Float, y: Float, u: Float, color: Int) {
    val k = 5 * u
    line(x - k, y - k, x + k, y + k, color, 1.8f * u)
    line(x - k, y + k, x + k, y - k, color, 1.8f * u)
}

/** A drawing, or one or two lines of text. */
internal fun Pen.choice(v: Choice, cx: Float, cy: Float, width: Float, u: Float, color: Int) {
    if (v.icon != Glyph.NONE) {
        Glyph.draw(this, v.icon, v.tag, cx, cy, min(25 * u, width), color)
        return
    }
    val cut = v.text.indexOf('\n')
    if (cut < 0) {
        put(v.text, cx, cy, 15 * u, color, width - 6 * u)
    } else {
        put(v.text.substring(0, cut), cx, cy - 7 * u, 13 * u, color, width - 6 * u)
        put(v.text.substring(cut + 1), cx, cy + 7 * u, 13 * u, color, width - 6 * u)
    }
}

/** Its lines when it may not be wider than that. */
internal fun Pen.wrap(s: String, size: Float, bold: Boolean, width: Float): List<String> {
    val lines = ArrayList<String>()
    for (part in s.cut('\n')) {
        var line = ""
        for (word in part.cut(' ')) {
            val longer = if (line.isEmpty()) word else "$line $word"
            if (line.isNotEmpty() && measure(longer, size, bold) > width) {
                lines.add(line)
                line = word
            } else {
                line = longer
            }
        }
        lines.add(line)
    }
    return lines
}

/** As much of it as there is room for. */
internal fun Pen.short(s: String, size: Float, bold: Boolean, width: Float): String {
    if (s.isEmpty() || measure(s, size, bold) <= width) {
        return s
    }
    var n = s.length - 1
    while (n > 0 && measure(s.substring(0, n) + "…", size, bold) > width) {
        n--
    }
    return s.substring(0, n) + "…"
}
