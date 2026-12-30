package com.kamcig.film.camera

import android.graphics.ImageFormat
import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics as CC
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata as CM
import android.hardware.camera2.params.ColorSpaceTransform
import android.util.Range
import android.util.Size
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

/** One lens that delivers RAW. [open] is the camera to open for it; some lenses are only reachable through a group of lenses. */
class Lens(val id: String, val open: String, val c: CC) {
    val front = c[CC.LENS_FACING] == CM.LENS_FACING_FRONT
    /** RAW pictures of the size the engine develops pixel by pixel, see [fitting]. */
    val size: Size = c[CC.SCALER_STREAM_CONFIGURATION_MAP]!!.getOutputSizes(ImageFormat.RAW_SENSOR).let { all -> all[fitting(all.map { it.width.toLong() * it.height })] }
    /** The smallest normal preview, only used to keep the phone's measuring awake. */
    val small: Size? = c[CC.SCALER_STREAM_CONFIGURATION_MAP]!!.getOutputSizes(ImageFormat.PRIVATE)?.filter { it.width >= 320 && it.height >= 240 }?.minByOrNull { abs(it.width * size.height - it.height * size.width).toLong() * 1000 / size.height + it.width * it.height / 100 }
    val focal = c[CC.LENS_INFO_AVAILABLE_FOCAL_LENGTHS]!!.first(); val aperture = c[CC.LENS_INFO_AVAILABLE_APERTURES]?.firstOrNull() ?: 0f
    /** Focal length a full-frame camera would need for the same view. */
    val equivalent = c[CC.SENSOR_INFO_PHYSICAL_SIZE]!!.let { focal * 43.27f / hypot(it.width, it.height) }
    val turn = c[CC.SENSOR_ORIENTATION] ?: 90
    val iso = c[CC.SENSOR_INFO_SENSITIVITY_RANGE]?.let { it.lower..it.upper } ?: 100..800
    val time = c[CC.SENSOR_INFO_EXPOSURE_TIME_RANGE]?.let { it.lower..it.upper } ?: 100_000L..100_000_000L
    val nearest = c[CC.LENS_INFO_MINIMUM_FOCUS_DISTANCE] ?: 0f           // in dioptres, 0 = fixed focus
    val manual = c[CC.REQUEST_AVAILABLE_CAPABILITIES]!!.contains(CM.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
    val flash = c[CC.FLASH_INFO_AVAILABLE] == true
    val array: Rect = c[CC.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE] ?: c[CC.SENSOR_INFO_ACTIVE_ARRAY_SIZE]!!
    val focusModes = c[CC.CONTROL_AF_AVAILABLE_MODES] ?: intArrayOf(); val focusRegions = c[CC.CONTROL_MAX_REGIONS_AF] ?: 0; val lightRegions = c[CC.CONTROL_MAX_REGIONS_AE] ?: 0
    val steady = c[CC.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION]?.contains(CM.LENS_OPTICAL_STABILIZATION_MODE_ON) == true
    val shading = c[CC.STATISTICS_INFO_AVAILABLE_LENS_SHADING_MAP_MODES]?.contains(CM.STATISTICS_LENS_SHADING_MAP_MODE_ON) == true
    /** Some phones even out dark corners before they hand out RAW pictures; doing it twice would make them too bright. */
    val corrected = c[CC.SENSOR_INFO_LENS_SHADING_APPLIED] == true

    /** How much light it catches: sensor area divided by the square of the f-number. S23 Ultra, main lens: 25; S22: 15; ultrawide lenses about 5. */
    val grasp = c[CC.SENSOR_INFO_PHYSICAL_SIZE]!!.let { it.width * it.height / (aperture * aperture).coerceAtLeast(1f) }
    /** Focal length in RAW pixels. */
    val reach = focal * size.width / c[CC.SENSOR_INFO_PHYSICAL_SIZE]!!.width
    /** The longest time a hand holds still for: long lenses show every tremble, a stabiliser takes most of it. */
    val still get() = steady(equivalent, steady).coerceIn(33_333_333L, 100_000_000L).coerceAtMost(time.last)
    /** Beyond this ISO the phone only multiplies numbers. That brings no light but burns out lamps, and the film can do it better. */
    val realIso = c[CC.SENSOR_MAX_ANALOG_SENSITIVITY]?.coerceIn(iso) ?: iso.last
    /**
     * The ISO a RAW frame really has. Phones multiply their own pictures afterwards and state the ISO of those. On the S23 Ultra a RAW frame of the ultrawide or a tele lens never
     * holds more than ISO 400, whatever it states, and one of the main lens 6475 where it stated 31364. The S22 does multiply its RAW frames. results/evidence/phones.txt
     * Other makers are taken at their word: Android asks them to state what the RAW picture holds.
     */
    fun real(stated: Int) = real(stated, iso.last, realIso, cut || !android.os.Build.MANUFACTURER.equals("samsung", true))
    /** Pictures per second the viewfinder may fall to in the dark: 15 are bright and still smooth. Night photos do not depend on it, they set their own time. */
    val rates: Range<Int>? = pace(c[CC.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES].orEmpty().map { it.lower..it.upper })?.let { Range(it.first, it.last) }

    /** Samsung tells other apps that its sensors end at 0.15 s. The real limit, 30 s, stands in an entry of its own; see results/evidence/long_exposure.txt. */
    private val hidden = runCatching { c[CC.Key("samsung.android.sensor.info.exposureTimeRange", LongArray::class.java)] }.getOrNull()?.getOrNull(1)
    /** The longest time worth asking for. */
    fun longest(samsung: Boolean) = if (!manual) time.last else maxOf(time.last, hidden ?: if (samsung) 30_000_000_000L else 0L)

    /** Numbers for Native.lens; the first six also for Native.measureNew. */
    val ints get() = intArrayOf(size.width, size.height, *when (c[CC.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT]) { 1 -> intArrayOf(1, 0, 2, 1); 2 -> intArrayOf(1, 2, 0, 1); 3 -> intArrayOf(2, 1, 1, 0); else -> intArrayOf(0, 1, 1, 2) }, c[CC.SENSOR_REFERENCE_ILLUMINANT1] ?: 21, (c[CC.SENSOR_REFERENCE_ILLUMINANT2] ?: 17).toInt())
    val matrices get() = listOf(CC.SENSOR_COLOR_TRANSFORM1, CC.SENSOR_COLOR_TRANSFORM2, CC.SENSOR_CALIBRATION_TRANSFORM1, CC.SENSOR_CALIBRATION_TRANSFORM2, CC.SENSOR_FORWARD_MATRIX1, CC.SENSOR_FORWARD_MATRIX2).let { keys -> FloatArray(54).also { out -> keys.forEachIndexed { k, key -> val m = c[key] ?: if (k % 2 == 1) c[keys[k - 1]] else null; for (i in 0 until 9) out[9 * k + i] = m?.at(i) ?: if (k in 2..3 && i % 4 == 0) 1f else 0f } } }
    private fun ColorSpaceTransform.at(i: Int) = getElement(i % 3, i / 3).toFloat()
    val white get() = (c[CC.SENSOR_INFO_WHITE_LEVEL] ?: 1023).toFloat()
    val black get() = c[CC.SENSOR_BLACK_LEVEL_PATTERN]?.let { p -> FloatArray(4) { p.getOffsetForIndex(it % 2, it / 2).toFloat() } } ?: FloatArray(4)

    /** Samsung's phones with Exynos chips store 0 for everything below black, which makes dark places too bright and purple; host/film.h turns that back. */
    val cut get() = black.all { it < .5f }

    companion object {
        /**
         * Which of these picture sizes to take: the largest up to 16.7 MP, because the engine develops those pixel by pixel and can merge them at night. If all are larger, the smallest; then
         * four pixels become one when a photo is developed.
         */
        internal fun fitting(pixels: List<Long>) = pixels.indices.filter { pixels[it] <= 16_777_216 }.maxByOrNull { pixels[it] } ?: pixels.indices.minBy { pixels[it] }
        internal fun real(stated: Int, last: Int, sensor: Int, honest: Boolean) = if (honest || stated <= sensor) stated else if (sensor >= last) stated.coerceAtMost(2 * sensor) else sensor
        internal fun steady(equivalent: Float, stabiliser: Boolean) = (100_000_000.0 * 24 / equivalent * (if (stabiliser) 1.0 else .5)).toLong()
        internal fun pace(all: List<IntRange>) = all.filter { it.last in 24..30 && it.first >= 10 }.let { l -> val top = l.maxOfOrNull { it.last }; l.filter { it.last == top }.minByOrNull { if (it.first < 15) 50 - it.first else if (it.first < it.last) it.first else 100 } }
        /** All lenses with RAW, back lenses from wide to long, then the front one. */
        fun all(m: CameraManager): List<Lens> {
            val listed = m.cameraIdList.toList(); val found = mutableListOf<Lens>()
            fun raw(c: CC) = c[CC.REQUEST_AVAILABLE_CAPABILITIES]?.contains(CM.REQUEST_AVAILABLE_CAPABILITIES_RAW) == true && !c[CC.SCALER_STREAM_CONFIGURATION_MAP]?.getOutputSizes(ImageFormat.RAW_SENSOR).isNullOrEmpty() && c[CC.SENSOR_INFO_PHYSICAL_SIZE] != null && c[CC.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT] in 0..3      // no black-and-white or infrared cameras
            for (id in listed) { val c = m.getCameraCharacteristics(id); if (raw(c)) found += Lens(id, id, c); for (p in c.physicalCameraIds) if (p !in listed) runCatching { m.getCameraCharacteristics(p) }.getOrNull()?.takeIf(::raw)?.let { found += Lens(p, id, it) } }
            val one = mutableListOf<Lens>(); for (l in found.sortedWith(compareBy({ -it.size.width.toLong() * it.size.height }, { it.id != it.open }))) if (one.none { it.front == l.front && (it.focal == l.focal && it.aperture == l.aperture || abs(log2(it.equivalent / l.equivalent)) < .15f) }) one += l      // the same lens may be listed several times, also as a crop
            return one.sortedWith(compareBy({ it.front }, { it.equivalent }))
        }
        /** "0.6×", "1×", "3×": compared with the main lens. */
        fun label(l: Lens, all: List<Lens>): String { if (l.front) return "Front"; val main = all.filter { !it.front }.minByOrNull { abs(it.equivalent - 24f) } ?: l; val z = l.equivalent / main.equivalent; return if (z < .95f) "%.1f×".format(z) else "${z.roundToInt()}×" }
    }
}

/** The notches of the manual rings. */
object Scales {
    /** Third stops as printed on cameras. */
    private val thirds = listOf(1.0, 1.25, 1.6, 2.0, 2.5, 3.2, 4.0, 5.0, 6.4, 8.0)
    fun iso(range: IntRange): List<Int> = ((0..3).flatMap { d -> thirds.dropLast(1).map { (it * 10.0.pow(d + 1)).roundToInt() } } + thirds.last().let { listOf(80, 800, 8000) }).distinct().sorted().filter { it in range }
    private val fast = listOf(12000, 10000, 8000, 6400, 5000, 4000, 3200, 2500, 2000, 1600, 1250, 1000, 800, 640, 500, 400, 320, 250, 200, 160, 125, 100, 80, 60, 50, 40, 30, 25, 20, 15, 13, 10, 8, 6, 5, 4)
    private val slow = listOf(.3, .4, .5, .6, .8, 1.0, 1.3, 1.6, 2.0, 2.5, 3.2, 4.0, 5.0, 6.0, 8.0, 10.0, 13.0, 15.0, 20.0, 25.0, 30.0, 40.0, 50.0)
    fun time(range: LongRange): List<Long> = (fast.map { 1e9 / it } + slow.map { it * 1e9 }).map { it.toLong() }.filter { it in range }
    /** Focus from close to infinity, finer steps far away, where a little turn moves the sharp plane a lot. */
    fun focus(nearest: Float, n: Int = 80): List<Float> = List(n) { i -> val x = 1f - i / (n - 1f); nearest * x * x }
    fun metres(dioptres: Float) = if (dioptres < .02f) "∞" else (1 / dioptres).let { if (it < 1) "%.0f cm".format(it * 100) else if (it < 10) "%.1f m".format(it) else "%.0f m".format(it) }
}
