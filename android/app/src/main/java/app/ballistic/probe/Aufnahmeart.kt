package app.ballistic.probe

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.util.Size
import android.view.Surface
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Wie viele Bilder aufgenommen werden und wie viel Speicher sie bekommen. Die Kamera läuft immer mit 120 Bildern: 60 bietet das S23 fremden
 * Apps nicht an (docs/MACHBARKEIT.md). Bei 60 lässt Android jedes zweite Bild weg, bevor es in die Datei kommt.
 */
internal enum class Aufnahmeart(val text: String, val bilder: Int, private val mbit: Int) {
    VOLL("120", 120, 30), HALB("60", 60, 18), KLEIN("60 klein", 60, 10);

    /** HEVC braucht für dasselbe Bild etwa halb so viel wie H.264. Wo es keinen Baustein dafür gibt, bleibt es bei H.264. */
    fun bitrate(hevc: Boolean) = mbit * (if (hevc) 1 else 2) * 1_000_000

    /** So viel wird eine Stunde groß, mit Ton. */
    fun gbJeStunde(hevc: Boolean = hevc()) = (bitrate(hevc) + 128_000) * 3600.0 / 8 / 1e9

    /** So viele Stunden passen noch drauf; bei 2 GB hört die Aufnahme auf. */
    fun stunden(freiGb: Long, hevc: Boolean = hevc()) = maxOf(0.0, (freiGb - 2) / gbJeStunde(hevc))

    fun format(groesse: Size, hevc: Boolean): MediaFormat =
        MediaFormat.createVideoFormat(if (hevc) MediaFormat.MIMETYPE_VIDEO_HEVC else MediaFormat.MIMETYPE_VIDEO_AVC, groesse.width, groesse.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate(hevc))
            setInteger(MediaFormat.KEY_FRAME_RATE, bilder)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1) // 1 s: So genau lassen sich Teile trennen und Stellen anspringen
            // Die Kamera des S23 liefert 118,5 statt 120. Mit 59,4 bleibt fast genau jedes zweite Bild, mit 60 kämen zweimal je Sekunde zwei hintereinander
            if (bilder == 60) setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER, 59.4f)
        }

    companion object {
        private val baustein by lazy {
            runCatching {
                MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull { i ->
                    i.isEncoder && i.isHardwareAccelerated && MediaFormat.MIMETYPE_VIDEO_HEVC in i.supportedTypes &&
                        i.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_HEVC).videoCapabilities?.areSizeAndRateSupported(1920, 1080, 120.0) == true
                }?.name
            }.getOrNull()
        }

        /** Schafft das Handy HEVC mit 120 Bildern? */
        fun hevc() = baustein != null

        /** Der Encoder für die Aufnahme, schon gestartet. Nimmt er HEVC nicht an, dann H.264. */
        fun encoder(art: Aufnahmeart, groesse: Size, ziel: Teilschreiber): Videoencoder {
            baustein?.let { name -> runCatching { Videoencoder(MediaCodec.createByCodecName(name), art.format(groesse, hevc = true), ziel) }.onSuccess { return it } }
            return Videoencoder(MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC), art.format(groesse, hevc = false), ziel)
        }
    }
}

/** Macht aus den Bildern, die auf [surface] kommen, ein Video. Ausgabe wird gezählt und optional in MP4-Dateien gespeichert. */
internal class Videoencoder(private val codec: MediaCodec, format: MediaFormat, private val ziel: Teilschreiber? = null) {
    val surface: Surface
    val stamps = FpsTest.Stamps()
    /** Wann zuletzt ein Bild fertig wurde, System.nanoTime() */
    @Volatile var zuletztNs = System.nanoTime(); private set
    private val running = AtomicBoolean(true)
    private var bytes = 0L
    private val drain: Thread

    init {
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            surface = codec.createInputSurface()
            codec.start()
        } catch (t: Throwable) {
            codec.release()
            throw t
        }
        drain = Thread {
            val info = MediaCodec.BufferInfo()
            while (running.get()) {
                val idx = codec.dequeueOutputBuffer(info, 10_000)
                if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    ziel?.bildFormat(codec.outputFormat)
                } else if (idx >= 0) {
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                        stamps.t.add(info.presentationTimeUs * 1000)
                        bytes += info.size
                        zuletztNs = System.nanoTime()
                        if (ziel != null) codec.getOutputBuffer(idx)?.let { ziel.bild(it, info) }
                    }
                    codec.releaseOutputBuffer(idx, false)
                }
            }
        }.apply { start() }
    }

    fun stop(): String {
        running.set(false)
        drain.join(1000)
        runCatching { codec.stop() }
        codec.release()
        surface.release()
        val s = synchronized(stamps.t) { stamps.t.toList() }
        val span = if (s.size > 1) (s.last() - s.first()) / 1e9 else 1.0
        return "Datenrate %.1f MBit/s".format(bytes * 8 / span / 1e6)
    }

    companion object {
        /** Für die Kamera-Tests, immer gleich: H.264 */
        fun test(size: Size, fps: Int) = Videoencoder(
            MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC),
            MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, size.width, size.height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, if (fps > 60) 60_000_000 else 30_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            })
    }
}
