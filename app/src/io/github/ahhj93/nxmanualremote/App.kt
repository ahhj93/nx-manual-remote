package io.github.ahhj93.nxmanualremote

import android.app.Application
import android.content.res.Configuration
import io.github.ahhj93.nxmanualremote.app.Link
import io.github.ahhj93.nxmanualremote.app.Whereabouts
import io.github.ahhj93.nxmanualremote.screen.Words
import java.io.File
import java.util.Locale

/** What lasts as long as the app does: the phone and the connection with the camera. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        speak()
        val about = packageManager.getPackageInfo(packageName, 0)
        version = about.versionName
        build = about.versionCode
        Journal.open(this)
        val p = Phone(this)
        phone = p
        val w = Whereabouts(p, File(filesDir, "places").path)
        val l = Locator(this, w)
        w.source = l
        locator = l
        link = Link(p, w) { Wifi(this, it) }
    }

    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        speak()
    }

    private fun speak() {
        Words.french = Locale.getDefault().language == "fr"
    }

    internal companion object {
        var version = ""
            private set
        /** Tells apart two versions of the same name, made for a test. */
        var build = 0
            private set
        lateinit var phone: Phone
            private set
        lateinit var link: Link
            private set
        lateinit var locator: Locator
            private set
    }
}
