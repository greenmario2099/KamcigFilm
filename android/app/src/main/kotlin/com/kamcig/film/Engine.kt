package com.kamcig.film

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.os.Build
import android.os.Process
import android.util.Log
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

/** What the engine found out about a photo. Width and height are the finished size, before turning it upright. */
data class Info(val width: Int, val height: Int, val orientation: Int, val kelvin: Float, val iso: Int, val time: Float, val aperture: Float, val focal: Float, val autoStops: Float, val hint: Float, val camera: String, val taken: String,
    /** Where this crop lies in the whole photo, and how large that is. */
    val left: Int = 0, val top: Int = 0, val wholeWidth: Int = width, val wholeHeight: Int = height) {
    /** Clockwise turn that puts the picture upright. */
    val turn get() = when (orientation) { 3 -> 180; 6 -> 90; 8 -> 270; else -> 0 }
    val upright get() = turn % 180 == 0
}
/** [sky]: with a filter in front of the lens, the share of the picture that was recognised as sky. */
class Picture(val bitmap: Bitmap, val info: Info, val sky: Float = 1f)

/**
 * One photo engine on its own thread. The app has two: one for quick pictures on the screen, one for full quality, so that developing a queue never
 * makes the sliders wait. If the engine reports trouble (lost GPU, no memory), the next call starts a fresh one.
 */
open class Engine(private val context: Context, private val name: String) {
    private val lane = Executors.newSingleThreadExecutor { r -> Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY); r.run() }, name) }.asCoroutineDispatcher()
    private var handle = 0L
    private var open: Triple<String, Int, Format>? = null
    private var info: Info? = null
    private var painted = ""                              // the photo and state of the painting the engine holds

    suspend fun <T> use(block: (Long) -> T): T = withContext(lane) {
        try { if (handle == 0L) handle = first(context); block(handle) } catch (e: IllegalStateException) { handle = 0L; open = null; painted = ""; throw e }
    }

    private fun load(h: Long, file: File, bin: Int, look: Look): Info {
        val want = Triple(file.path, bin, look.format); info?.let { if (open == want) return it }
        open = null; val v = Native.load(h, file.path, bin, look.format.ratio, look.array()); val t = Native.text(h).split('\n')
        return Info(v[0].toInt() * bin, v[1].toInt() * bin, v[2].toInt(), v[3], v[4].toInt(), v[5], v[6], v[7], v[8], v[9], listOf(t[0], t[1].removePrefix(t[0])).joinToString(" ") { it.trim() }.trim(), t[2],
            v[10].toInt(), v[11].toInt(), v[12].toInt(), v[13].toInt()).also { info = it; open = want }
    }
    /** What you painted over the photo goes to the engine, if a filter needs it and it is not there already. */
    private fun paint(h: Long, file: File, look: Look) { if (look.filter == Filter.NONE) return; val want = "${file.path}#${look.brush}"; if (want == painted) return; val b = Brush.find(file, look.brush); Native.brush(h, b?.cells, b?.width ?: 0, b?.height ?: 0); painted = want }

    open suspend fun info(file: File, look: Look): Info = use { load(it, file, 8, look) }

    /** Develops at 1/[bin] of the size into [reuse] if it fits, otherwise into a new bitmap. Throws IllegalArgumentException with a reason if the file cannot be used. */
    open suspend fun picture(file: File, bin: Int, look: Look, reuse: Bitmap? = null, meter: Float? = null): Picture = use { h ->
        val i = load(h, file, bin, look); paint(h, file, look); Cabinet.ensure(look.film); Native.develop(h, look.film, look.array(meter = meter)); val w = i.width / bin; val t = i.height / bin
        val b = reuse?.takeIf { it.width == w && it.height == t && !it.isRecycled } ?: Bitmap.createBitmap(w, t, Bitmap.Config.ARGB_8888, false, P3); Native.pixels(h, b, 0, 0); Picture(b, i, if (look.filter == Filter.NONE) 1f else Native.sky(h))
    }

    /** Develops and writes a JPEG to the open file [fd]. Returns its size in bytes. */
    open suspend fun save(file: File, bin: Int, look: Look, quality: Int, fd: Int, meter: Float? = null): Long = use { h -> load(h, file, bin, look); paint(h, file, look); Cabinet.ensure(look.film); Native.save(h, look.film, look.array(quality, meter = meter), fd) }

    /** Develops the photo [count] times at half size, each time with another look, and hands every picture over before the next one is made. */
    open suspend fun film(file: File, count: Int, look: (Int) -> Look, meter: Float?, each: (Long, Info, Int) -> Unit) = use { h -> for (k in 0 until count) { val l = look(k); val i = load(h, file, 2, l); paint(h, file, l); Cabinet.ensure(l.film); Native.develop(h, l.film, l.array(seed = k + 1, meter = meter)); each(h, i, k) } }

    /** Develops in full quality and writes a 32-bit HDR TIFF, about 12 bytes for every pixel. */
    open suspend fun tiff(file: File, look: Look, fd: Int, meter: Float? = null) = use { h -> load(h, file, 1, look); paint(h, file, look); Cabinet.ensure(look.film); Native.tiff(h, look.film, look.array(meter = meter), fd) }

    /** For the microscope: which share of the crystals develops, 64 x 64 pixels of three layers around a point (0..1 in the direction of the file). */
    open suspend fun probe(file: File, look: Look, x: Float, y: Float, meter: Float? = null): FloatArray = use { h -> open = null; paint(h, file, look); FloatArray(64 * 64 * 3 + 2).also { Native.probe(h, file.path, look.film, look.copy(format = Format.FULL).array(meter = meter), x, y, it) } }

    /** The camera has its own way in; whatever photo was open is gone after it. */
    suspend fun <T> camera(block: (Long) -> T): T = use { open = null; block(it) }

    /** Gives the memory of the last photo back and remembers the compiled shaders for the next start. */
    open suspend fun rest() { if (handle != 0L) use { open = null; Native.saveCache(it); Native.release(it) } }

    /** For the phone report. */
    open suspend fun about(): String = use { Native.about(it) }

    companion object {
        /** Opens an engine. The very first one finds out how this phone calculates right; the other one waits for the answer, or it would go on calculating wrong. */
        @Synchronized private fun first(c: Context): Long { val dir = folder(c); val h = Native.open(dir); if (!File(dir, "verdict").exists()) { val v = Native.check(h); Log.i("Engine", "self-check: $v, ${verdict(c)}"); if (v == 0) (c.applicationContext as? KamcigApp)?.trouble = TROUBLE }; return h }
        const val TROUBLE = "This phone's graphics chip makes mistakes, pictures may look wrong. Please share the phone report at the end of Settings."
        val P3: ColorSpace = ColorSpace.get(ColorSpace.Named.DISPLAY_P3)
        /** The engine reads plain files, so shaders and films are unpacked once per app version. */
        @Synchronized fun folder(c: Context): String {
            val dir = File(c.filesDir, "engine"); val stamp = File(dir, "version"); val version = c.packageManager.getPackageInfo(c.packageName, 0).lastUpdateTime.toString() + " " + Build.FINGERPRINT      // a system update may bring another graphics driver
            if (!stamp.exists() || stamp.readText() != version) {
                dir.deleteRecursively(); Cabinet.renew(); fun copy(path: String) { val inside = c.assets.list(path).orEmpty(); val to = File(dir, path); if (inside.isEmpty()) { to.parentFile!!.mkdirs(); c.assets.open(path).use { i -> to.outputStream().use { i.copyTo(it) } } } else inside.forEach { copy("$path/$it") } }
                copy("spv"); copy("spv11"); copy("check.bin"); copy("library.bin"); copy("stocks"); copy("p3.icc"); copy("p3linear.icc"); stamp.writeText(version)
            }
            return dir.path
        }
        /** What the self-check at the first start found out: the way in use (32 or 16 pixels per block, 100 more = without textures), "right" or "wrong", and how far off each way was. Null before it has run. */
        fun verdict(c: Context): String? = File(c.filesDir, "engine/verdict").takeIf { it.exists() }?.readText()?.trim()
    }
}
