package io.github.ahhj93.nxmanualremote.screen

import kotlin.test.Test
import kotlin.test.assertTrue

class ViewfinderTest {
    private fun check(what: String, ok: Boolean) {
        println((if (ok) "ok    " else "FAIL  ") + what)
        assertTrue(ok, what)
    }

    @Test
    fun session() = Sitting("127.0.0.2", "127.0.0.1", ::check).session()

    @Test
    fun values() = labels(::check)
}
