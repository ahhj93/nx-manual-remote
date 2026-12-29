package io.github.ahhj93.nxmanualremote

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Toast
import io.github.ahhj93.nxmanualremote.app.Link
import io.github.ahhj93.nxmanualremote.app.Network
import io.github.ahhj93.nxmanualremote.app.Option
import io.github.ahhj93.nxmanualremote.app.Panel
import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.cam.inThread
import io.github.ahhj93.nxmanualremote.screen.Colors
import io.github.ahhj93.nxmanualremote.screen.Words.tr

/** The first page: the camera, then the photos received. */
class Home : Activity(), Link.Watcher, Panel.Host {
    private val link = App.link
    private lateinit var panel: LinearLayout
    private lateinit var rows: Rows
    private var resumed = false
    private var byHand = false
    private var shown: Link.Step? = null
    private var photos = -1

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.addView(bar(), LinearLayout.LayoutParams(MATCH_PARENT, px(56)))

        panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.setPadding(px(16), px(16), px(16), px(16))
        panel.background = Ui.Tile(resources.displayMetrics.density, Colors.TILE, 0, Colors.TILE)
        val header = FrameLayout(this)
        header.setPadding(px(12), px(4), px(12), px(8))
        header.addView(panel)

        val footer = Ui.text(this, Panel.foot(Ui.version(this)), 12f, Colors.DIM, Ui.REGULAR)
        footer.gravity = Gravity.CENTER
        footer.setPadding(px(12), px(24), px(12), px(24))

        rows = Rows()
        rows.list.addHeaderView(header, null, false)
        rows.list.addFooterView(footer, null, false)
        rows.list.adapter = rows
        root.addView(rows.list, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        setContentView(root)
        link.watch(this, true)
        update()
    }

    private fun px(dp: Int): Int = Ui.px(this, dp.toFloat())

    private fun bar(): LinearLayout {
        val bar = LinearLayout(this)
        bar.setGravity(Gravity.CENTER_VERTICAL)
        bar.setPadding(px(16), 0, px(4), 0)
        bar.addView(Ui.text(this, Panel.APP, 21f, Colors.WHITE, Ui.BOLD), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        bar.addView(Ui.action(this, "Options") { options() })
        return bar
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        rows.load()
        if (byHand) {
            byHand = false
            link.connect()
        }
        update()
    }

    override fun onPause() {
        super.onPause()
        resumed = false
    }

    override fun onDestroy() {
        super.onDestroy()
        link.watch(this, false)
        rows.thumbs.close()
        if (isFinishing && link.step != Link.Step.READY) {
            link.quit()
        }
    }

    // --------------------------------------------------------------------- the camera

    override fun link() = update()

    private fun update() {
        val step = link.step
        if (step == Link.Step.READY && shown != step && resumed) {
            shown = step
            open()
        } else if (step != Link.Step.READY) {
            shown = step
        }
        if (photos != link.photos) {
            photos = link.photos
            rows.load()
        }
        val p = Panel.of(link, this)
        panel.removeAllViews()
        title(p.title, p.busy)
        if (p.body.isNotEmpty()) {
            val t = Ui.text(this, p.body, 15f, Colors.GREY, Typeface.DEFAULT)
            t.setPadding(0, px(6), 0, 0)
            panel.addView(t)
        }
        for (b in p.buttons) {
            val v = Ui.button(this, b.text, b.main)
            v.setOnClickListener { b.act() }
            val lp = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            lp.topMargin = px(if (panel.childCount < 3) 14 else 8)
            panel.addView(v, lp)
        }
    }

    private fun title(s: String, busy: Boolean) {
        val line = LinearLayout(this)
        line.setGravity(Gravity.CENTER_VERTICAL)
        if (busy) {
            val p = ProgressBar(this)
            p.indeterminateTintList = ColorStateList.valueOf(Colors.ORANGE)
            val lp = LinearLayout.LayoutParams(px(22), px(22))
            lp.rightMargin = px(12)
            line.addView(p, lp)
        }
        line.addView(Ui.text(this, s, 19f, Colors.WHITE, Ui.MEDIUM))
        panel.addView(line)
    }

    override fun open() = startActivity(Intent(this, if (link.camera != null) Finder::class.java else Transfer::class.java))

    override fun password(spot: Network.Spot?) {
        val field = EditText(this)
        field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        field.setSingleLine()
        spot?.let { link.password(it) }?.let { field.setText(it) }
        val box = FrameLayout(this)
        box.setPadding(px(20), px(8), px(20), 0)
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

    // -------------------------------------------------------------------- permissions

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
            settings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        } else {
            connect()
        }
    }

    override fun wifi() = settings(Intent(Settings.ACTION_WIFI_SETTINGS))

    override fun location() = settings(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))

    private fun settings(i: Intent) {
        byHand = start(i)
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
            JOURNAL -> journal()
            PLACE -> place(true)
        }
        rows.load()
    }

    // ------------------------------------------------------------------------ options

    private fun options() {
        val all = arrayOf(Option.REVIEW, Option.GRID, Option.VOLUME, Option.PLACE)
        AlertDialog.Builder(this).setTitle("Options")
            .setMultiChoiceItems(Array(all.size) { Option.name(all[it]) }, BooleanArray(all.size) { App.phone.on(all[it]) }) { dialog, which, checked ->
                App.phone.turn(all[which], checked)
                if (all[which] == Option.PLACE) {
                    if (checked && !App.locator.allowed()) {
                        dialog.dismiss() // the answer can be no
                    }
                    place(false)
                }
            }.setPositiveButton(tr("Fermer", "Close"), null)
            .setNeutralButton(tr("Partager le journal", "Share the journal")) { _, _ ->
                if (Store.needsPermission() && !has(Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
                    requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), JOURNAL)
                } else {
                    journal()
                }
            }.show()
    }

    /** The option was changed. asked: Android just asked for the permission. */
    private fun place(asked: Boolean) {
        if (App.phone.on(Option.PLACE) && !App.locator.allowed()) {
            if (!asked && Build.VERSION.SDK_INT >= 23) {
                // since Android 12 the second one alone is refused
                requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION), PLACE)
                return
            }
            App.phone.turn(Option.PLACE, false)
            toast(tr("Sans l'accès à la position précise, elle ne peut pas aller dans les photos.",
                "Without the permission for the precise location, it cannot be in the photos."))
        } else if (App.phone.on(Option.PLACE) && !App.locator.on()) {
            AlertDialog.Builder(this).setMessage(tr("La localisation du téléphone est éteinte.", "The location of the phone is off."))
                .setNegativeButton(tr("Fermer", "Close"), null)
                .setPositiveButton(tr("Activer", "Turn on")) { _, _ -> start(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }.show()
        }
        link.locate()
    }

    private fun journal() {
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

    private inner class Rows : DayGrid<Store.Item>(this@Home, { App.phone.square(it, Ui.px(this@Home, Phone.CELL)) }) {
        fun load() = App.phone.items { show(it) }

        override fun day(i: Store.Item): String = App.phone.day(i.time)

        override fun name(i: Store.Item): String = i.name

        override fun movie(i: Store.Item): Boolean = i.movie

        override fun touched(i: Store.Item) {
            if (i.movie) {
                start(Intent(Intent.ACTION_VIEW).setDataAndType(i.uri, "video/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            } else {
                startActivity(Intent(this@Home, Viewer::class.java).putExtra(Viewer.ID, i.id))
            }
        }

        override fun empty(): String = Panel.empty("")
    }

    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        rows.rebuild()
    }

    private companion object {
        const val CONNECT = 1
        const val JOURNAL = 3
        const val PLACE = 4
    }
}
