package app.ballistic.probe

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraConstrainedHighSpeedCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ImageReader
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.util.Range
import android.util.Size
import android.view.Surface
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Misst, was das Gerät WIRKLICH liefert (nicht nur, was es verspricht):
 * tatsächliche Bildrate, Aussetzer, tatsächliche Belichtungszeit, Temperatur-Status.
 *
 * Alle Methoden blockieren und laufen auf einem Hintergrund-Thread.
 */
class FpsTest(private val ctx: Context, private val log: (String) -> Unit) {

    enum class Mode(val title: String) {
        ANALYSIS_AUTO("A: Analyse-Stream 60 fps, Auto-Belichtung"),
        ANALYSIS_RECORD_MANUAL("B: Analyse + Aufnahme 60 fps, Belichtung 1/1000 s"),
        HIGH_SPEED("C: High-Speed-Aufnahme 120 fps"),
    }

    private val mgr = ctx.getSystemService(CameraManager::class.java)
    private val thread = HandlerThread("camera").apply { start() }
    private val handler = Handler(thread.looper)
    private val executor = Executor { handler.post(it) }

    /** Zeitstempel-Statistik (ns). */
    private class Stamps {
        val t: MutableList<Long> = Collections.synchronizedList(ArrayList())
        fun summary(label: String): String {
            val s = synchronized(t) { t.toList() }
            if (s.size < 2) return "$label: keine Bilder empfangen"
            val dts = s.zipWithNext { a, b -> b - a }.sorted()
            val span = (s.last() - s.first()) / 1e9
            val fps = (s.size - 1) / span
            val median = dts[dts.size / 2]
            val drops = dts.count { it > 1.5 * median }
            return "$label: %.1f fps gemessen (%d Bilder in %.1f s), Abstand median %.2f ms / max %.1f ms, Aussetzer: %d"
                .format(fps, s.size, span, median / 1e6, dts.last() / 1e6, drops)
        }
    }

    private class Results {
        val exposure: MutableList<Long> = Collections.synchronizedList(ArrayList())
        val frameDuration: MutableList<Long> = Collections.synchronizedList(ArrayList())
        val iso: MutableList<Int> = Collections.synchronizedList(ArrayList())
        fun summary(): String {
            fun med(l: List<Long>) = synchronized(l) { l.sorted().getOrNull(l.size / 2) }
            val e = med(exposure)
            val fd = med(frameDuration)
            val i = synchronized(iso) { iso.sorted().getOrNull(iso.size / 2) }
            return "Kamera meldet: Belichtung ${e?.let { "1/${(1e9 / it).roundToInt()} s" } ?: "?"}, " +
                "Frame-Dauer ${fd?.let { "%.2f ms".format(it / 1e6) } ?: "?"}, ISO ${i ?: "?"}"
        }
    }

    private fun thermal(): String {
        val pm = ctx.getSystemService(PowerManager::class.java)
        return when (pm.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE -> "normal"
            PowerManager.THERMAL_STATUS_LIGHT -> "leicht warm"
            PowerManager.THERMAL_STATUS_MODERATE -> "warm (moderat)"
            PowerManager.THERMAL_STATUS_SEVERE -> "HEISS (Drosselung)"
            PowerManager.THERMAL_STATUS_CRITICAL -> "KRITISCH"
            else -> "Notabschaltung droht"
        }
    }

    @SuppressLint("MissingPermission")
    private fun open(id: String): CameraDevice {
        val latch = CountDownLatch(1)
        var dev: CameraDevice? = null
        var err: String? = null
        mgr.openCamera(id, executor, object : CameraDevice.StateCallback() {
            override fun onOpened(c: CameraDevice) { dev = c; latch.countDown() }
            override fun onDisconnected(c: CameraDevice) { c.close(); err = "getrennt"; latch.countDown() }
            override fun onError(c: CameraDevice, e: Int) { c.close(); err = "Fehler $e"; latch.countDown() }
        })
        check(latch.await(5, TimeUnit.SECONDS)) { "Kamera $id öffnet nicht (Timeout)" }
        return dev ?: error("Kamera $id: $err")
    }

    private fun session(dev: CameraDevice, surfaces: List<Surface>, highSpeed: Boolean): CameraCaptureSession {
        val latch = CountDownLatch(1)
        var ses: CameraCaptureSession? = null
        val cb = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(s: CameraCaptureSession) { ses = s; latch.countDown() }
            override fun onConfigureFailed(s: CameraCaptureSession) { latch.countDown() }
        }
        val type = if (highSpeed) SessionConfiguration.SESSION_HIGH_SPEED else SessionConfiguration.SESSION_REGULAR
        dev.createCaptureSession(SessionConfiguration(type, surfaces.map { OutputConfiguration(it) }, executor, cb))
        check(latch.await(5, TimeUnit.SECONDS)) { "Session-Timeout" }
        return ses ?: error("Diese Kombination wird von der Kamera abgelehnt (onConfigureFailed)")
    }

    /** H.264-Encoder, dessen Ausgabe nur gezählt und verworfen wird. */
    private inner class CountingEncoder(size: Size, fps: Int) {
        val codec: MediaCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val surface: Surface
        val stamps = Stamps()
        private val running = AtomicBoolean(true)
        private var bytes = 0L
        private val drain: Thread

        init {
            val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, size.width, size.height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, if (fps > 60) 60_000_000 else 30_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1) // 1 s: Ringpuffer kann sekundengenau schneiden
            }
            codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            surface = codec.createInputSurface()
            codec.start()
            drain = Thread {
                val info = MediaCodec.BufferInfo()
                while (running.get()) {
                    val idx = codec.dequeueOutputBuffer(info, 10_000)
                    if (idx >= 0) {
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                            stamps.t.add(info.presentationTimeUs * 1000)
                            bytes += info.size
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
    }

    private fun pickFpsRange(id: String, fps: Int): Range<Int>? {
        val ranges = mgr.getCameraCharacteristics(id).get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
            ?: return null
        return ranges.firstOrNull { it.lower == fps && it.upper == fps }
            ?: ranges.filter { it.upper == fps }.maxByOrNull { it.lower }
    }

    fun run(id: String, mode: Mode, seconds: Int, reportEvery: Int = 0) {
        log("\n▶ ${mode.title} – Kamera $id, ${seconds}s, Temperatur: ${thermal()}")
        try {
            when (mode) {
                Mode.ANALYSIS_AUTO -> regular(id, seconds, manual = false, record = false, reportEvery = reportEvery)
                Mode.ANALYSIS_RECORD_MANUAL -> regular(id, seconds, manual = true, record = true, reportEvery = reportEvery)
                Mode.HIGH_SPEED -> highSpeed(id, seconds)
            }
        } catch (t: Throwable) {
            log("✗ Fehlgeschlagen: ${t.message ?: t.javaClass.simpleName}")
        }
        log("  Temperatur danach: ${thermal()}")
    }

    private fun regular(id: String, seconds: Int, manual: Boolean, record: Boolean, reportEvery: Int) {
        val fps = 60
        val range = pickFpsRange(id, fps)
        if (range == null) log("  ⚠ Kein AE-Bereich mit 60 fps angeboten – versuche es trotzdem")
        val reader = ImageReader.newInstance(1280, 720, ImageFormat.YUV_420_888, 8)
        val readerStamps = Stamps()
        reader.setOnImageAvailableListener({ r ->
            r.acquireNextImage()?.let { img -> readerStamps.t.add(img.timestamp); img.close() }
        }, handler)
        val encoder = if (record) CountingEncoder(Size(1920, 1080), fps) else null
        val results = Results()
        val dev = open(id)
        try {
            val surfaces = listOfNotNull(reader.surface, encoder?.surface)
            val ses = session(dev, surfaces, highSpeed = false)
            val req = dev.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                surfaces.forEach { addTarget(it) }
                set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, range ?: Range(fps, fps))
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                if (manual) {
                    val ch = mgr.getCameraCharacteristics(id)
                    val isoRange = ch.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
                    val iso = isoRange?.clamp(800) ?: 800
                    set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
                    set(CaptureRequest.SENSOR_EXPOSURE_TIME, 1_000_000L) // 1/1000 s
                    set(CaptureRequest.SENSOR_SENSITIVITY, iso)
                    set(CaptureRequest.SENSOR_FRAME_DURATION, 1_000_000_000L / fps)
                    log("  manuell angefordert: 1/1000 s, ISO $iso")
                }
            }.build()
            ses.setRepeatingRequest(req, object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(s: CameraCaptureSession, r: CaptureRequest, res: TotalCaptureResult) {
                    res.get(CaptureResult.SENSOR_EXPOSURE_TIME)?.let { results.exposure.add(it) }
                    res.get(CaptureResult.SENSOR_FRAME_DURATION)?.let { results.frameDuration.add(it) }
                    res.get(CaptureResult.SENSOR_SENSITIVITY)?.let { results.iso.add(it) }
                }
            }, handler)
            Thread.sleep(1000) // Einschwingen (AE/AF), dann Messung neu starten
            readerStamps.t.clear(); encoder?.stamps?.t?.clear()
            results.exposure.clear(); results.frameDuration.clear(); results.iso.clear()
            var elapsed = 0
            while (elapsed < seconds) {
                val step = if (reportEvery > 0) minOf(reportEvery, seconds - elapsed) else seconds - elapsed
                Thread.sleep(step * 1000L)
                elapsed += step
                if (reportEvery > 0 && elapsed < seconds) {
                    log("  [${elapsed / 60} min] ${readerStamps.summary("Analyse")} | Temperatur: ${thermal()}")
                    readerStamps.t.clear()
                }
            }
            ses.stopRepeating()
            ses.close()
        } finally {
            dev.close()
        }
        log("  " + readerStamps.summary("Analyse-Stream 1280x720"))
        encoder?.let { e ->
            log("  " + e.stamps.summary("Aufnahme 1920x1080") + ", " + e.stop())
        }
        log("  " + results.summary())
        reader.close()
    }

    private fun highSpeed(id: String, seconds: Int) {
        val ch = mgr.getCameraCharacteristics(id)
        val map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: error("keine Stream-Konfiguration")
        val sizes = runCatching { map.highSpeedVideoSizes.toList() }.getOrDefault(emptyList())
        if (sizes.isEmpty()) error("High-Speed-Video ist für Drittanbieter-Apps nicht freigegeben")
        val size = sizes.firstOrNull { it.width == 1920 && it.height == 1080 } ?: sizes.maxBy { it.width * it.height }
        val ranges = map.getHighSpeedVideoFpsRangesFor(size)
        val range = ranges.filter { it.upper >= 120 }.minByOrNull { it.upper }?.let { r ->
            ranges.firstOrNull { it.lower == r.upper && it.upper == r.upper } ?: r
        } ?: error("keine ≥120-fps-Bereiche für $size")
        log("  High-Speed ${size.width}x${size.height} @ [${range.lower},${range.upper}]")
        val encoder = CountingEncoder(size, range.upper)
        val results = Results()
        val dev = open(id)
        try {
            val ses = session(dev, listOf(encoder.surface), highSpeed = true) as CameraConstrainedHighSpeedCaptureSession
            val req = dev.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                addTarget(encoder.surface)
                set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, range)
            }.build()
            ses.setRepeatingBurst(ses.createHighSpeedRequestList(req), object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(s: CameraCaptureSession, r: CaptureRequest, res: TotalCaptureResult) {
                    res.get(CaptureResult.SENSOR_EXPOSURE_TIME)?.let { results.exposure.add(it) }
                    res.get(CaptureResult.SENSOR_FRAME_DURATION)?.let { results.frameDuration.add(it) }
                }
            }, handler)
            Thread.sleep(1000)
            encoder.stamps.t.clear(); results.exposure.clear(); results.frameDuration.clear()
            Thread.sleep(seconds * 1000L)
            ses.stopRepeating()
            ses.close()
        } finally {
            dev.close()
        }
        log("  " + encoder.stamps.summary("High-Speed-Aufnahme") + ", " + encoder.stop())
        log("  " + results.summary() + "  (Belichtung hier nur automatisch steuerbar)")
    }

    fun shutdown() {
        thread.quitSafely()
    }
}
