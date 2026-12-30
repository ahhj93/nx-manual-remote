@file:OptIn(ExperimentalForeignApi::class)

package io.github.ahhj93.nxmanualremote

import androidx.compose.ui.graphics.toComposeImageBitmap
import io.github.ahhj93.nxmanualremote.app.Device
import io.github.ahhj93.nxmanualremote.app.Kept
import io.github.ahhj93.nxmanualremote.app.Option
import io.github.ahhj93.nxmanualremote.cam.Copier
import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.cam.Monitor
import io.github.ahhj93.nxmanualremote.cam.Photo
import io.github.ahhj93.nxmanualremote.cam.text
import io.github.ahhj93.nxmanualremote.screen.Picture
import io.github.ahhj93.nxmanualremote.screen.Words
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.allocPointerTo
import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import org.jetbrains.skia.Image
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterLongStyle
import platform.Foundation.NSDateFormatterNoStyle
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSLocale
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSSearchPathDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSURL
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSUserDomainMask
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.preferredLanguages
import platform.Foundation.timeIntervalSince1970
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIDevice
import platform.UIKit.UIViewController
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_after
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_time
import platform.darwin.freeifaddrs
import platform.darwin.getifaddrs
import platform.darwin.ifaddrs
import platform.posix.AF_INET
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fputs
import platform.posix.rename
import platform.posix.sockaddr_in

/** What the app asks from the iPhone. */
internal object Phone : Device {
    /** Before the first text. */
    fun speak() {
        Words.french = (NSLocale.preferredLanguages.firstOrNull() as? String)?.startsWith("fr") == true
    }

    /** Only for the tests in the simulator: see ios/simulator.sh. */
    fun given(name: String): String? = NSProcessInfo.processInfo.environment[name] as? String

    /** Its address on the Wi-Fi, null without one. */
    fun address(): String? = given("NXMR_PHONE") ?: memScoped {
        val first = allocPointerTo<ifaddrs>()
        if (getifaddrs(first.ptr) != 0) {
            return@memScoped null
        }
        var found: String? = null
        var i = first.value
        while (i != null && found == null) {
            val a = i.pointed.ifa_addr
            if (a != null && a.pointed.sa_family.toInt() == AF_INET && i.pointed.ifa_name?.toKString() == "en0") {
                found = text(a.reinterpret<sockaddr_in>().pointed.sin_addr.s_addr)
            }
            i = i.pointed.ifa_next
        }
        freeifaddrs(first.value)
        found
    }

    /** The camera makes the network, and takes its first address: 192.168.107.1 for an NX3000. */
    fun camera(phone: String): String = given("NXMR_CAMERA") ?: (phone.substringBeforeLast('.') + ".1")

    // ----------------------------------------------------------------------- options

    override fun on(option: String): Boolean = NSUserDefaults.standardUserDefaults.let { if (it.objectForKey(option) == null) Option.first(option) else it.boolForKey(option) }

    override fun turn(option: String, on: Boolean) = NSUserDefaults.standardUserDefaults.setBool(on, option)

    override fun number(option: String): Int = NSUserDefaults.standardUserDefaults.integerForKey(option).toInt()

    override fun number(option: String, value: Int) = NSUserDefaults.standardUserDefaults.setInteger(value.toLong(), option)

    override fun text(option: String): String? = NSUserDefaults.standardUserDefaults.stringForKey(option)

    override fun text(option: String, value: String) = NSUserDefaults.standardUserDefaults.setObject(value, option)

    // ------------------------------------------------------------------------ photos

    override fun files(then: (List<Kept>) -> Unit) = Store.refresh { then(Store.items) }

    override fun thumb(photo: Kept, then: (Picture?) -> Unit) = large(photo, BESIDE, then)

    override fun square(photo: Kept, side: Int): Picture? = Store.small(photo as Store.Item, side)?.let { Bitmap(it) }

    override fun large(photo: Kept, then: (Picture?) -> Unit) = large(photo, SIDE, then)

    private fun large(photo: Kept, side: Int, then: (Picture?) -> Unit) = Store.large(photo as Store.Item, side) { b -> then(b?.let { Bitmap(it) }) }

    /** Photos asks whether the app may add some. */
    override fun expects() = Store.prepare()

    override fun where(): String = Store.where()

    override fun create(name: String, type: String): Copier.File = Store.create(name, type)

    /** The screen stays on as long as there is a camera. */
    override fun busy(on: Boolean) {
    }

    override fun picture(photo: Photo, coming: Boolean): Picture? = autoreleasepool {
        image(photo.data)?.let { if (coming) it.turned(photo.rotation) else it }?.bitmap(REVIEW_SIDE, false)?.let { Bitmap(it) }
    }

    override fun picture(jpeg: ByteArray): Picture? = Bitmap(Image.makeFromEncoded(jpeg).toComposeImageBitmap())

    override fun small(p: Picture): Picture = p

    override fun wantsSmall(): Boolean = true

    // ------------------------------------------------------------------------- camera

    /** The options tell more. */
    override fun advice(): String = tr("Image saccadée ? Coupe AirDrop et le Bluetooth", "Choppy image? Turn off AirDrop and Bluetooth")

    override fun linked(on: Boolean) {
        UIApplication.sharedApplication.idleTimerDisabled = on
    }

    /** A file that comes with the app. */
    fun file(name: String, type: String): ByteArray? {
        val data = NSBundle.mainBundle.pathForResource(name, type)?.let { NSData.dataWithContentsOfFile(it) } ?: return null
        return data.bytes?.readBytes(data.length.toInt())
    }

    /** Of the app, which the Files app shows. */
    fun documents(): String = folder(NSDocumentDirectory)

    fun folder(which: NSSearchPathDirectory): String = NSSearchPathForDirectoriesInDomains(which, NSUserDomainMask, true).first() as String

    private val days = NSDateFormatter().apply {
        dateStyle = NSDateFormatterLongStyle
        timeStyle = NSDateFormatterNoStyle
    }
    private val iso = NSDateFormatter().apply {
        locale = NSLocale("en_US_POSIX")
        dateFormat = "yyyy-MM-dd"
    }
    private val names = HashMap<String, String>()

    override fun day(ms: Long): String = days.stringFromDate(NSDate.dateWithTimeIntervalSince1970(ms / 1000.0))

    override fun day(date: String): String = names.getOrPut(date.take(10)) { iso.dateFromString(date.take(10))?.let { days.stringFromDate(it) } ?: "" }

    /** Over what is on the screen. */
    fun present(what: UIViewController) {
        UIApplication.sharedApplication.keyWindow?.rootViewController?.presentViewController(what, true, null)
    }

    /** Those of this app, in Settings. */
    fun settings() {
        NSURL.URLWithString(UIApplicationOpenSettingsURLString)?.let { UIApplication.sharedApplication.openURL(it, emptyMap<Any?, Any>(), null) }
    }

    override fun onMain(block: () -> Unit) = dispatch_async(dispatch_get_main_queue(), block)

    override fun later(ms: Int, block: () -> Unit) = dispatch_after(dispatch_time(DISPATCH_TIME_NOW, ms * 1000000L), dispatch_get_main_queue(), block)

    override fun date(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()

    /** The other clocks of the system stop while the iPhone sleeps. */
    override fun now(): Long = date()

    // ----------------------------------------------------------------------- journal

    private const val MAX = 2000000

    /** Enough for a photo as wide as the screen, and to look closer. And for the one beside the release button. */
    private const val REVIEW_SIDE = 2400
    private const val BESIDE = 300

    /** Enough to judge the focus of a photo of the phone. */
    private const val SIDE = 3000
    private val lock = Monitor()
    private val clock = NSDateFormatter().apply { dateFormat = "HH:mm:ss.SSS " }
    private var path = ""
    private var size = 0

    fun journals(): List<NSURL> = listOf("", "-before").map { "${documents()}/nx-manual-remote-journal$it.txt" }
        .filter { NSFileManager.defaultManager.fileExistsAtPath(it) }.map { NSURL.fileURLWithPath(it) }

    /** In the folder of the app, which the Files app shows. */
    fun openJournal() {
        val folder = documents()
        path = "$folder/nx-manual-remote-journal.txt"
        rename(path, "$folder/nx-manual-remote-journal-before.txt")
        Log.to(object : Log.Sink {
            override fun write(line: String) = Phone.write(line)
        })
        Log.d("NX Manual Remote for iPhone $VERSION, iOS ${UIDevice.currentDevice.systemVersion}, ${UIDevice.currentDevice.model}")
    }

    private fun write(line: String) = lock.hold {
        val s = clock.stringFromDate(NSDate()) + line + "\n"
        if (given("NXMR_TRY") != null) {
            print(s)
        }
        val f = if (path.isEmpty() || size > MAX) null else fopen(path, "ab")
        if (f != null) {
            size += s.length
            fputs(s, f)
            fclose(f)
        }
        Unit
    }
}

/** Set by ios/bundle.sh: the version of the Android app, then which test version this is. */
internal val VERSION: String = NSBundle.mainBundle.let {
    "${it.objectForInfoDictionaryKey("CFBundleShortVersionString") ?: "?"} (${it.objectForInfoDictionaryKey("NXMRCommit") ?: "?"})"
}
