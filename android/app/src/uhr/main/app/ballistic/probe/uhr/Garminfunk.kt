package app.ballistic.probe.uhr

import android.content.Context
import com.garmin.android.connectiq.ConnectIQ
import com.garmin.android.connectiq.IQApp
import com.garmin.android.connectiq.IQDevice

/** Der Weg zur Uhr. Eine Schnittstelle, damit die Tests ohne Garmin auskommen. */
internal interface Funk {
    interface Hoerer {
        /** Garmin Connect ist da und antwortet (oder nicht mehr). */
        fun garmin(da: Boolean)
        fun uhr(name: String, verbunden: Boolean)
        /** antworte schickt etwas an die Uhr zurück, von der die Nachricht kam. */
        fun nachricht(inhalt: Any?, antworte: (Map<String, Any>) -> Unit)
        /** Für das Protokoll. fehler: Das soll der Nutzer sehen. */
        fun meldung(s: String, fehler: Boolean = false)
    }

    fun verbinde(hoerer: Hoerer)
    fun trenne()
}

/**
 * Spricht über die App Garmin Connect mit der Uhr-App, mit Garmins Paket aus Maven Central. Das Handy braucht dafür weder Internet noch
 * eine Bluetooth-Berechtigung: Den Funk macht Garmin Connect. Garmins Paket ruft auf dem Hauptfaden zurück oder auch nicht, darum kümmert
 * sich der [Uhrdienst].
 */
internal class Garminfunk(context: Context) : Funk {
    private val ctx = context.applicationContext
    private var ciq: ConnectIQ? = null

    override fun verbinde(hoerer: Funk.Hoerer) = versuche(hoerer, "Verbinden") {
        val c = ConnectIQ.getInstance(ctx, ConnectIQ.IQConnectType.WIRELESS)
        ciq = c
        c.initialize(ctx, false, object : ConnectIQ.ConnectIQListener { // false: Hinweise zeigt unser eigenes Fenster, auf Deutsch
            override fun onSdkReady() { hoerer.garmin(true); versuche(hoerer, "Uhr suchen") { suche(c, hoerer) } }
            override fun onSdkShutDown() = hoerer.garmin(false)
            override fun onInitializeError(e: ConnectIQ.IQSdkErrorStatus?) {
                hoerer.garmin(false)
                hoerer.meldung(when (e) {
                    ConnectIQ.IQSdkErrorStatus.GCM_NOT_INSTALLED -> "Die App Garmin Connect ist nicht auf diesem Handy"
                    ConnectIQ.IQSdkErrorStatus.GCM_UPGRADE_NEEDED -> "Garmin Connect ist zu alt, bitte im Play Store aktualisieren"
                    else -> "Garmin Connect antwortet nicht ($e). Einmal öffnen und neu verbinden"
                }, fehler = true)
            }
        })
    }

    private fun suche(c: ConnectIQ, hoerer: Funk.Hoerer) {
        val uhren = c.knownDevices.orEmpty()
        if (uhren.isEmpty()) hoerer.meldung("Garmin Connect kennt keine Uhr", fehler = true)
        for (u in uhren) {
            val app = IQApp(KENNUNG)
            c.registerForDeviceEvents(u) { _, stand -> hoerer.uhr(name(u), stand == IQDevice.IQDeviceStatus.CONNECTED) }
            hoerer.uhr(name(u), c.getDeviceStatus(u) == IQDevice.IQDeviceStatus.CONNECTED)
            c.registerForAppEvents(u, app) { _, _, inhalt, status ->
                if (status != ConnectIQ.IQMessageStatus.SUCCESS) hoerer.meldung("Nachricht kam kaputt an: $status")
                for (n in inhalt.orEmpty()) hoerer.nachricht(n) { antwort ->
                    versuche(hoerer, "Antworten") { c.sendMessage(u, app, antwort) { _, _, s -> if (s != ConnectIQ.IQMessageStatus.SUCCESS) hoerer.meldung("Antwort nicht zugestellt: $s") } }
                }
            }
            // Nur zur Auskunft: Bei selbst aufgespielten Apps ist nicht sicher, dass Garmin Connect sie kennt
            c.getApplicationInfo(KENNUNG, u, object : ConnectIQ.IQApplicationInfoListener {
                override fun onApplicationInfoReceived(a: IQApp?) = hoerer.meldung("Uhr-App auf ${name(u)}: ${a?.status}")
                override fun onApplicationNotInstalled(id: String?) = hoerer.meldung("Garmin Connect findet die Uhr-App auf ${name(u)} nicht. Kommen trotzdem Eingaben an, ist alles gut")
            })
        }
    }

    override fun trenne() {
        val c = ciq ?: return
        ciq = null
        runCatching { c.unregisterAllForEvents() }
        runCatching { c.shutdown(ctx) }
    }

    /** Garmins Paket wirft, wenn Garmin Connect gerade nicht läuft. Das darf die Kamera-App nie mitreißen. */
    private fun versuche(hoerer: Funk.Hoerer, was: String, tu: () -> Unit) {
        try { tu() } catch (e: Exception) { hoerer.meldung("$was ging nicht: ${e.javaClass.simpleName}${e.message?.let { " ($it)" }.orEmpty()}", fehler = true) }
    }

    private fun name(u: IQDevice) = u.friendlyName?.takeIf { it.isNotBlank() } ?: "Uhr"

    companion object { /** steht so in garmin/versuch/manifest.xml */ const val KENNUNG = "cf32e3a542dc4012886346df967c1b30" }
}
