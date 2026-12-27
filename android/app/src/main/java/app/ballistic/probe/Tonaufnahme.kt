package app.ballistic.probe

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import kotlin.math.abs
import kotlin.math.log10

/**
 * Mikrofon -> AAC, mit denselben Zeitstempeln wie das Video. Möglichst ungefiltert (ohne automatische
 * Lautstärke und Rauschunterdrückung), damit das Schlaggeräusch scharf bleibt.
 */
@SuppressLint("MissingPermission")
class Tonaufnahme(ctx: Context, private val ziel: Teilschreiber) {
    private val quelle: Int
    private val mikro: AudioRecord
    private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    @Volatile private var laeuft = true
    private var spitze = 0
    private val faden: Thread

    init {
        quelle = Mikrofon.quelle(ctx)
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        mikro = AudioRecord(quelle, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min * 4, RATE))
        check(mikro.state == AudioRecord.STATE_INITIALIZED) { "Mikrofon nicht verfügbar" }
        codec.configure(
            MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
            },
            null, null, MediaCodec.CONFIGURE_FLAG_ENCODE,
        )
        codec.start()
        mikro.startRecording()
        faden = Thread(::schleife, "ton").apply { priority = Thread.MAX_PRIORITY; start() }
    }

    private fun schleife() {
        val block = ShortArray(1024)
        val stempel = AudioTimestamp()
        val info = MediaCodec.BufferInfo()
        var gelesen = 0L
        var basisUs = Double.NaN // Zeit des ersten Abtastwerts
        var ende = false
        while (!ende) {
            val n = if (laeuft) mikro.read(block, 0, block.size) else 0
            if (n > 0) {
                for (i in 0 until n) spitze = maxOf(spitze, abs(block[i].toInt()))
                val jetzt = if (mikro.getTimestamp(stempel, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS) {
                    stempel.nanoTime / 1e3 - stempel.framePosition * 1e6 / RATE
                } else {
                    System.nanoTime() / 1e3 - (gelesen + n) * 1e6 / RATE
                }
                // Einzelne Stempel zittern etwas: nur langsam nachführen
                basisUs = if (basisUs.isNaN() || abs(jetzt - basisUs) > 50_000) jetzt else basisUs + 0.02 * (jetzt - basisUs)
                val i = codec.dequeueInputBuffer(20_000)
                if (i >= 0) {
                    codec.getInputBuffer(i)!!.asShortBuffer().put(block, 0, n)
                    codec.queueInputBuffer(i, 0, 2 * n, (basisUs + gelesen * 1e6 / RATE).toLong(), 0)
                }
                gelesen += n
            } else {
                val i = codec.dequeueInputBuffer(20_000)
                if (i >= 0) {
                    codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    ende = true
                }
            }
            leere(info, warten = ende)
        }
    }

    private fun leere(info: MediaCodec.BufferInfo, warten: Boolean) {
        while (true) {
            val o = codec.dequeueOutputBuffer(info, if (warten) 200_000 else 0)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { ziel.tonFormat(codec.outputFormat); continue }
            if (o < 0) return
            if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) ziel.ton(codec.getOutputBuffer(o)!!, info)
            codec.releaseOutputBuffer(o, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
        }
    }

    fun stopp(): String {
        laeuft = false
        faden.join(2000)
        val geliefert = Mikrofon.liefert(mikro)
        runCatching { mikro.stop() }
        mikro.release()
        runCatching { codec.stop() }
        codec.release()
        return "Ton: ${Mikrofon.khz(RATE)} im Video, $geliefert, ${Mikrofon.art(quelle)}, lauteste Stelle " + if (spitze > 0) "%.0f dB".format(20 * log10(spitze / 32768.0)) else "keine (stumm!)"
    }

    companion object { const val RATE = 48_000 } // mehr nimmt der AAC-Encoder nicht, und für die Trefferzeit genügt es: 0,02 ms je Wert
}

/** Was das Mikrofon wirklich liefert: Android rechnet auf jede verlangte Abtastrate um, ohne es zu sagen. */
@SuppressLint("MissingPermission")
object Mikrofon {
    fun khz(rate: Int) = "%.3f".format(java.util.Locale.GERMANY, rate / 1000.0).trimEnd('0').trimEnd(',') + " kHz"

    /** Möglichst ungefiltert, wenn das Handy es kann. */
    fun quelle(ctx: Context): Int {
        val roh = ctx.getSystemService(AudioManager::class.java).getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
        return if (roh) MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.CAMCORDER
    }

    fun art(quelle: Int) = if (quelle == MediaRecorder.AudioSource.UNPROCESSED) "ungefiltert" else "Videokamera-Einstellung"

    /** Nur während der Aufnahme. */
    fun liefert(r: AudioRecord): String {
        val c = runCatching { r.activeRecordingConfiguration }.getOrNull() ?: return "Abtastrate des Mikrofons unbekannt"
        val wo = when (c.audioDevice?.type) {
            AudioDeviceInfo.TYPE_BUILTIN_MIC -> "eingebautes Mikrofon"
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET -> "Bluetooth-Mikrofon"
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "USB-Mikrofon"
            AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Kabel-Headset"
            else -> "Mikrofon"
        }
        return "$wo liefert ${khz(c.format.sampleRate)}"
    }

    /** Kurz mit verschiedenen Abtastraten aufnehmen, ohne etwas zu speichern: Welche nimmt Android an, und kommt vom Mikrofon dann wirklich mehr? */
    fun probe(ctx: Context): List<String> = listOf(48_000, 96_000, 192_000).map { rate ->
        "${khz(rate)} verlangt: " + runCatching {
            val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            check(min > 0) { "nicht möglich" }
            val r = AudioRecord(quelle(ctx), rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(4 * min, rate))
            try {
                check(r.state == AudioRecord.STATE_INITIALIZED) { "nicht möglich" }
                r.startRecording()
                val block = ShortArray(rate / 4)
                val n = r.read(block, 0, block.size)
                check(n > 0) { "es kommt nichts an" }
                liefert(r)
            } finally { r.release() }
        }.getOrElse { it.message ?: it.javaClass.simpleName }
    }
}
