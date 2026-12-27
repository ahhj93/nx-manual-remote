@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package io.github.ahhj93.nxmanualremote

import androidx.compose.ui.window.ComposeUIViewController
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectBase.OverrideInit
import kotlinx.cinterop.autoreleasepool
import platform.Foundation.NSStringFromClass
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDelegateProtocol
import platform.UIKit.UIApplicationDelegateProtocolMeta
import platform.UIKit.UIApplicationMain
import platform.UIKit.UIResponder
import platform.UIKit.UIResponderMeta
import platform.UIKit.UIScreen
import platform.UIKit.UIWindow

fun main() {
    autoreleasepool {
        UIApplicationMain(0, null, null, NSStringFromClass(AppDelegate))
    }
}

class AppDelegate @OverrideInit constructor() : UIResponder(), UIApplicationDelegateProtocol {
    companion object : UIResponderMeta(), UIApplicationDelegateProtocolMeta

    private var shown: UIWindow? = null
    private val link = Link()

    override fun window(): UIWindow? = shown

    override fun setWindow(window: UIWindow?) {
        shown = window
    }

    override fun application(application: UIApplication, didFinishLaunchingWithOptions: Map<Any?, *>?): Boolean {
        Phone.speak()
        Phone.openJournal()
        val w = UIWindow(frame = UIScreen.mainScreen.bounds)
        w.rootViewController = ComposeUIViewController { App(link) }
        w.makeKeyAndVisible()
        shown = w
        Store.refresh()
        Trial.start(link)
        return true
    }

    override fun applicationDidEnterBackground(application: UIApplication) = link.hidden()

    override fun applicationWillEnterForeground(application: UIApplication) = link.shown()

    override fun applicationWillTerminate(application: UIApplication) = link.quit("")
}
