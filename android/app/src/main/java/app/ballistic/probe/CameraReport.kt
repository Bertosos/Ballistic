package app.ballistic.probe

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.util.Size
import kotlin.math.atan
import kotlin.math.roundToInt

/** Liest aus, was die Kamera-Treiber einer Drittanbieter-App erlauben. */
object CameraReport {

    data class CamInfo(val id: String, val label: String)

    fun backCameras(ctx: Context): List<CamInfo> {
        val mgr = ctx.getSystemService(CameraManager::class.java)
        return allIds(mgr).mapNotNull { id ->
            val ch = mgr.getCameraCharacteristics(id)
            if (ch.get(CameraCharacteristics.LENS_FACING) != CameraCharacteristics.LENS_FACING_BACK) return@mapNotNull null
            CamInfo(id, "Kamera $id (${hfovDeg(ch)?.let { "${it}°" } ?: "?"})")
        }
    }

    private fun allIds(mgr: CameraManager): List<String> {
        val ids = LinkedHashSet<String>()
        for (id in mgr.cameraIdList) {
            ids.add(id)
            ids.addAll(mgr.getCameraCharacteristics(id).physicalCameraIds)
        }
        return ids.toList()
    }

    fun hfovDeg(ch: CameraCharacteristics): Int? {
        val f = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: return null
        val s = ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE) ?: return null
        return Math.toDegrees(2.0 * atan(s.width / (2.0 * f))).roundToInt()
    }

    private fun hwLevel(v: Int?) = when (v) {
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
        else -> "?($v)"
    }

    private val capNames = mapOf(
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR to "MANUAL_SENSOR",
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING to "MANUAL_POST",
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW to "RAW",
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_BURST_CAPTURE to "BURST",
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO to "HIGH_SPEED_VIDEO",
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA to "LOGICAL_MULTI_CAMERA",
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_READ_SENSOR_SETTINGS to "READ_SENSOR_SETTINGS",
    )

    private val probeSizes = listOf(Size(3840, 2160), Size(1920, 1080), Size(1280, 720))

    fun build(ctx: Context): String {
        val mgr = ctx.getSystemService(CameraManager::class.java)
        val sb = StringBuilder()
        sb.appendLine("=== Gerät ===")
        sb.appendLine("${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}), Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}")
        sb.appendLine("Firmware: ${Build.DISPLAY}")
        sb.appendLine()

        for (id in allIds(mgr)) {
            val ch = mgr.getCameraCharacteristics(id)
            val facing = when (ch.get(CameraCharacteristics.LENS_FACING)) {
                CameraCharacteristics.LENS_FACING_BACK -> "hinten"
                CameraCharacteristics.LENS_FACING_FRONT -> "vorne"
                else -> "extern"
            }
            sb.appendLine("=== Kamera $id ($facing) ===")
            sb.appendLine("Hardware-Level: ${hwLevel(ch.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL))}")
            val caps = ch.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.toList().orEmpty()
            sb.appendLine("Fähigkeiten: " + caps.mapNotNull { capNames[it] }.joinToString(", "))
            val focal = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.joinToString { "%.2f".format(it) }
            sb.appendLine("Brennweite: $focal mm, Bildwinkel horizontal (voller Sensor): ${hfovDeg(ch) ?: "?"}°")
            ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.let { r ->
                sb.appendLine("AE-FPS-Bereiche: " + r.joinToString { "[${it.lower},${it.upper}]" })
            }
            ch.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)?.let {
                sb.appendLine("Belichtungszeit: 1/${(1e9 / it.upper).roundToInt()} s … 1/${(1e9 / it.lower).roundToInt()} s")
            }
            ch.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)?.let {
                sb.appendLine("ISO: ${it.lower} … ${it.upper}")
            }
            val map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            if (map != null) {
                val yuv = map.getOutputSizes(ImageFormat.YUV_420_888)?.toSet().orEmpty()
                val enc = map.getOutputSizes(MediaCodec::class.java)?.toSet().orEmpty()
                for (s in probeSizes) {
                    val parts = mutableListOf<String>()
                    if (s in yuv) {
                        val d = map.getOutputMinFrameDuration(ImageFormat.YUV_420_888, s)
                        parts += "Analyse(YUV) max ${fpsOf(d)} fps"
                    }
                    if (s in enc) {
                        val d = map.getOutputMinFrameDuration(MediaCodec::class.java, s)
                        parts += "Video max ${fpsOf(d)} fps"
                    }
                    if (parts.isNotEmpty()) sb.appendLine("${s.width}x${s.height}: " + parts.joinToString(", "))
                }
                if (CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO in caps) {
                    val hs = map.highSpeedVideoSizes
                    sb.appendLine("High-Speed-Video (nur Aufnahme, keine Live-Analyse):")
                    for (s in hs) {
                        val r = map.getHighSpeedVideoFpsRangesFor(s).joinToString { "[${it.lower},${it.upper}]" }
                        sb.appendLine("   ${s.width}x${s.height}: $r")
                    }
                } else {
                    sb.appendLine("High-Speed-Video: für Drittanbieter-Apps NICHT freigegeben")
                }
            }
            sb.appendLine()
        }

        sb.appendLine("=== Video-Encoder (Hardware) ===")
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        for (mime in listOf(MediaFormat.MIMETYPE_VIDEO_AVC, MediaFormat.MIMETYPE_VIDEO_HEVC)) {
            for (info in list.codecInfos) {
                if (!info.isEncoder || mime !in info.supportedTypes) continue
                if (Build.VERSION.SDK_INT >= 29 && !info.isHardwareAccelerated) continue
                val vc = info.getCapabilitiesForType(mime).videoCapabilities ?: continue
                val combos = listOf(1920 to 1080, 3840 to 2160).flatMap { (w, h) ->
                    listOf(60.0, 120.0, 240.0).map { fps -> "${h}p$fps".replace(".0", "") to vc.areSizeAndRateSupported(w, h, fps) }
                }
                sb.appendLine("${info.name} ($mime): " + combos.joinToString { (k, ok) -> "$k ${if (ok) "✓" else "✗"}" })
            }
        }
        return sb.toString()
    }

    private fun fpsOf(minFrameDurationNs: Long): String =
        if (minFrameDurationNs <= 0) "?" else (1e9 / minFrameDurationNs).roundToInt().toString()
}
