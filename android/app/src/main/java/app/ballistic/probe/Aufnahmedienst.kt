package app.ballistic.probe

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager

/**
 * Ohne ihn nimmt Android der App die Kamera weg, sobald der Bildschirm ausgeht. Er muss beginnen, solange die App zu sehen ist; danach darf sie
 * filmen und die Kamera auch neu öffnen. Er selbst tut nichts, die Aufnahme gehört der Seite „Aufnehmen“. Nur im Haupt-Thread benutzen.
 */
class Aufnahmedienst : Service() {
    enum class Stand(internal val titel: String, internal val text: String) {
        BEREIT("Bereit zum Aufnehmen", "Das Video lässt sich auch bei dunklem Bildschirm starten."),
        LAEUFT("Aufnahme läuft", "Auch bei ausgeschaltetem Bildschirm."),
    }

    private var wach: PowerManager.WakeLock? = null
    private var vorn = false
    private val genug = Runnable { stelle(this, null) }

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() { dienst = this }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (stand == null) stopSelf() else zeige()
        return START_NOT_STICKY
    }

    private fun zeige() {
        val s = stand ?: return
        val melder = getSystemService(NotificationManager::class.java)
        melder.createNotificationChannel(NotificationChannel(KANAL, "Aufnahme", NotificationManager.IMPORTANCE_LOW))
        val b = Notification.Builder(this, KANAL).setSmallIcon(R.drawable.sym_kamera).setContentTitle(s.titel).setContentText(s.text)
            .setOngoing(true).setOnlyAlertOnce(true).setLocalOnly(true)
        packageManager.getLaunchIntentForPackage(packageName)?.let { b.setContentIntent(PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE)) }
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        if (vorn) melder.notify(NR, b.build()) // noch einmal anmelden ginge nur, solange die App zu sehen ist
        else try {
            startForeground(NR, b.build(), art())
            vorn = true
        } catch (e: RuntimeException) { // inzwischen verdeckt: Dann geht die Aufnahme nur, solange die App offen ist
            android.util.Log.w("Ballistic", "Aufnahmedienst", e)
            return stelle(this, null)
        }
        // Der Bildschirm darf aus, der Prozessor nicht: Er schreibt das Video. Etwas länger, als eine Aufnahme dauern kann
        val w = wach ?: getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ballistic:aufnahme").apply { setReferenceCounted(false) }.also { wach = it }
        w.acquire(4 * 3600_000L)
        haupt.removeCallbacks(genug)
        if (s == Stand.BEREIT) haupt.postDelayed(genug, BEREIT_MS)
    }

    private fun art(): Int {
        if (Build.VERSION.SDK_INT < 30) return ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST
        val ton = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        return ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or if (ton) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
    }

    private fun beende() {
        haupt.removeCallbacks(genug)
        wach?.let { if (it.isHeld) it.release() }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        haupt.removeCallbacks(genug)
        wach?.let { if (it.isHeld) it.release() }
        if (dienst === this) dienst = null
    }

    companion object {
        private val haupt = Handler(Looper.getMainLooper())
        private const val KANAL = "aufnahme"
        private const val NR = 4
        /** So lange wartet er höchstens auf den Start, falls jemand das Handy vergisst. */
        private const val BEREIT_MS = 2 * 3600_000L
        private var dienst: Aufnahmedienst? = null

        /** null: Es gibt ihn nicht. */
        var stand: Stand? = null; private set

        fun stelle(ctx: Context, soll: Stand?) {
            if (soll == stand) return
            stand = soll
            val d = dienst
            if (soll == null) { dienst = null; d?.beende() } // ist er noch nicht da, hört er gleich beim Start wieder auf
            else if (d != null) d.zeige()
            else try {
                ctx.applicationContext.startService(Intent(ctx.applicationContext, Aufnahmedienst::class.java))
            } catch (e: IllegalStateException) { stand = null } // die App ist nicht zu sehen
        }
    }
}
