package app.ballistic.probe

import android.annotation.SuppressLint
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.text.InputFilter
import android.text.InputType
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import app.ballistic.probe.Bausteine.px
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Was ganz am Anfang des Kurzvideos und der Match-Highlights steht: wer gegen wen, wann und wo. Was leer ist, fehlt. */
data class Vorspann(val a: String, val b: String, val datum: String, val ort: String) {
    val spieler get() = if (a.isEmpty()) "" else "$a gegen $b"
    val zeile get() = listOf(spieler, datum, ort).filter { it.isNotEmpty() }.joinToString(" · ")

    companion object {
        /** Am Tag der Aufnahme; steht er im Dateinamen, gilt der: Ein bearbeitetes Video trägt in sich nur den Tag der Bearbeitung. */
        fun datum(ctx: Context, uri: Uri, name: String): String = (ausName(name) ?: runCatching {
            val r = MediaMetadataRetriever()
            try { Videoquelle.setze(r, ctx, uri); r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)?.let { ausVideo(it) } } finally { r.release() }
        }.getOrNull())?.format(DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMANY)).orEmpty()

        private val JAHR_ZUERST = Regex("(?<!\\d)(20\\d\\d)([-_. ]?)(\\d\\d)\\2(\\d\\d)(?!\\d)")
        private val JAHR_ZULETZT = Regex("(?<!\\d)(\\d\\d)([-_. ])(\\d\\d)\\2(20\\d\\d)(?!\\d)")

        /** „VN20261227_161513“, „Match 2026-12-22“ oder „22.12.2026“; „05-06-2026“ kann beides heißen und gilt deshalb nicht. */
        internal fun ausName(name: String): LocalDate? {
            fun tag(j: String, m: String, t: String) = runCatching { LocalDate.of(j.toInt(), m.toInt(), t.toInt()) }.getOrNull()
            JAHR_ZUERST.findAll(name).firstNotNullOfOrNull { it.groupValues.let { (_, j, _, m, t) -> tag(j, m, t) } }?.let { return it }
            return JAHR_ZULETZT.findAll(name).firstNotNullOfOrNull { it.groupValues.let { (_, x, trenner, y, j) -> if (trenner == ".") tag(j, y, x) else listOfNotNull(tag(j, y, x), tag(j, x, y)).distinct().singleOrNull() } }
        }

        /** „20261222T171500.000Z“ in Weltzeit; ohne Angabe steht dort oft 1904 oder 1970. */
        internal fun ausVideo(s: String, zone: ZoneId = ZoneId.systemDefault()): LocalDate? = runCatching {
            val t: Instant = LocalDateTime.parse(s.take(15), DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")).toInstant(ZoneOffset.UTC)
            t.atZone(zone).toLocalDate().takeIf { it.year >= 2000 }
        }.getOrNull()

        private const val LAENGE = 40 // Zeichen; längere Namen und Orte würden im Bild zu klein

        /** Fragt danach, vorbelegt mit jetzt. */
        @SuppressLint("SetTextI18n")
        fun frage(ctx: Context, jetzt: Vorspann, weiter: String, abgebrochen: () -> Unit = {}, fertig: (Vorspann) -> Unit) {
            fun feld(was: String, s: String, letztes: Boolean = false, name: Boolean = false) = Spielerfrage.eingabe(ctx, was, s, letztes).apply {
                filters = arrayOf(InputFilter.LengthFilter(LAENGE))
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS or if (name) InputType.TYPE_TEXT_VARIATION_PERSON_NAME else 0
                textSize = 19f
            }
            val a = feld("Spieler 1", jetzt.a, name = true); val b = feld("Spieler 2", jetzt.b, name = true)
            val datum = feld("Datum", jetzt.datum); val ort = feld("Ort", jetzt.ort, letztes = true)
            // Neben der Tastatur ist wenig Platz: je zwei Felder nebeneinander, die Knöpfe oben
            val blatt = Blatt(ctx, "Vorspann", breit = null)
            fun reihe(x: EditText, y: EditText) = blatt.inhalt.addView(LinearLayout(ctx).apply {
                addView(x, LinearLayout.LayoutParams(0, ctx.px(48), 1f).apply { marginEnd = ctx.px(12) })
                addView(y, LinearLayout.LayoutParams(0, ctx.px(48), 1f))
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.px(8) })
            reihe(a, b); reihe(datum, ort)
            blatt.hinweis("Steht ganz am Anfang des Videos. Was leer ist, fehlt. Die Namen gelten nur hier, Spielstand und Statistik behalten ihre.")
            var ja = false
            blatt.setOnDismissListener { if (!ja) abgebrochen() }
            blatt.antwort("Abbrechen").antwort(weiter, haupt = true, schliesst = false) {
                fun EditText.wert() = text.toString().trim()
                val neu = Vorspann(a.wert(), b.wert(), datum.wert(), ort.wert())
                when {
                    neu.a.isEmpty() != neu.b.isEmpty() -> Toast.makeText(ctx, "Bitte beide Namen eingeben oder keinen.", Toast.LENGTH_SHORT).show()
                    neu.zeile.isEmpty() -> Toast.makeText(ctx, "Bitte etwas eingeben.", Toast.LENGTH_SHORT).show()
                    else -> { ja = true; blatt.dismiss(); fertig(neu) }
                }
            }.show()
        }
    }
}
