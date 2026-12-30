package io.github.ahhj93.nxmanualremote.page

import kotlin.test.Test
import kotlin.test.assertTrue

class PagesTest {
    @Test
    fun session() = Rehearsal("127.0.0.2", "127.0.0.1", true) { what, ok ->
        println((if (ok) "ok    " else "FAIL  ") + what)
        assertTrue(ok, what)
    }.session()
}
