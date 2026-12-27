package io.github.ahhj93.nxmanualremote.cam

/** name: without its prefix. */
internal class Element(tag: String, private val attributes: Map<String, String>) {
    val name: String = tag.substring(tag.indexOf(':') + 1)
    val children = ArrayList<Element>()
    /** Texts and elements, in their order. */
    private val content = ArrayList<Any>()

    fun add(child: Element) {
        children.add(child)
        content.add(child)
    }

    fun add(text: String) {
        content.add(text)
    }

    /** "" when it is not there. */
    fun attribute(name: String): String = attributes[name] ?: ""

    fun text(to: StringBuilder) {
        for (c in content) {
            if (c is Element) {
                c.text(to)
            } else {
                to.append(c)
            }
        }
    }
}

/** What is needed of XML, whatever the prefixes of the names. */
internal object Xml {
    fun parse(text: String): Element = Reader(text).read()

    fun name(e: Element): String = e.name

    fun children(e: Element): List<Element> = e.children

    /** The direct child of this name, or null. */
    fun child(e: Element, name: String): Element? = e.children.firstOrNull { it.name == name }

    /** Every element of this name, at any depth. */
    fun all(e: Element, name: String): List<Element> {
        val found = ArrayList<Element>()
        collect(e, name, found)
        return found
    }

    private fun collect(e: Element, name: String, found: MutableList<Element>) {
        for (c in e.children) {
            if (c.name == name) {
                found.add(c)
            }
            collect(c, name, found)
        }
    }

    /** Text of the direct child, "" when it is not there. */
    fun text(e: Element, name: String): String {
        val c = child(e, name)
        return if (c == null) "" else text(c)
    }

    fun text(e: Element): String {
        val s = StringBuilder()
        e.text(s)
        return s.toString().trimmed()
    }

    fun escape(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    /** Takes a lone "&", which cameras write in names, and what follows the end. */
    private class Reader(private val s: String) {
        private var at = maxOf(0, s.indexOf('<'))

        fun read(): Element {
            val open = ArrayList<Element>()
            while (true) {
                val next = s.indexOf('<', at)
                if (next < 0) {
                    throw bad(if (open.isEmpty()) "nothing" else "no end of " + open.last().name)
                }
                if (next > at && open.isNotEmpty()) {
                    open.last().add(plain(at, next))
                }
                at = next
                if (s.startsWith("<!--", at)) {
                    at += 4
                    after("-->")
                } else if (s.startsWith("<![CDATA[", at)) {
                    val from = at + 9
                    after("]]>")
                    if (open.isNotEmpty()) {
                        open.last().add(s.substring(from, at - 3))
                    }
                } else if (s.startsWith("<?", at)) {
                    at += 2
                    after("?>")
                } else if (s.startsWith("<!", at)) {
                    declaration()
                } else if (s.startsWith("</", at)) {
                    at += 2
                    val tag = word()
                    blanks()
                    expect('>')
                    val e = open.removeLastOrNull()
                    if (e == null || e.name != tag.substring(tag.indexOf(':') + 1)) {
                        throw bad("end of $tag")
                    }
                    if (open.isEmpty()) {
                        return e
                    }
                } else {
                    at++
                    val e = Element(word(), attributes())
                    if (open.isNotEmpty()) {
                        open.last().add(e)
                    }
                    if (at < s.length && s[at] == '/') {
                        at++
                        expect('>')
                        if (open.isEmpty()) {
                            return e
                        }
                    } else {
                        expect('>')
                        open.add(e)
                    }
                }
            }
        }

        private fun bad(what: String) = IOException("bad XML: $what at $at")

        private fun after(mark: String) {
            val i = s.indexOf(mark, at)
            if (i < 0) {
                throw bad("no $mark")
            }
            at = i + mark.length
        }

        /** It can hold others between brackets. */
        private fun declaration() {
            var deep = 0
            while (at < s.length) {
                val c = s[at++]
                if (c == '[') {
                    deep++
                } else if (c == ']') {
                    deep--
                } else if (c == '>' && deep <= 0) {
                    return
                }
            }
            throw bad("no end")
        }

        private fun blanks() {
            while (at < s.length && s[at] <= ' ') {
                at++
            }
        }

        private fun expect(c: Char) {
            if (at >= s.length || s[at] != c) {
                throw bad("no $c")
            }
            at++
        }

        private fun word(): String {
            val from = at
            while (at < s.length && s[at] > ' ' && s[at] !in "/>=<\"'") {
                at++
            }
            if (at == from) {
                throw bad("no name")
            }
            return s.substring(from, at)
        }

        private fun attributes(): Map<String, String> {
            var all: MutableMap<String, String>? = null
            while (true) {
                blanks()
                if (at >= s.length || s[at] == '>' || s[at] == '/') {
                    return all ?: emptyMap()
                }
                val name = word()
                blanks()
                expect('=')
                blanks()
                val quote = if (at < s.length) s[at] else ' '
                if (quote != '"' && quote != '\'') {
                    throw bad("no quote")
                }
                val from = ++at
                after(quote.toString())
                all = all ?: LinkedHashMap()
                all[name] = plain(from, at - 1)
            }
        }

        private fun plain(from: Int, to: Int): String {
            val t = s.substring(from, to)
            if (t.indexOf('&') < 0 && t.indexOf('\r') < 0) {
                return t
            }
            val out = StringBuilder(t.length)
            var i = 0
            while (i < t.length) {
                val c = t[i++]
                if (c == '\r') {
                    out.append('\n')
                    if (i < t.length && t[i] == '\n') {
                        i++
                    }
                    continue
                }
                val end = if (c == '&') t.indexOf(';', i) else -1
                val meant = if (end < 0 || end - i > 10) null else entity(t.substring(i, end))
                if (meant == null) {
                    out.append(c)
                } else {
                    out.append(meant)
                    i = end + 1
                }
            }
            return out.toString()
        }

        private fun entity(name: String): String? = when (name) {
            "amp" -> "&"
            "lt" -> "<"
            "gt" -> ">"
            "quot" -> "\""
            "apos" -> "'"
            else -> if (name.startsWith("#x")) letter(name.substring(2).toIntOrNull(16))
                else if (name.startsWith("#")) letter(name.substring(1).toIntOrNull()) else null
        }

        private fun letter(code: Int?): String? = when (code) {
            null -> null
            in 1..0xFFFF -> code.toChar().toString()
            in 0x10000..0x10FFFF -> charArrayOf((0xD7C0 + (code shr 10)).toChar(), (0xDC00 + (code and 0x3FF)).toChar()).concatToString()
            else -> null
        }
    }
}
