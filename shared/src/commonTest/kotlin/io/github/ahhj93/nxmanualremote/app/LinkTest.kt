package io.github.ahhj93.nxmanualremote.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LinkTest {
    private fun check(what: String, ok: Boolean) {
        println((if (ok) "ok    " else "FAIL  ") + what)
        assertTrue(ok, what)
    }

    @Test
    fun session() = Rehearsal("127.0.0.2", "127.0.0.1", true, ::check).session()

    @Test
    fun names() {
        check("a camera", Network.isCamera("AP_SSC_NX3000_0-AB:CD:EF") && Network.isCamera("NX1000_1234") && !Network.isCamera("Home"))
        assertEquals("NX3000", Network.Spot("AP_SSC_NX3000_0-AB:CD:EF", false).name())
        assertEquals("NX1000", Network.Spot("NX1000_1234", false).name())
    }

    @Test
    fun lines() {
        val days = listOf("a1", "a2", "a3", "a4", "b1", "1")
        val all = Line.all(days, 3) { it.dropLast(1) }
        assertEquals("[a, [a1, a2, a3], [a4], b, [b1], , [1]]", all.map { it.title ?: it.photos.toString() }.toString())
    }
}
