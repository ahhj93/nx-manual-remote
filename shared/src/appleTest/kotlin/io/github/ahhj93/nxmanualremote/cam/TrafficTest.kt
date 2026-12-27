package io.github.ahhj93.nxmanualremote.cam

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TrafficTest {
    /** The numbers of the system are read at fixed places of its answer: this tells when they move. */
    @Test
    fun traffic() {
        val s = serve(0)
        inThread("server", true) {
            val c = s.accept()
            c.getOutputStream().write(ByteArray(123456), 0, 123456)
        }
        val c = connect("127.0.0.1", s.getLocalPort(), 2000, 3000)
        val b = ByteArray(4096)
        var n = 0
        while (n < 123456) {
            n += c.getInputStream().read(b, 0, b.size)
        }
        val t = c.traffic()!!
        println("      received ${t.received}, late ${t.late}")
        assertEquals(123456L, t.received)
        assertEquals(0L, t.late)
        c.close()
        s.close()
    }

    /** Any computer answers, and so does the fake camera, which is this one. */
    @Test
    fun echo() {
        val e = Echo("127.0.0.1")
        e.start()
        sleep(1500)
        println("      ${e.answers} answers in 1.5 s")
        assertTrue(e.answers in 40..80)
        e.close()
        sleep(100)
        val n = e.answers
        sleep(200)
        assertEquals(n, e.answers)
    }
}
