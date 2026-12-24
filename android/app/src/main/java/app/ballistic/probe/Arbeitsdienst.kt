package app.ballistic.probe

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicBoolean

/** Eine lange Arbeit an einem Video. Alles außer [melde] und [abbruch] nur im Haupt-Thread benutzen. */
class Auftrag internal constructor(val uri: Uri, val art: Art, val name: String, internal val tu: (Auftrag) -> Any) {
    enum class Art(val laeuft: String, val fertig: String, val fehler: String) {
        AUSWERTEN("Video wird ausgewertet", "Auswertung fertig", "Auswertung hat nicht geklappt"),
        SPEICHERN("Video wird gespeichert", "Video gespeichert", "Speichern hat nicht geklappt"),
    }

    val abbruch = AtomicBoolean(false)
    @Volatile var stand = ""; private set
    @Volatile var prozent = 0; private set
    var ergebnis: Result<Any>? = null; internal set

    /** Wird bei jeder Änderung gerufen, zuletzt mit [ergebnis]. */
    var beiAenderung: (() -> Unit)? = null

    /** Sieht gerade jemand zu? Sonst meldet am Ende eine Benachrichtigung, dass es fertig ist. */
    var sichtbar = true
        set(an) {
            val jetzt = SystemClock.elapsedRealtime()
            if (an && !field) verdecktMs += jetzt - verdecktSeit
            if (!an && field) verdecktSeit = jetzt
            field = an
        }
    @Volatile private var verdecktMs = 0L
    @Volatile private var verdecktSeit = 0L

    /** So lange lief die Arbeit bisher, ohne dass die App zu sehen war. */
    val hintergrundS get() = (verdecktMs + if (sichtbar) 0 else SystemClock.elapsedRealtime() - verdecktSeit) / 1000

    fun melde(stand: String, prozent: Int) {
        this.stand = stand
        this.prozent = prozent
        Arbeitsdienst.haupt.post { if (ergebnis == null) beiAenderung?.invoke() }
    }
}

/**
 * Hält die App am Laufen, solange ein [Auftrag] arbeitet: auch bei ausgeschaltetem Bildschirm oder wenn eine andere App vorn ist.
 * Höchstens ein Auftrag zugleich, denn KI-Chip und Video-Decoder gibt es nur einmal.
 */
class Arbeitsdienst : Service() {
    private var wach: PowerManager.WakeLock? = null
    private var auftrag: Auftrag? = null
    private val zeigeStand = object : Runnable {
        override fun run() {
            val a = auftrag ?: return
            melder(this@Arbeitsdienst).notify(LAEUFT, meldung(a))
            haupt.postDelayed(this, 1000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val a = laufend
        val art = if (Build.VERSION.SDK_INT >= 35) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        startForeground(LAEUFT, meldung(a), art) // immer, sonst beendet Android die App
        if (a == null) { stopSelf(); return START_NOT_STICKY }
        if (auftrag === a) return START_NOT_STICKY
        auftrag = a
        wach = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ballistic:arbeit").apply { acquire(HOECHSTENS_MS) }
        haupt.postDelayed(zeigeStand, 1000)
        Thread {
            val r = runCatching { a.tu(a) }
            haupt.post { beende(a, r) }
        }.start()
        return START_NOT_STICKY
    }

    private fun beende(a: Auftrag, r: Result<Any>) {
        a.ergebnis = r
        auftrag = null
        laufend = null
        haupt.removeCallbacks(zeigeStand)
        wach?.let { if (it.isHeld) it.release() }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        if (!a.sichtbar && !a.abbruch.get()) melder(this).notify(FERTIG, meldung(a))
        a.beiAenderung?.invoke()
    }

    /** Android erlaubt sechs Stunden am Tag. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        auftrag?.abbruch?.set(true)
        stopSelf()
    }

    private fun meldung(a: Auftrag?): Notification {
        melder(this).createNotificationChannel(NotificationChannel(KANAL, "Auswerten und Speichern", NotificationManager.IMPORTANCE_LOW))
        val b = Notification.Builder(this, KANAL).setSmallIcon(android.R.drawable.ic_media_play)
        // Sonst hält Android die Meldung bis zu 10 Sekunden zurück
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        if (a == null) return b.build()
        val r = a.ergebnis
        b.setContentTitle(if (r == null) a.art.laeuft else if (r.isSuccess) a.art.fertig else a.art.fehler).setContentText(a.name)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, VideoActivity::class.java).setData(a.uri)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_GRANT_READ_URI_PERMISSION),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        return if (r == null) b.setOngoing(true).setOnlyAlertOnce(true).setProgress(100, a.prozent, a.prozent == 0).build() else b.setAutoCancel(true).build()
    }

    companion object {
        internal val haupt = Handler(Looper.getMainLooper())
        private const val KANAL = "arbeit"
        private const val LAEUFT = 1
        internal const val FERTIG = 2
        private const val HOECHSTENS_MS = 6 * 3600_000L

        var laufend: Auftrag? = null; private set

        private fun melder(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)

        /** null, wenn schon etwas läuft. tu läuft in einem eigenen Thread und darf keine Activity festhalten. */
        fun starte(ctx: Context, uri: Uri, art: Auftrag.Art, name: String, tu: (Auftrag) -> Any): Auftrag? {
            if (laufend != null) return null
            val a = Auftrag(uri, art, name, tu)
            laufend = a
            try {
                ctx.applicationContext.startForegroundService(Intent(ctx.applicationContext, Arbeitsdienst::class.java))
            } catch (t: Throwable) {
                laufend = null
                throw t
            }
            return a
        }

        fun fertigGesehen(ctx: Context) = melder(ctx).cancel(FERTIG)
    }
}
