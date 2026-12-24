package app.ballistic.probe

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView

/**
 * Kamera-Test für die Tennis-App: beantwortet die Go/No-Go-Fragen
 *  - Welche Bildraten gibt das Gerät einer Drittanbieter-App wirklich?
 *  - Funktioniert 1/1000 s Belichtung bei 60 fps?
 *  - Geht Analyse-Stream + Videoaufnahme gleichzeitig?
 *  - Wird das Handy nach 30 min zu heiß?
 *  - Wie schnell läuft die Ballerkennung auf Prozessor und KI-Chip? (ModelBench)
 */
class MainActivity : Activity() {

    private lateinit var out: TextView
    private lateinit var scroll: ScrollView
    private lateinit var cams: Spinner
    private var tester: FpsTest? = null
    private val bench by lazy { ModelBench(this) { log(it) } }
    private var busy = false
    @Volatile private var recording = false
    private var recordButton: Button? = null
    private var fortsetzen: Button? = null
    private val buttons = mutableListOf<Button>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val root = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(16, 16, 16, 16) }
        fun button(text: String, action: () -> Unit) = Button(this).apply {
            this.text = text
            isAllCaps = false
            setOnClickListener { action() }
            buttons += this
            left.addView(this, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        fun abschnitt(name: String) = left.addView(TextView(this).apply { text = name; setPadding(16, 32, 16, 8) })

        button("▶ Video auswerten") { pick(PICK_VIDEO, "video/*") }
        fortsetzen = button("") { Unterbrochen.alle(this).firstOrNull()?.let { oeffneVideo(it.uri, fortsetzen = true) } }
        button("Ausgewertete Videos ansehen") { zeigeAuswertungen() }
        button("Ballmodell laden (ZIP)") { pick(PICK_MODELS, "*/*") }
        button("KI-Test starten") {
            if (Modell.vorhanden(this)) background(needsCamera = false) { bench.run() }
            else log("Bitte zuerst „Ballmodell laden (ZIP)“ antippen und ${Modell.ZIP} auswählen.")
        }
        button("Bericht teilen") { share() }

        abschnitt("Aufnehmen")
        cams = Spinner(this)
        left.addView(cams)
        val evLabels = listOf("Belichtung: automatisch", "Belichtung: −1 EV", "Belichtung: −2 EV")
        val evSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, evLabels)
        }
        left.addView(evSpinner)
        recordButton = button("● 120-fps-Video aufnehmen") {
            if (recording) {
                tester().stopRecording.set(true)
            } else if (!busy) {
                val ev = -evSpinner.selectedItemPosition.toDouble()
                recording = true
                recordButton?.text = "■ Aufnahme stoppen"
                background {
                    try {
                        tester().record(selectedCamera(), ev)
                    } finally {
                        recording = false
                        runOnUiThread { recordButton?.text = "● 120-fps-Video aufnehmen" }
                    }
                }
            }
        }

        abschnitt("Kamera-Tests")
        button("Fähigkeiten auslesen") { background { log(CameraReport.build(this)) } }
        for (mode in FpsTest.Mode.entries) {
            button(mode.title) { background { tester().run(selectedCamera(), mode, 10) } }
        }
        button("Alle Tests nacheinander") {
            background {
                log(CameraReport.build(this))
                for (mode in FpsTest.Mode.entries) tester().run(selectedCamera(), mode, 10)
                log("\n✓ Fertig. Bitte \"Bericht teilen\" und den Text zurückschicken.")
            }
        }

        out = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setTextIsSelectable(true)
            setPadding(16, 16, 16, 16)
        }
        scroll = ScrollView(this).apply { addView(out) }
        root.addView(ScrollView(this).apply { addView(left) }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        root.addView(scroll, LinearLayout.LayoutParams(0, MATCH_PARENT, 2f))
        root.haltAbstand()
        setContentView(root)

        val version = packageManager.getPackageInfo(packageName, 0).versionName
        log("Ballistic Kamera-Test v$version. Tipp: draußen bei Tageslicht testen, Handy auf dem Stativ.\n")
        if (RECHTE.any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) requestPermissions(RECHTE, 1)
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) loadCameras()
    }

    override fun onStart() {
        super.onStart()
        zeigeFortsetzen()
    }

    private fun zeigeFortsetzen() {
        val u = Unterbrochen.alle(this).firstOrNull()
        fortsetzen?.visibility = if (u == null) View.GONE else View.VISIBLE
        fortsetzen?.text = "⏯ Auswertung fortsetzen (${u?.prozent} %)"
        // Eben erst abgebrochen: Der Stand wird noch geschrieben
        if (Arbeitsdienst.laufend?.abbruch?.get() == true) fortsetzen?.postDelayed(::zeigeFortsetzen, 500)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) loadCameras()
        else log("Ohne Kamera-Berechtigung geht nur „Video auswerten“.")
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) log("Ohne Mikrofon-Berechtigung wird ohne Ton aufgenommen.")
    }

    private var cameraIds: List<String> = emptyList()

    private fun loadCameras() {
        val list = CameraReport.backCameras(this)
        cameraIds = list.map { it.id }
        cams.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, list.map { it.label })
    }

    private fun selectedCamera(): String = cameraIds.getOrElse(cams.selectedItemPosition) { "0" }

    private fun tester(): FpsTest = tester ?: FpsTest(this) { log(it) }.also { tester = it }

    private fun pick(wofuer: Int, art: String) {
        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(art)
        startActivityForResult(pick, wofuer)
    }

    private fun zeigeAuswertungen() {
        val offen = Unterbrochen.alle(this)
        val alle = offen.map { "⏯ ${it.name} (bei ${it.prozent} % unterbrochen)" to it.uri } + Ergebnis.alle(this)
        if (alle.isEmpty()) return log("Noch kein Video ausgewertet.")
        AlertDialog.Builder(this).setTitle("Ausgewertete Videos")
            .setItems(alle.map { it.first }.toTypedArray()) { _, i -> oeffneVideo(alle[i].second, fortsetzen = i < offen.size) }.show()
    }

    private fun oeffneVideo(uri: Uri, fortsetzen: Boolean = false) = startActivity(
        Intent(this, VideoActivity::class.java).setData(uri).putExtra(VideoActivity.FORTSETZEN, fortsetzen).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode == PICK_MODELS && resultCode == RESULT_OK && uri != null) {
            background(needsCamera = false) {
                Modell.importiere(this, uri)
                log("✓ Ballmodell geladen.")
            }
        }
        if (requestCode == PICK_VIDEO && resultCode == RESULT_OK && uri != null) {
            // Zugriff behalten, damit sich das Video auch später noch ansehen lässt
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            oeffneVideo(uri)
        }
    }

    /** Lauter-Taste (auch die eines Bluetooth-Auslösers) beginnt während der Aufnahme einen neuen Teil. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_VOLUME_UP || !recording) return super.onKeyDown(keyCode, event)
        if (event.repeatCount == 0) {
            tester().trenne()
            log("  – neuer Teil –")
        }
        return true
    }

    private fun background(needsCamera: Boolean = true, block: () -> Unit) {
        if (busy) return
        if (needsCamera && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(RECHTE, 1)
            return
        }
        setBusy(true)
        if (getSystemService(PowerManager::class.java).isPowerSaveMode) {
            log("⚠ Der Energiesparmodus ist an. Er bremst das Handy: Für Aufnahmen und Messungen bitte ausschalten.")
        }
        Thread {
            try {
                block()
            } catch (t: Throwable) {
                log("Fehler: $t")
            } finally {
                runOnUiThread { setBusy(false) }
            }
        }.start()
    }

    private fun setBusy(b: Boolean) {
        busy = b
        buttons.forEach { it.isEnabled = !b || it.text == "Bericht teilen" || (it === recordButton && recording) }
    }

    private fun log(s: String) = runOnUiThread {
        out.append(s + "\n")
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun share() {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Ballistic Kamera-Test")
            putExtra(Intent.EXTRA_TEXT, out.text.toString())
        }
        startActivity(Intent.createChooser(send, "Bericht teilen"))
    }

    override fun onDestroy() {
        tester?.shutdown()
        super.onDestroy()
    }

    private companion object {
        val RECHTE = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        const val PICK_MODELS = 2
        const val PICK_VIDEO = 3
    }
}
