import io.github.ahhj93.nxmanualremote.app.Rehearsal
import kotlin.system.exitProcess

/** The app without its pages: see Rehearsal. Run by test.sh. */
fun main(a: Array<String>) {
    var failures = 0
    val r = Rehearsal(a[0], a[1], System.getenv("VERBOSE") != null) { what, ok ->
        println((if (ok) "ok    " else "FAIL  ") + what)
        failures += if (ok) 0 else 1
    }
    if ("--back" in a) r.leaves() else if ("--bursts" in a) r.gaps() else r.session()
    println(if (failures == 0) "all fine" else "$failures failures")
    exitProcess(if (failures == 0) 0 else 1)
}
