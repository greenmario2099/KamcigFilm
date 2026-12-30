package com.kamcig.film

import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics as CC
import android.hardware.camera2.CameraManager
import android.os.Build
import androidx.core.content.getSystemService
import com.kamcig.film.camera.Lens

/**
 * What a phone is like, as text to share when something looks wrong on it: its graphics chip, how the self-check went and what its lenses say about themselves. The app cannot be
 * tried on every phone, so this has to replace having it on the desk. Nothing about the owner or the photos is in it.
 */
object Report {
    /** The self-check in words, see [Engine.verdict]. */
    fun explain(verdict: String?): String { val v = verdict?.split(' ').orEmpty(); return when { v.size < 2 -> "The graphics check runs with the first picture."; v[1] != "right" -> Engine.TROUBLE; else -> "Graphics check passed (way ${v[0]})." } }
    suspend fun text(app: KamcigApp): String {
        val version = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull(); val chip = if (Build.VERSION.SDK_INT >= 31) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else Build.HARDWARE
        val graphics = runCatching { app.quick.about() }.getOrElse { "not available: ${it.message}" }
        return "Kamcig Film $version phone report\n${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}), $chip, Android ${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT})\n\ngraphics: $graphics\nself-check: ${Engine.verdict(app) ?: "not run"}\n\n" + cameras(app.getSystemService<CameraManager>())
    }
    private fun cameras(m: CameraManager?): String = runCatching {
        val used = Lens.all(m!!); val lines = used.map { l -> with(l) { "lens ${Lens.label(this, used)}, camera $id${if (open != id) " of $open" else ""}: RAW ${sizes(c)}, colours ${c[CC.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT]}, black ${black.toList()}, white ${c[CC.SENSOR_INFO_WHITE_LEVEL]}, ISO $iso, really up to $realIso, time ${time.first / 1000} us to ${longest(false) / 1_000_000} ms, $focal mm f/$aperture, sensor ${c[CC.SENSOR_INFO_PHYSICAL_SIZE]}, stabiliser $steady, by hand $manual, shading map $shading, already applied $corrected, pictures per second $rates, level ${c[CC.INFO_SUPPORTED_HARDWARE_LEVEL]}" } }
        val rest = m.cameraIdList.filter { id -> used.none { it.id == id || it.open == id } }.map { id -> val c = m.getCameraCharacteristics(id); "not used, camera $id: facing ${c[CC.LENS_FACING]}, abilities ${c[CC.REQUEST_AVAILABLE_CAPABILITIES]?.toList()}, RAW ${sizes(c)}" }
        (lines.ifEmpty { listOf("no camera of this phone gives apps RAW pictures") } + rest).joinToString("\n")
    }.getOrElse { "cameras: ${it.message}" }
    private fun sizes(c: CC) = c[CC.SCALER_STREAM_CONFIGURATION_MAP]?.getOutputSizes(ImageFormat.RAW_SENSOR)?.joinToString("/") ?: "none"
}
