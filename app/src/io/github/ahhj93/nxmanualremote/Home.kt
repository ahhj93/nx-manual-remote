package io.github.ahhj93.nxmanualremote

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.SoundEffectConstants
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import io.github.ahhj93.nxmanualremote.app.Kept
import io.github.ahhj93.nxmanualremote.app.Link
import io.github.ahhj93.nxmanualremote.app.Network
import io.github.ahhj93.nxmanualremote.app.Option
import io.github.ahhj93.nxmanualremote.app.Pages
import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.cam.inThread
import io.github.ahhj93.nxmanualremote.page.Front
import io.github.ahhj93.nxmanualremote.screen.Colors
import io.github.ahhj93.nxmanualremote.screen.Words.tr

/** The only screen of the app: it shows the shared pages, and does for them what only Android can do. */
class Home : Activity(), Front.Host {
    private val link = App.link
    private lateinit var view: PageView
    private lateinit var front: Front
    /** The person went to the settings of the phone to connect. */
    private var byHand = false
    /** The viewfinder takes the whole screen. */
    private var whole = false
    private var placed: ((Front.Place) -> Unit)? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = FrameLayout(this)
        view = PageView(this)
        root.addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        front = Front(link, App.phone, this, LiveView(root))
        view.front = front
        setContentView(root)
    }

    override fun onStart() {
        super.onStart()
        front.show()
    }

    override fun onResume() {
        super.onResume()
        if (byHand) {
            byHand = false
            link.connect()
        }
    }

    override fun onStop() {
        super.onStop()
        front.hide()
    }

    override fun onDestroy() {
        super.onDestroy()
        front.close()
        if (isFinishing) {
            link.quit()
        }
    }

    // ---------------------------------------------------------------------- the screen

    override fun redraw() = view.changed()

    override fun now(): Long = SystemClock.elapsedRealtime()

    override fun later(ms: Int, block: () -> Unit) = App.phone.later(ms, block)

    override fun next(block: () -> Unit) = view.postOnAnimation(block)

    override fun turned(viewfinder: Boolean, black: Boolean) {
        whole = viewfinder
        flag(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON, link.step == Link.Step.READY)
        flag(WindowManager.LayoutParams.FLAG_FULLSCREEN, viewfinder)
        val around = if (black) Colors.BLACK else Colors.PAGE
        window.statusBarColor = around
        window.navigationBarColor = around
        requestedOrientation = if (viewfinder) ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        bars()
    }

    private fun flag(which: Int, on: Boolean) = if (on) window.addFlags(which) else window.clearFlags(which)

    /** Those of Android come back with each window over this one. */
    private fun bars() {
        window.decorView.systemUiVisibility = if (!whole) 0 else View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }

    override fun onWindowFocusChanged(focus: Boolean) {
        super.onWindowFocusChanged(focus)
        if (focus) {
            bars()
        }
    }

    override fun hasEnd(): Boolean = false

    override fun click() = view.playSoundEffect(SoundEffectConstants.CLICK)

    override fun tick(strong: Boolean) {
        view.performHapticFeedback(if (strong) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.VIRTUAL_KEY)
    }

    // ---------------------------------------------------------------------------- keys

    override fun onBackPressed() {
        if (!front.back()) {
            super.onBackPressed()
        }
    }

    private fun isRelease(key: Int): Boolean = front.scene() != null && (key == KeyEvent.KEYCODE_CAMERA ||
        (key == KeyEvent.KEYCODE_VOLUME_UP || key == KeyEvent.KEYCODE_VOLUME_DOWN) && App.phone.on(Option.VOLUME))

    override fun onKeyDown(key: Int, e: KeyEvent): Boolean {
        if (!isRelease(key)) {
            return super.onKeyDown(key, e)
        }
        if (e.repeatCount == 0) {
            front.scene()?.finder?.press()
        }
        return true
    }

    override fun onKeyUp(key: Int, e: KeyEvent): Boolean {
        if (!isRelease(key)) {
            return super.onKeyUp(key, e)
        }
        front.scene()?.finder?.letGo(!e.isCanceled)
        return true
    }

    // --------------------------------------------------------------------- the camera

    override fun password(spot: Network.Spot?) {
        val field = EditText(this)
        field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        field.setSingleLine()
        spot?.let { link.password(it) }?.let { field.setText(it) }
        val box = FrameLayout(this)
        val d = resources.displayMetrics.density
        box.setPadding((20 * d).toInt(), (8 * d).toInt(), (20 * d).toInt(), 0)
        box.addView(field)
        AlertDialog.Builder(this).setTitle(tr("Mot de passe affiché par l'appareil photo", "Password shown by the camera")).setView(box)
            .setPositiveButton(tr("Connecter", "Connect")) { _, _ ->
                val s = field.text.toString().trim()
                if (s.length < 8) {
                    toast(tr("Il faut au moins 8 caractères", "At least 8 characters are needed"))
                } else if (spot == null) {
                    link.ask(s)
                } else {
                    link.choose(spot, s)
                }
            }.setNegativeButton(tr("Annuler", "Cancel"), null).show()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun has(permission: String): Boolean = Build.VERSION.SDK_INT < 23 || checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    override fun connect() {
        val needed = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        if (Store.needsPermission() && needed.any { !has(it) }) {
            requestPermissions(needed, CONNECT)
        } else {
            link.connect()
        }
    }

    /** After a refusal, Android may not ask again: only its settings can change it. */
    override fun allow() {
        val needed = Manifest.permission.ACCESS_FINE_LOCATION
        if (Build.VERSION.SDK_INT >= 23 && !has(needed) && !shouldShowRequestPermissionRationale(needed)) {
            byHand = start(ofThisApp())
        } else {
            connect()
        }
    }

    private fun ofThisApp() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))

    override fun wifi() {
        byHand = start(Intent(Settings.ACTION_WIFI_SETTINGS))
    }

    override fun location() {
        byHand = start(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
    }

    private fun start(i: Intent): Boolean = try {
        startActivity(i)
        true
    } catch (e: RuntimeException) {
        Log.d("${i.action}: $e")
        false
    }

    override fun onRequestPermissionsResult(request: Int, permissions: Array<String>, results: IntArray) {
        when (request) {
            CONNECT -> link.connect() // even without: the phone may already be on the network of the camera
            JOURNAL -> sendJournal()
            PLACE -> place()
        }
        front.look()
    }

    // ------------------------------------------------------------------------ options

    override fun version(): String = App.version

    override fun options(): List<String> = listOf(Option.REVIEW, Option.GRID, Option.VOLUME, Option.PLACE)

    override fun advice(): String = ""

    override fun note(): Front.Note? = null

    override fun also(): String = ""

    override fun place(then: (Front.Place) -> Unit) {
        placed = then
        if (App.locator.allowed() || Build.VERSION.SDK_INT < 23) {
            place()
        } else {
            // since Android 12 the second one alone is refused
            requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION), PLACE)
        }
    }

    /** The person answered. */
    private fun place() {
        val allowed = App.locator.allowed()
        val trouble = if (!allowed) {
            Front.Note(tr("Sans l'accès à la position précise, elle ne peut pas aller dans les photos.",
                "Without the permission for the precise location, it cannot be in the photos."), tr("Ouvrir les réglages", "Open the settings")) { start(ofThisApp()) }
        } else if (!App.locator.on()) {
            Front.Note(tr("La localisation du téléphone est éteinte.", "The location of the phone is off."), tr("Activer", "Turn on")) {
                start(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }
        } else {
            null
        }
        placed?.invoke(Front.Place(allowed, trouble))
        placed = null
    }

    override fun shareJournal() {
        if (Store.needsPermission() && !has(Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), JOURNAL)
        } else {
            sendJournal()
        }
    }

    private fun sendJournal() {
        val c = applicationContext
        inThread("journal", false) {
            val uri = Journal.save(c)
            runOnUiThread {
                if (uri == null) {
                    toast(tr("Le journal n'a pas pu être écrit", "The journal could not be written"))
                } else {
                    toast(tr("Journal enregistré dans Téléchargements : ", "Journal saved in Downloads: ") + Journal.NAME)
                    start(Intent.createChooser(Journal.share(uri), tr("Partager le journal", "Share the journal")))
                }
            }
        }
    }

    // ------------------------------------------------------------------------- photos

    private fun address(i: Kept): Uri = (i as Store.Item).uri

    override fun share(photo: Kept) {
        val i = Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, address(photo)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        start(Intent.createChooser(i, tr("Partager la photo", "Share the photo")))
    }

    override fun delete(photo: Kept, then: (Boolean) -> Unit) {
        AlertDialog.Builder(this).setMessage(Pages.sure()).setPositiveButton(tr("Supprimer", "Delete")) { _, _ ->
            val gone = Store.delete(this, photo as Store.Item)
            if (!gone) {
                toast(tr("Android a refusé", "Android refused"))
            }
            then(gone)
        }.setNegativeButton(tr("Annuler", "Cancel"), null).show()
    }

    override fun play(movie: Kept) {
        start(Intent(Intent.ACTION_VIEW).setDataAndType(address(movie), "video/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    private companion object {
        const val CONNECT = 1
        const val JOURNAL = 3
        const val PLACE = 4
    }
}
