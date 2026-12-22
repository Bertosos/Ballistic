package app.ballistic.probe

import android.annotation.SuppressLint
import android.content.Context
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
        val roh = ctx.getSystemService(AudioManager::class.java)
            .getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
        quelle = if (roh) MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.CAMCORDER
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
        runCatching { mikro.stop() }
        mikro.release()
        runCatching { codec.stop() }
        codec.release()
        val art = if (quelle == MediaRecorder.AudioSource.UNPROCESSED) "ungefiltert" else "Videokamera-Einstellung"
        return "Ton: 48 kHz, $art, lauteste Stelle " + if (spitze > 0) "%.0f dB".format(20 * log10(spitze / 32768.0)) else "keine (stumm!)"
    }

    private companion object { const val RATE = 48_000 }
}
