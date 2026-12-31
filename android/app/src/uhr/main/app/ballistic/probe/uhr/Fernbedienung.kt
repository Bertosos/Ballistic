package app.ballistic.probe.uhr

import android.app.Activity
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import app.ballistic.probe.FpsTest

// Dieselben Namen und Zahlen wie in garmin/versuch/source/Fernbedienung.mc, also nie umnummerieren.
/** Was die Uhr verlangen kann */
internal enum class Befehl(val nr: Int, val text: String) { START(1, "Video starten"), STOPP(2, "Video stoppen"), TEIL(3, "Neuer Teil"), BILD(4, "Kamerabild") }
/** Was mit der Aufnahme gerade ist */
internal enum class Video(val nr: Int) { AUS(0), OEFFNET(1), LAEUFT(2) }
/** Was aus einem Befehl wurde */
internal enum class Folge(val nr: Int, val text: String) {
    GUT(1, "gemacht"), ZU_SPAET(2, "kam zu spät an, nichts gemacht"), NICHT_OFFEN(3, "die App ist nicht auf dem Bildschirm"), BESCHAEFTIGT(4, "die Kamera ist gerade belegt"),
    KEINE_KAMERA(5, "die Kamera ist nicht erlaubt"), KEINE_MITTEILUNG(6, "Benachrichtigungen sind nicht erlaubt"), KEIN_VIDEO(7, "es läuft kein Video")
}
internal enum class Warnung(val nr: Int) { KEINE(0), HITZE(1), SPEICHER(2) }

/** Was die Seite „Aufnehmen“ der Uhr überlässt */
internal interface Kamerazugriff {
    val erlaubt: Boolean
    val laeuft: Boolean
    /** Darf die Kamera auch bei dunklem Bildschirm auf? Siehe [app.ballistic.probe.Aufnahmedienst] */
    val wach: Boolean
    /** auch durch etwas anderes, etwa einen Kamera-Test */
    val beschaeftigt: Boolean
    fun stand(): FpsTest.Stand?
    /** Wie ein Druck auf „Aufnahme starten“ oder „Aufnahme stoppen“ */
    fun schalte()
    fun trenne()
    /** Ein einzelnes Bild im Ausschnitt des Videos; fertig läuft auf dem Hauptfaden. */
    fun standbild(fertig: (Result<Bitmap>) -> Unit)
}

/**
 * Führt aus, was die Uhr zur Aufnahme verlangt, und sagt ihr bei jeder Antwort, wie es um die Aufnahme steht. Die Uhr fragt selbst nach,
 * das Handy schickt nie etwas von sich aus: Kreuzen sich Nachrichten, können manche Uhren danach nichts mehr empfangen.
 */
internal class Fernbedienung(private val ctx: Context, private val melde: (String) -> Unit) {
    var kamera: Kamerazugriff? = null; private set
    /** Android öffnet die Kamera nur für eine App, die auf dem Bildschirm ist oder dafür einen Dienst laufen hat. */
    private var vorn = false
    private var letzter = 0L
    private var folge = Folge.GUT

    /** Gilt, bis die Seite geschlossen wird. gestartet: wenn sie auf den Bildschirm kommt */
    fun nimm(a: Activity, k: Kamerazugriff, gestartet: () -> Unit) {
        kamera = k
        a.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            private fun tu(was: () -> Unit) { if (kamera === k) was() }
            override fun onActivityStarted(a: Activity) = tu { vorn = true; gestartet() }
            override fun onActivityStopped(a: Activity) = tu { vorn = false }
            override fun onActivityDestroyed(a: Activity) = tu { kamera = null }
            override fun onActivityCreated(a: Activity, s: Bundle?) = Unit
            override fun onActivityResumed(a: Activity) = Unit
            override fun onActivityPaused(a: Activity) = Unit
            override fun onActivitySaveInstanceState(a: Activity, s: Bundle) = Unit
        })
    }

    /** m: eine Nachricht der Uhr. Was davon in die Antwort gehört, alles als kleine Zahlen. */
    fun antworte(m: Map<*, *>, jetzt: Long): Map<String, Any> = buildMap {
        val b = (m["b"] as? List<*>)?.map { (it as? Number)?.toLong() ?: 0 }?.takeIf { it.size == 3 }
        var art: Befehl? = null
        if (b != null) {
            val (nr, a, zeit) = b
            art = Befehl.entries.firstOrNull { it.nr.toLong() == a }
            // Die Uhr wiederholt einen Befehl, bis die Antwort da ist. Ausgeführt wird er einmal, und nur, solange er frisch ist: Sonst ginge
            // die Aufnahme los, wenn eine liegen gebliebene Nachricht irgendwann doch noch ankommt
            val neu = nr > letzter
            if (neu) {
                letzter = nr
                folge = if (jetzt - 1000 * zeit !in -FRISCH_MS..FRISCH_MS) Folge.ZU_SPAET else if (art == null) Folge.BESCHAEFTIGT else fuehreAus(art)
                melde("${art?.text ?: "Unbekannter Befehl $a"}: ${folge.text}")
            }
            put("b", nr.toInt())
            put("r", (if (nr == letzter) folge else Folge.ZU_SPAET).nr)
            if (!neu) art = null
        }
        val s = kamera?.takeIf { it.laeuft }?.stand()
        val video = when {
            kamera?.laeuft == true -> if (s != null && s.teil > 0) Video.LAEUFT else Video.OEFFNET // läuft erst, wenn eine Datei wächst
            art == Befehl.START && folge == Folge.GUT -> Video.OEFFNET
            else -> Video.AUS
        }
        put("a", video.nr)
        put("t", s?.teil ?: 0)
        put("w", (if (s == null) Warnung.KEINE else if (s.heiss) Warnung.HITZE else if (s.freiGb < KNAPP_GB) Warnung.SPEICHER else Warnung.KEINE).nr)
    }

    private fun fuehreAus(b: Befehl): Folge {
        val k = kamera
        if (k != null && k.laeuft) when (b) {
            Befehl.START -> return Folge.GUT
            Befehl.STOPP -> { k.schalte(); return Folge.GUT }
            Befehl.TEIL -> { k.trenne(); return Folge.GUT }
            Befehl.BILD -> return Folge.BESCHAEFTIGT
        }
        return when {
            b == Befehl.STOPP -> Folge.GUT
            b == Befehl.TEIL -> Folge.KEIN_VIDEO
            k == null || !vorn && !k.wach -> Folge.NICHT_OFFEN
            !k.erlaubt -> Folge.KEINE_KAMERA
            k.beschaeftigt -> Folge.BESCHAEFTIGT
            b == Befehl.START -> { k.schalte(); Folge.GUT }
            !Bildpost.darf(ctx) -> Folge.KEINE_MITTEILUNG
            else -> {
                k.standbild { r ->
                    r.fold({ Bildpost.schicke(ctx, it) }, { Bildpost.schicke(ctx, null) })
                    melde(r.fold({ "Kamerabild als Benachrichtigung geschickt" }, { "Kamerabild ging nicht: ${it.message ?: it}" }))
                }
                Folge.GUT
            }
        }
    }

    private companion object {
        /** Kürzer, als die Uhr auf Antwort wartet (VERFALL_MS): Meldet sie „Keine Antwort“, geht auch später nichts mehr los. */
        const val FRISCH_MS = 12_000L
        /** Ab hier warnt auch die Seite „Aufnehmen“. */
        const val KNAPP_GB = 5
    }
}
