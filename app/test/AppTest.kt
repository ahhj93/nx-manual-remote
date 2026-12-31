import io.github.ahhj93.nxmanualremote.page.Rehearsal
import io.github.ahhj93.nxmanualremote.screen.Sitting
import io.github.ahhj93.nxmanualremote.screen.labels
import kotlin.system.exitProcess

/** The app as a finger uses it: see Rehearsal, and Sitting for its viewfinder. Run by test.sh. */
fun main(a: Array<String>) {
    var failures = 0
    val check = { what: String, ok: Boolean ->
        println((if (ok) "ok    " else "FAIL  ") + what)
        failures += if (ok) 0 else 1
    }
    if (a[2] == "screen") {
        labels(check)
        val s = Sitting(a[0], a[1], check)
        if ("--model" in a) s.places() else s.session()
    } else {
        val r = Rehearsal(a[0], a[1], System.getenv("VERBOSE") != null, check)
        if ("--back" in a) r.leaves() else if ("--bursts" in a) r.gaps() else if ("--places" in a) r.places(a.last()) else r.session()
    }
    println(if (failures == 0) "all fine" else "$failures failures")
    exitProcess(if (failures == 0) 0 else 1)
}
