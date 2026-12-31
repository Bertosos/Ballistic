package app.ballistic.probe.uhr

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import app.ballistic.probe.Videoquelle
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Um welche Uhrzeit ein Video begann [ms seit 1970]. Dazu gibt es mehrere Hinweise, und nicht jeder stimmt; was passt, zeigt der Abgleich. */
internal object Videobeginn {
    private val ZEIT = Regex("(?<!\\d)(20\\d{6})[_-]?(\\d{6})(?!\\d)(?:_(\\d{3})(?!\\d))?")
    private const val EIGENES = "ballistic_"

    /** Die Kamera-Apps nennen im Namen den Beginn, unsere aber den der ganzen Aufnahme: Er gilt nur für den ersten Teil. */
    internal fun ausName(name: String, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val (tag, zeit, teil) = ZEIT.find(name)?.destructured ?: return null
        if (name.startsWith(EIGENES) && teil.isNotEmpty() && teil.toInt() != 1) return null
        return runCatching { LocalDateTime.parse(tag + zeit, DateTimeFormatter.ofPattern("yyyyMMddHHmmss")).atZone(zone).toInstant().toEpochMilli() }.getOrNull()
    }

    /** „20261230T161500.000Z“ in Weltzeit; ohne Angabe steht dort oft 1904 oder 1970. */
    internal fun ausVideo(s: String): Long? = runCatching {
        LocalDateTime.parse(s.take(15), DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")).takeIf { it.year >= 2000 }?.toInstant(ZoneOffset.UTC)?.toEpochMilli()
    }.getOrNull()

    /** name: Dateiname. dauer [s]. */
    fun aus(ctx: Context, uri: Uri, name: String, dauer: Double): List<Long> {
        val eigenes = name.startsWith(EIGENES)
        // Unsere Aufnahme legt den Eintrag für jeden Teil an, wenn er beginnt
        val eintrag = if (eigenes) runCatching {
            ctx.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATE_ADDED), null, null, null)?.use { if (it.moveToFirst() && !it.isNull(0)) 1000 * it.getLong(0) else null }
        }.getOrNull() else null
        val steht = runCatching {
            val r = MediaMetadataRetriever()
            try { Videoquelle.setze(r, ctx, uri); r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)?.let(::ausVideo) } finally { r.release() }
        }.getOrNull()
        return ordne(ausName(name), eintrag, steht, eigenes, dauer)
    }

    /** Android schreibt die Zeit erst beim Beenden ins Video, manche Kamera schon am Anfang. */
    internal fun ordne(ausName: Long?, eintrag: Long?, steht: Long?, eigenes: Boolean, dauer: Double): List<Long> =
        listOfNotNull(ausName, eintrag?.takeIf { it > 0 }, steht?.let { it - (1000 * dauer).toLong() }, steht?.takeIf { !eigenes })
            .fold(emptyList()) { l, t -> if (l.any { kotlin.math.abs(it - t) < 2000 }) l else l + t }
}
