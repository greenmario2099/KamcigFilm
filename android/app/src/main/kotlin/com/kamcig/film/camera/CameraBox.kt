package com.kamcig.film.camera

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.hardware.HardwareBuffer
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata as CM
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureRequest as RQ
import android.hardware.camera2.CaptureResult as RS
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.location.Location
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.core.content.getSystemService
import com.kamcig.film.Darkroom
import com.kamcig.film.Engine
import com.kamcig.film.Films
import com.kamcig.film.Format
import com.kamcig.film.Info
import com.kamcig.film.KamcigApp
import com.kamcig.film.Look
import com.kamcig.film.Native
import com.kamcig.film.Photo
import com.kamcig.film.Picture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

enum class Flash { OFF, ON, TORCH }
enum class Metering(val label: String) { WHOLE("Whole"), CENTRE("Centre"), SPOT("Spot") }

/** What the photographer sets. null means automatic. */
data class Controls(val iso: Int? = null, val time: Long? = null, val focus: Float? = null, val ev: Float = 0f, val lightLock: Boolean = false, val whiteLock: Boolean = false, val flash: Flash = Flash.OFF, val metering: Metering = Metering.WHOLE)
/** What the camera reports back about the last frame. [meter]: stops the picture is away from a normal exposure, before any correction. */
class Report(val iso: Int, val time: Long, val kelvin: Float, val meter: Float, val histogram: FloatArray, val burnt: Float, val black: Float, val focus: Float, val focused: Boolean, val fps: Float)
internal data class Exposure(val time: Long, val iso: Int)
/** A photo is being put together from many frames: [have] of [of] are in. */
class Gathering(val have: Int, val of: Int)
/** How to take a photo in this light: the exposure of one frame, how many of them, and by how many stops each is darker than the viewfinder's. */
internal class Plan(val one: Exposure, val frames: Int, val darker: Float)
/** How far measuring with a polariser has got: [cover] 0 to 1, and what the photographer should do. [done]: the frames are in, now the calculation runs. */
class Measuring(val cover: Float, val hint: String, val done: Boolean = false)

/**
 * The camera. Its only stream is RAW: every viewfinder picture goes through the real film engine, and a photo is simply the next frame of that stream.
 * So the photo looks like the viewfinder, there is no delay, and a long exposure needs no trick beyond setting the stream itself to the long time.
 */
class CameraBox(private val app: KamcigApp) {
    private val manager = app.getSystemService<CameraManager>()!!; private val thread = HandlerThread("camera").apply { start() }; private val handler = Handler(thread.looper); private val executor = Executor { handler.post(it) }
    private val samsung = Build.MANUFACTURER.equals("samsung", true)
    val lenses by lazy { runCatching { Lens.all(manager) }.getOrDefault(emptyList()) }
    var lens by mutableStateOf<Lens?>(null); private set
    var controls by mutableStateOf(Controls()); private set
    var picture by mutableStateOf<Picture?>(null); internal set
    var report by mutableStateOf<Report?>(null); internal set
    var problem by mutableStateOf<String?>(null); internal set
    var spot by mutableStateOf<Offset?>(null); private set              // where focus and light are measured, 0..1 in sensor direction
    var held by mutableStateOf(false); private set                      // focus and light stay as they are after a long press
    var loupe by mutableStateOf<Offset?>(null)                          // real pixels around this point, for focusing by hand
    var saving by mutableIntStateOf(0); private set                     // photos being written
    var exposing by mutableStateOf<Pair<Long, Long>?>(null); private set      // a long exposure is running: start (uptime) and length in ms
    var measuring by mutableStateOf<Measuring?>(null); internal set     // a real polariser is being turned in front of the lens
    var gathering by mutableStateOf<Gathering?>(null); internal set    // a night photo: hold still
    var tilt = 0                                                        // how the phone is held: 0, 90, 180 or 270 degrees clockwise
    var place: Location? = null
    /** The film in the camera, with the choices that belong to it. */
    var look by mutableStateOf(Films[app.settings.film].look.let { if (app.settings.scan) it.asScan(true) else it }.copy(format = app.settings.format))
    val longest get() = lens?.longest(samsung) ?: 0L

    private var device: CameraDevice? = null; private var session: CameraCaptureSession? = null; private var reader: ImageReader? = null; private var wanted = false
    /** Some lenses only measure white balance and lens shading while a normal preview runs next to the RAW pictures (S23 Ultra: ultrawide and front). They get a tiny one nobody looks at. */
    private var side: ImageReader? = null; private val shy = mutableSetOf<String>()
    private val pairs = Pairing<Image, TotalCaptureResult>({ runCatching { it.timestamp }.getOrNull() }) { i, r -> arrived(Shot(i, r)) }
    /** A RAW frame together with the camera's own record of how it was taken. Whoever gets one from [next] has to close it. */
    private inner class Shot(val image: Image, val result: TotalCaptureResult) : AutoCloseable { override fun close() { image.close(); lent.decrementAndGet() } }
    private val newest = Newest<Shot> { it.image.close() }; private val lent = AtomicInteger(0); private val hand = Handover<Shot> { handler.post(it) }      // lent: frames that are being written or measured
    private val bitmaps = arrayOfNulls<Bitmap>(3); private var turn = 0; private val out = FloatArray(264); private var told = 0L; private var seen = 0; private var last = 0L; private var fps = 0f
    /**
     * The look a photo taken now would get. To protect highlights, phones record RAW about a stop darker than a normal picture; films with automatic
     * exposure make up for that. Twilight takes the light as it comes, like AaronFilm, and is only lifted when the phone ran out of light.
     */
    private fun wish(c: Controls, meter: Float) = look.copy(exposure = look.exposure + c.ev + if (look.auto) 0f else max(0f, meter - USUAL))
    /** The same picture from a RAW frame that is darker by [stops]. Films with automatic exposure go by the meter value stored with the photo instead. */
    private fun brighter(l: Look, stops: Float) = if (l.auto) l else l.copy(exposure = l.exposure + stops)
    /** What the meter found. With ISO and time set by hand a fixed value: the picture follows the photographer, and is as bright as automatic exposure at the same values. */
    private fun asked(c: Controls) = if (c.time != null && c.iso != null) USUAL else (gain * 100).roundToInt() / 100f
    /** EXIF orientation a photo taken now would get. The front lens turns the other way. */
    private fun orientation(l: Lens) = when (((if (l.front) l.turn - tilt else l.turn + tilt) + 720) % 360) { 90 -> 6; 180 -> 3; 270 -> 8; else -> 1 }
    /** Light the viewfinder lacks compared with the photo, in stops: long times are shown with a short time and higher ISO, which has a limit. */
    private var missing = 0f
    private var gain = 0f; private var settled = false; private var own: Exposure? = null       // film gain in stops; exposure found by our own meter when only ISO or time is set by hand
    @Volatile private var forced: Exposure? = null                       // exposure of a long picture on its own
    @Volatile private var glow = 0f; @Volatile private var vague = false     // light in the last frame of the viewfinder, in steps of the sensor; its ISO is beyond what the sensor amplifies, so only roughly known
    @Volatile private var flash = MAINS_50                               // time between two flashes of the lamps here, as far as the phone notices them
    @Volatile private var fixed: Exposure? = null; private var darker = 0f     // while frames are gathered: exposure of each, and how many stops less than before that is
    private val one = Mutex(); private var release: Job? = null
    private var spent = 0L; private var since = 0L                      // how long the last hundred preview pictures took, for the log
    internal var trace: ((RS) -> Unit)? = null                          // test programs may look at every record
    internal var spy: ((Int, java.nio.ByteBuffer, Int) -> Unit)? = null  // and at the frames of a night photo

    // ---- opening and closing ----
    fun start(l: Lens? = lens) { handler.post { wanted = true; val next = l ?: lenses.filter { !it.front }.minByOrNull { abs(it.equivalent - 24f) } ?: lenses.firstOrNull(); if (next == null) { problem = "This phone gives apps no RAW pictures, so the camera cannot be used here. Importing DNG files works."; return@post }; if (device == null || next !== lens) { shut(); lens = next; if (controls.focus != null) controls = controls.copy(focus = null); open(next) } } }
    fun stop() { handler.post { wanted = false; shut() } }
    fun end() { stop(); handler.post { thread.quitSafely() } }

    @SuppressLint("MissingPermission") private fun open(l: Lens) = attempt {
        problem = null; settled = false; own = null; told = 0L; seen = 0
        manager.openCamera(l.open, executor, object : CameraDevice.StateCallback() {
            override fun onOpened(d: CameraDevice) { if (!wanted || lens !== l) { d.close(); return }; device = d; session(d, l) }
            override fun onDisconnected(d: CameraDevice) { shut(); problem = "Another app is using the camera." }
            override fun onError(d: CameraDevice, code: Int) { shut(); problem = "The camera stopped (error $code). Tap to start it again." }
        })
    }
    private fun session(d: CameraDevice, l: Lens) = attempt {
        val r = ImageReader.newInstance(l.size.width, l.size.height, ImageFormat.RAW_SENSOR, DEPTH); reader = r; r.setOnImageAvailableListener({ x -> runCatching { x.acquireNextImage() }.getOrNull()?.let { if (x === reader) pairs.picture(it) else it.close() } }, handler)      // a camera that was just closed may still send one
        side = if (l.id in shy) l.small?.let { ImageReader.newInstance(it.width, it.height, ImageFormat.PRIVATE, 3, HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE).apply { setOnImageAvailableListener({ x -> runCatching { x.acquireLatestImage()?.close() } }, handler) } } else null
        val outs = listOfNotNull(r, side).map { OutputConfiguration(it.surface).apply { if (l.id != l.open) setPhysicalCameraId(l.id) } }
        d.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outs, executor, object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(s: CameraCaptureSession) { if (device !== d) { s.close(); return }; session = s; run() }
            override fun onConfigureFailed(s: CameraCaptureSession) { shut(); problem = "This lens does not start." }
        }))
    }
    private fun shut() {
        hand.drop(); forced = null; fixed = null; exposing = null; session = null; runCatching { device?.close() }; device = null
        pairs.clear(); newest.clear(); side?.close(); side = null; val r = reader; reader = null; if (r != null) app.scope.launch(Dispatchers.IO) { while (!newest.idle || lent.get() > 0) delay(5); r.close() }      // photos still being written need their frames
    }
    private inline fun attempt(what: () -> Unit) = try { what() } catch (e: Exception) { Log.w("Camera", e); problem = "The camera did not start: ${e.message}. Tap to try again." }

    // ---- what the stream should do ----
    fun set(c: Controls) { if (measuring != null) return; val l = lens; controls = c.copy(iso = c.iso?.let { if (l != null) it.coerceIn(l.iso) else it }); handler.post { run() } }
    /** Measures focus and light at a point; with [hold] both stay there until released. */
    fun aim(at: Offset?, hold: Boolean = false) { spot = at; held = hold && at != null; release?.cancel(); handler.post { run(if (at != null) CM.CONTROL_AF_TRIGGER_START else CM.CONTROL_AF_TRIGGER_CANCEL) }; if (at != null && !hold) release = app.scope.launch { delay(9000); aim(null) } }

    private fun exposure(): Exposure? { (forced ?: fixed)?.let { return it }; val c = controls; val o = own; return when { c.time != null && c.iso != null -> preview(Exposure(c.time, c.iso)); c.time != null -> preview(Exposure(c.time, o?.iso ?: 400)); c.iso != null -> Exposure(o?.time ?: 16_000_000L, c.iso); else -> null } }
    /** A long time would make the viewfinder crawl: show it with a short time and higher ISO instead. What is still missing is made up in brightness. */
    private fun preview(e: Exposure): Exposure { if (e.time <= SMOOTH) return e; val l = lens ?: return e; return Exposure(SMOOTH, min(l.iso.last.toLong(), e.iso * e.time / SMOOTH).toInt()) }

    /** One picture order for the camera. [e]: exposure by hand, null = the phone's own meter. [still]: a long exposure, for which nothing in the lens may move. */
    private fun order(d: CameraDevice, l: Lens, target: ImageReader, e: Exposure?, trigger: Int = CM.CONTROL_AF_TRIGGER_IDLE, still: Boolean = false, mark: Any? = null): CaptureRequest = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { setTag(mark)
        val c = controls; addTarget(target.surface); side?.let { addTarget(it.surface) }; set(RQ.CONTROL_MODE, CM.CONTROL_MODE_AUTO); if (l.shading) set(RQ.STATISTICS_LENS_SHADING_MAP_MODE, CM.STATISTICS_LENS_SHADING_MAP_MODE_ON); if (l.steady) set(RQ.LENS_OPTICAL_STABILIZATION_MODE, if (still) CM.LENS_OPTICAL_STABILIZATION_MODE_OFF else CM.LENS_OPTICAL_STABILIZATION_MODE_ON)
        if (e != null && l.manual) { set(RQ.CONTROL_AE_MODE, CM.CONTROL_AE_MODE_OFF); set(RQ.SENSOR_EXPOSURE_TIME, e.time); set(RQ.SENSOR_SENSITIVITY, e.iso.coerceIn(l.iso)); set(RQ.SENSOR_FRAME_DURATION, max(e.time, 33_333_333L)); set(RQ.FLASH_MODE, if (c.flash == Flash.TORCH) CM.FLASH_MODE_TORCH else CM.FLASH_MODE_OFF) }
        else { set(RQ.CONTROL_AE_MODE, if (c.flash == Flash.ON && forced == null) CM.CONTROL_AE_MODE_ON_ALWAYS_FLASH else CM.CONTROL_AE_MODE_ON); set(RQ.CONTROL_AE_LOCK, c.lightLock || held); l.rates?.let { set(RQ.CONTROL_AE_TARGET_FPS_RANGE, it) }; if (c.flash == Flash.TORCH) set(RQ.FLASH_MODE, CM.FLASH_MODE_TORCH)
            spot?.let { if (l.lightRegions > 0) set(RQ.CONTROL_AE_REGIONS, arrayOf(area(l, it, .12f))) } }
        set(RQ.CONTROL_AWB_MODE, CM.CONTROL_AWB_MODE_AUTO); val same = still || fixed != null; set(RQ.CONTROL_AWB_LOCK, c.whiteLock || same)
        val at = c.focus ?: report?.focus?.takeIf { same && l.nearest > 0 }
        if (at != null) { set(RQ.CONTROL_AF_MODE, CM.CONTROL_AF_MODE_OFF); set(RQ.LENS_FOCUS_DISTANCE, at) }
        else { set(RQ.CONTROL_AF_MODE, (if (spot != null) CM.CONTROL_AF_MODE_AUTO else CM.CONTROL_AF_MODE_CONTINUOUS_PICTURE).takeIf { it in l.focusModes } ?: CM.CONTROL_AF_MODE_OFF); spot?.let { if (l.focusRegions > 0) set(RQ.CONTROL_AF_REGIONS, arrayOf(area(l, it, .08f))) }; set(RQ.CONTROL_AF_TRIGGER, trigger) }
    }.build()
    private fun run(focus: Int = CM.CONTROL_AF_TRIGGER_IDLE) {
        val s = session ?: return; val d = device ?: return; val l = lens ?: return; val target = reader ?: return; val e = exposure()
        attempt { s.setRepeatingRequest(order(d, l, target, e, still = forced != null), listener, handler); if (focus != CM.CONTROL_AF_TRIGGER_IDLE && controls.focus == null) s.capture(order(d, l, target, e, focus), listener, handler) }
    }
    private fun area(l: Lens, at: Offset, share: Float): MeteringRectangle { val a = l.array; val w = (a.width() * share).toInt(); val h = (a.height() * share * a.width() / a.height()).toInt(); return MeteringRectangle((a.width() * at.x - w / 2).toInt().coerceIn(0, a.width() - w), (a.height() * at.y - h / 2).toInt().coerceIn(0, a.height() - h), w, h, MeteringRectangle.METERING_WEIGHT_MAX) }

    // ---- frames ----
    private val listener = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(s: CameraCaptureSession, q: CaptureRequest, r: TotalCaptureResult) { val t = record(r)[RS.SENSOR_TIMESTAMP] ?: return; trace?.invoke(record(r)); pairs.record(t, r) }
        override fun onCaptureFailed(s: CameraCaptureSession, q: CaptureRequest, f: CaptureFailure) { Log.w("Camera", "frame lost: ${f.reason}") }
    }
    /** The part of the record that belongs to the lens in use. */
    private fun record(r: TotalCaptureResult): RS { val l = lens; return if (l != null && l.id != l.open) r.of(l.id) ?: r else r }
    /** The record of one lens in a group. */
    @Suppress("DEPRECATION") private fun TotalCaptureResult.of(id: String): RS? = if (Build.VERSION.SDK_INT >= 31) physicalCameraTotalResults[id] else physicalCameraResults[id]

    private fun arrived(s: Shot) {
        lent.incrementAndGet(); if (hand.offer(s)) return; lent.decrementAndGet()
        if (forced != null) { s.image.close(); return }; if (!newest.offer(s)) return                   // the engine is still at the last one, this one is next
        app.scope.launch(Dispatchers.Default) { var x: Shot? = s; while (x != null) { try { show(x) } catch (e: Exception) { Log.w("Camera", "viewfinder", e); problem = "The viewfinder stopped: ${e.message}" } finally { x.image.close() }; x = newest.next() } }
    }

    private suspend fun show(s: Shot) {
        val l = lens ?: return; val r = record(s.result); val c = controls; val plane = s.image.planes[0]; val stated = r[RS.SENSOR_SENSITIVITY] ?: 100; val iso = l.real(stated); val time = r[RS.SENSOR_EXPOSURE_TIME] ?: 0L
        val window = View.window(l.size.width, l.size.height, look.format, loupe); val bin = if (loupe != null) 1 else 4; val w = window[2] / bin; val h = window[3] / bin; val old = bitmaps[turn]; val b = old?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888, false, Engine.P3).also { bitmaps[turn] = it }; turn = (turn + 1) % 3
        // what the wanted exposure would add over the one the viewfinder uses
        missing = if (c.time != null) log2(max(1.0, c.time.toDouble() * (c.iso ?: own?.iso ?: iso) / (max(1L, time).toDouble() * iso))).toFloat() else 0f
        val byHand = c.time != null && c.iso != null; val dim = if (fixed != null) darker else 0f; val meter = asked(c) + dim; val how = brighter(wish(c, asked(c)), dim).let { if (byHand) it.copy(exposure = it.exposure + missing) else it }
        // Metering areas as Nikon publishes them for its cameras: centre-weighted 75 % on a circle of 12 mm, which is 13 % of the frame (the negative height tells film_meter so); spot 4 mm, 1.5 %
        val aids = (if (app.settings.zebra) 1 else 0) or (if (app.settings.peaking && c.focus != null) 2 else 0); val at = spot; val part = when { at != null -> floatArrayOf(at.x - .06f, at.y - .08f, .12f, .16f); c.metering == Metering.CENTRE -> floatArrayOf(.32f, .32f, .36f, -.36f); c.metering == Metering.SPOT -> floatArrayOf(.44f, .44f, .12f, .12f); else -> FloatArray(4) }
        val map = if (l.corrected) null else r[RS.STATISTICS_LENS_SHADING_CORRECTION_MAP]; val shading = map?.let { FloatArray(it.gainFactorCount).also { f -> it.copyGainFactors(f, 0) } }
        val facts = frame(l, r, iso, time); if (seen++ in intArrayOf(0, 40)) Log.i("Camera", "frame $seen gains ${r[RS.COLOR_CORRECTION_GAINS]} awb ${r[RS.CONTROL_AWB_STATE]} ae ${r[RS.CONTROL_AE_STATE]} boost ${r[RS.CONTROL_POST_RAW_SENSITIVITY_BOOST]} iso $iso lens ${l.id} of ${l.open}: ${l.size}, stride ${plane.rowStride}, colours ${l.ints.toList()}, neutral ${facts.take(3)}, black ${facts.slice(3..6)}, white ${facts[7]}, noise ${facts.slice(8..13)}, shading ${map?.columnCount} x ${map?.rowCount}, longest ${l.longest(samsung) / 1e9} s, by hand ${l.still / 1e6} ms, real ISO up to ${l.realIso}, light ${l.grasp}, pictures per second ${l.rates} of ${l.c[android.hardware.camera2.CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES]?.toList()}")
        val from = System.nanoTime(); app.quick.camera { e -> val stock = com.kamcig.film.Cabinet.stock(how); if (told != e) { Native.lens(e, l.ints, l.matrices, android.os.Build.MODEL, l.focal); told = e }; Native.frame(e, plane.buffer, plane.rowStride, facts, shading, map?.columnCount ?: 0, map?.rowCount ?: 0, bin, window, part, stock, how.array(meter = meter), b, aids, PEAK, out) }
        spent += System.nanoTime() - from; if (seen % 100 == 0) { val now = System.nanoTime(); Log.i("Camera", "preview: ${spent / 100 / 100_000 / 10f} ms per picture, ${1000_000_000_000L / (now - since) / 10f} pictures per second"); spent = 0; since = now }
        if (seen == 4 && r.neutral() == null && l.small != null && shy.add(l.id)) handler.post { if (lens === l && wanted) { shut(); open(l) } }
        r[RS.STATISTICS_SCENE_FLICKER]?.let { flash = if (it == CM.STATISTICS_SCENE_FLICKER_60HZ) MAINS_60 else MAINS_50 }
        if (fixed == null) { glow = out[263]; vague = !l.cut && stated > l.realIso }
        val asks = out[261].takeIf { it.isFinite() } ?: 0f                  // stops this frame is short of a normal exposure
        val lift = min(asks, deepest(if (!l.manual || (c.time ?: 0L) > SMOOTH) 1 else app.settings.frames.takeIf { it > 0 } ?: MOST))
        if (!c.lightLock && !held && fixed == null) { gain = if (settled) gain + (lift - gain) * .25f else lift; settled = true }
        if ((c.time == null) != (c.iso == null) && forced == null && fixed == null) follow(l, c, iso, time, asks)
        if (seen % 40 == 0) Log.i("Camera", "lens ${l.id}: short of normal by $asks stops, burnt ${out.slice(256..258)}, $fps pictures/s, ISO $iso, ${time / 1e6} ms")
        val now = SystemClock.elapsedRealtime(); fps = if (last == 0L) 0f else fps * .9f + 100f / max(1L, now - last); last = now
        report = Report(iso, time, out[262], USUAL - asks + (if (byHand) missing else 0f), out.copyOf(256), max(out[256], max(out[257], out[258])), out[259], r[RS.LENS_FOCUS_DISTANCE] ?: 0f, r[RS.CONTROL_AF_STATE].let { it == CM.CONTROL_AF_STATE_FOCUSED_LOCKED || it == CM.CONTROL_AF_STATE_PASSIVE_FOCUSED }, fps)
        picture = Picture(b, Info(window[2], window[3], when ((l.turn + 360) % 360) { 90 -> 6; 180 -> 3; 270 -> 8; else -> 1 }, out[262], iso, time / 1e9f, l.aperture, l.focal, 0f, 0f, "", ""))
    }
    /** ISO or time is set by hand: finds the other one from the light in the picture, aiming where the phone's own meter aims. */
    private fun follow(l: Lens, c: Controls, iso: Int, time: Long, asks: Float) {
        val off = asks - USUAL; if (abs(off) < .12f && own != null) return; val light = iso.toDouble() * time * 2.0.pow(off * .6)
        val next = if (c.time != null) Exposure(c.time, (light / min(c.time, SMOOTH)).coerceIn(l.iso.first.toDouble(), l.iso.last.toDouble()).roundToInt().let { if (c.time > SMOOTH) max(l.iso.first, (it.toLong() * SMOOTH / c.time).toInt()) else it }) else Exposure((light / iso).coerceIn(l.time.first.toDouble(), HANDHELD).toLong(), iso)
        if (own?.let { it.iso == next.iso && it.time == next.time } != true) { own = next; handler.post { run() } }
    }
    /** The camera's idea of what is white, or null while it has none. */
    private fun RS.neutral() = this[RS.SENSOR_NEUTRAL_COLOR_POINT]?.let { p -> FloatArray(3) { p[it].toFloat() } }?.takeIf { p -> p.all { it.isFinite() && it > 0 } }
    private fun frame(l: Lens, r: RS, iso: Int, time: Long): FloatArray {
        val n = r.neutral() ?: floatArrayOf(.55f, 1f, .57f); val b = r[RS.SENSOR_DYNAMIC_BLACK_LEVEL] ?: l.black; val white = (r[RS.SENSOR_DYNAMIC_WHITE_LEVEL]?.toFloat() ?: l.white); val p = r[RS.SENSOR_NOISE_PROFILE]; val noise = FloatArray(6)
        if (p != null && p.size >= 3) { val pick = if (p.size >= 4) intArrayOf(0, 1, 3) else intArrayOf(0, 1, 2); val q = iso.toFloat() / (r[RS.SENSOR_SENSITIVITY] ?: iso).coerceAtLeast(1)      // stated for the stated ISO
            pick.forEachIndexed { k, i -> noise[2 * k] = p[i].first.toFloat() * q; noise[2 * k + 1] = p[i].second.toFloat() * q * q } }
        return floatArrayOf(n[0], n[1], n[2], b[0], b[1], b[2], b[3], white, *noise, iso.toFloat(), time / 1e9f, orientation(l).toFloat())
    }

    // ---- taking photos ----
    /** Takes [count] photos in a row, or a bracket when [spread] is not 0: normal, darker and brighter by that many stops. Returns when the frames are caught; saving goes on in the background. Without [merge] always from one frame: a burst is about the moment. */
    suspend fun shoot(count: Int = 1, spread: Float = 0f, merge: Boolean = true, onCaught: () -> Unit = {}) = one.withLock {
        val l = lens ?: return@withLock; val c = controls; val now = report; val lack = if (c.time != null && c.iso != null) log2(c.iso.toFloat() / l.real(c.iso)) else 0f       // ISO set by hand that the phone only states: made up for in brightness
        val meter = asked(c) - (if (c.time != null && c.iso == null) missing else 0f) + lack; val how = brighter(wish(c, meter - lack), lack)
        val base = if (c.time != null) Exposure(c.time, c.iso ?: own?.iso ?: now?.iso ?: 100) else if (now != null) Exposure(now.time, now.iso) else return@withLock
        val plan = plan().takeIf { merge && it.frames > 1 }
        try {
            if (spread != 0f) for (i in 0 until count) { val step = ((i + 1) / 2) * (if (i % 2 == 1) -1 else 1) * spread; val e = shift(l, base, step); val s = exact(e); onCaught(); keep(s, how, meter, "_${"%+.1f".format(step)}") }
            else if (c.time != null && c.time > SMOOTH) repeat(count) { val s = exact(base); onCaught(); keep(s, how, meter, "") }
            else if (c.flash == Flash.ON && c.iso == null && c.time == null) { val s = flash(); onCaught(); keep(s, look.copy(exposure = look.exposure + c.ev, auto = true), null, "") }
            else if (count == 1 && plan?.let { p -> gather(l, p, onCaught)?.let { keep(it, brighter(how, it.darker), meter + it.darker) } } != null) Unit
            else repeat(count) { val from = SystemClock.elapsedRealtimeNanos() - 90_000_000L; val s = next(3000, "The camera sent no picture. Try again.") { (record(it)[RS.SENSOR_TIMESTAMP] ?: 0L) >= from || !realtime(l) }; onCaught(); keep(s, how, meter, "") }
        } finally { if (forced != null) { forced = null; exposing = null; handler.post { run() } } }
    }
    /** What the next photo will be made of. */
    internal fun plan(): Plan { val l = lens; val r = report; val c = controls; return if (l == null || r == null || !l.manual) Plan(Exposure(0, 0), 1, 0f) else plan(Exposure(r.time, r.iso), (asked(c) - USUAL).coerceAtLeast(0f), c, app.settings.frames, l.still, l.iso.first..max(l.iso.first, l.realIso), l.grasp, flash) }

    // ---- many frames for one photo ----
    /** [darker]: stops these frames hold less light than the viewfinder's. */
    private class Merged(val native: Long, val lens: Lens, val result: TotalCaptureResult, val turned: Int, val where: Location?, val work: Job, val darker: Float)
    private val table = Mutex()                                             // one night photo is put together at a time
    /** Frames that fit into the free memory while they wait to be worked in. */
    private fun room(l: Lens): Int { if (l.size.width.toLong() * l.size.height > 17_000_000) return 0; val m = ActivityManager.MemoryInfo(); app.getSystemService(ActivityManager::class.java).getMemoryInfo(m); return ((m.availMem - m.threshold - SPARE) / (l.size.width * l.size.height * 2L)).coerceIn(0L, 16L).toInt() }
    /**
     * Gathers the frames of a night photo; engine/host/merge.h puts them together. That takes longer than catching them, so they wait in memory: nobody has to hold still
     * for the arithmetic, and little changes between them. One frame decides what everything looks like: the sharpest of the first three, because pressing the shutter shakes the phone. Returns null if there is no memory, then a single frame has to do.
     */
    private suspend fun gather(l: Lens, p: Plan, onCaught: () -> Unit): Merged? {
        val room = room(l); if (room < 2) return null; val native = Native.nightNew(l.ints.copyOf(6), floatArrayOf(*l.black, l.white, 0f, 0f, l.reach)); if (native == 0L) return null
        val queue = Channel<Long>(room, onUndeliveredElement = Native::nightDrop); val began = SystemClock.elapsedRealtime(); var first: TotalCaptureResult? = null; var turned = 1; var where: Location? = null; var level: Exposure? = null; val lit = glow; val guess = vague
        val work = app.scope.launch(Dispatchers.Default) { table.withLock { val from = SystemClock.elapsedRealtime(); val n = sharpestFirst(queue, FIRST, { Native.nightSharp(native, it) }, Native::nightDrop) { Native.nightAdd(native, it) }; Log.i("Camera", "night: $n frames of ${p.one}, ready ${SystemClock.elapsedRealtime() - began} ms after the press, ${SystemClock.elapsedRealtime() - from} ms of work, room for $room") } }
        var kept = false; try {
            gathering = Gathering(0, p.frames); darker = p.darker; fixed = p.one; handler.post { run() }
            for (k in 0 until p.frames) {
                val s = try { next(p.one.time / 1_000_000 * 3 + 2500, "The camera changed its exposure. Try again.") { r -> r.request[RQ.SENSOR_EXPOSURE_TIME] == p.one.time && r.request[RQ.SENSOR_SENSITIVITY] == p.one.iso && exposed(r).let { x -> level.let { it == null || (abs(x.time - it.time) <= it.time / 100 && x.iso == it.iso) } } } }
                    catch (e: IllegalStateException) { if (k < 2) throw e else break }                                         // some frames are better than none
                if (k == 0) record(s.result)[RS.SENSOR_NOISE_PROFILE]?.let { n -> Native.nightState(native, n.map { it.first }.average().toFloat(), n.map { it.second }.average().toFloat(), android.os.Build.MODEL, l.focal, l.real(exposed(s.result).iso).toFloat()) }
                val held = s.use { val x = it.image.planes[0]; withContext(Dispatchers.Default) { spy?.invoke(k, x.buffer, x.rowStride); Native.nightHold(native, x.buffer, x.rowStride).also { h -> if (h != 0L) queue.send(h) } } }; if (held == 0L) break      // from here on the queue sees to it
                if (first == null) { first = s.result; level = exposed(s.result); turned = orientation(l); where = place }; gathering = Gathering(k + 1, p.frames)
            }
            val r = first ?: return null; queue.close(); kept = true; val dim = if (guess) compare(lit, Native.nightLight(native), p.darker) else p.darker; if (guess) Log.i("Camera", "night: $lit steps of light in the viewfinder, ${Native.nightLight(native)} now: darker by $dim stops, stated ${p.darker}"); return Merged(native, l, r, turned, where, work, dim)
        } finally { fixed = null; gathering = null; handler.post { run() }; if (kept) onCaught() else { queue.cancel(); work.invokeOnCompletion { Native.nightFree(native) } } }
    }
    private fun keep(m: Merged, how: Look, meter: Float) { val report = FloatArray(3)
        store(m.lens, m.result, m.turned, m.where, how, meter, "", { m.work.invokeOnCompletion { Native.nightFree(m.native) } }, { report[2].roundToInt().coerceAtLeast(1).let { n -> if (n == 1) "1 frame" else "$n frames" } }) { part -> m.work.join()
            fun put(scale: Int, base: Int) { val b = Native.nightFinish(m.native, scale, base, report) ?: throw IOException("the phone has too little free memory"); write(part, m.lens, m.result, m.turned, m.where) { writeByteBuffer(it, m.lens.size, b, 0) } }
            val add = if (m.lens.cut) BELOW else 0; val fine = finest(m.lens.white + add); put(fine, add * fine); if (!Native.finer(part.path, fine, add * fine, report[0], report[1])) put(1, 0) } }                                      // a file whose levels cannot be changed gets the sensor's own steps
    private fun write(part: File, l: Lens, r: TotalCaptureResult, turned: Int, where: Location?, put: DngCreator.(OutputStream) -> Unit) = DngCreator(l.c, if (l.id != l.open) r.of(l.id) ?: r else r).use { d -> d.setOrientation(turned); where?.let(d::setLocation); part.outputStream().buffered(1 shl 20).use { d.put(it) } }
    private fun realtime(l: Lens) = l.c[android.hardware.camera2.CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE] == CM.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME
    /** The same light plus [step] stops, by time as long as the phone allows it, then by ISO. */
    private fun shift(l: Lens, e: Exposure, step: Float): Exposure { val t = (e.time * 2.0.pow(step.toDouble())); val time = t.coerceIn(l.time.first.toDouble(), l.longest(samsung).toDouble()); return Exposure(time.toLong(), (e.iso * t / time).coerceIn(l.iso.first.toDouble(), l.iso.last.toDouble()).roundToInt()) }

    /** Lenses that ignore a single long picture and need the whole stream at that time. None on the S23 Ultra. */
    private val stubborn = mutableSetOf<String>()
    /**
     * Takes a picture with exactly this exposure. One long picture between the normal ones is best: the viewfinder is back at once. Should a phone quietly
     * shorten it, the whole stream is set to the long time instead, which costs a few more of them. The sensor's own record decides which it was.
     */
    private suspend fun exact(e: Exposure): Shot {
        val id = lens?.id ?: throw IllegalStateException("The camera is not ready."); val ms = e.time / 1_000_000; forced = e; if (ms > 200) exposing = SystemClock.uptimeMillis() to ms; fun right(r: TotalCaptureResult) = (record(r)[RS.SENSOR_EXPOSURE_TIME] ?: 0L).let { it > e.time * .93 && it < e.time * 1.07 }
        val refused = "The camera refused ${Darkroom.shutter(e.time / 1e9)}. Try a shorter time."
        try {
            if (id !in stubborn) {
                val mark = Any(); val s = next(ms + 6000, refused, { val s = session; val d = device; val l = lens; val t = reader; if (s != null && d != null && l != null && t != null) attempt { s.capture(order(d, l, t, e, still = true, mark = mark), listener, handler) } }) { it.request.tag === mark }
                if (right(s.result)) return s; s.close(); stubborn += id
            }
            if (ms > 200) exposing = SystemClock.uptimeMillis() to ms; return next(ms * 3 + 4000, refused, { run() }, ::right)
        } catch (x: CancellationException) { handler.post { runCatching { session?.abortCaptures() } }; throw x }      // stopped by the photographer: do not let the sensor finish 30 seconds
    }
    private suspend fun flash(): Shot {
        handler.post { val s = session ?: return@post; val d = device ?: return@post; attempt { s.capture(d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(reader!!.surface); side?.let { addTarget(it.surface) }; set(RQ.CONTROL_AE_MODE, CM.CONTROL_AE_MODE_ON_ALWAYS_FLASH); set(RQ.CONTROL_AE_PRECAPTURE_TRIGGER, CM.CONTROL_AE_PRECAPTURE_TRIGGER_START) }.build(), listener, handler) } }
        delay(700); return next(4000, "The flash did not fire. Try again.", { val s = session; val d = device; if (s != null && d != null) attempt { s.capture(d.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply { addTarget(reader!!.surface); side?.let { addTarget(it.surface) }; set(RQ.CONTROL_AE_MODE, CM.CONTROL_AE_MODE_ON_ALWAYS_FLASH); if (lens?.shading == true) set(RQ.STATISTICS_LENS_SHADING_MAP_MODE, CM.STATISTICS_LENS_SHADING_MAP_MODE_ON) }.build(), listener, handler) } }) { record(it)[RS.FLASH_STATE] == CM.FLASH_STATE_FIRED }
    }
    /** The next frame whose record [fits]. [start] may order it. */
    private suspend fun next(patience: Long, complaint: String, start: () -> Unit = {}, fits: (TotalCaptureResult) -> Boolean) = hand.next(patience, complaint, start) { fits(it.result) }

    /** Writes the original with everything the camera knows about it, then lets the darkroom take over. */
    private fun keep(s: Shot, how: Look, meter: Float?, note: String) { val l = lens ?: return s.close(); val turned = orientation(l); val where = place; var open = true; fun close() { if (open) { open = false; s.close() } }
        store(l, s.result, turned, where, how, meter, note, ::close) { part -> try { write(part, l, s.result, turned, where) { writeImage(it, s.image) } } finally { close() } } }
    /** [put] fills the file, [free] gives back what it needed for that, in any case. */
    private fun store(l: Lens, r: TotalCaptureResult, turned: Int, where: Location?, how: Look, meter: Float?, note: String, free: () -> Unit, more: () -> String = { "" }, put: suspend (File) -> Unit) {
        val taken = System.currentTimeMillis(); saving++
        app.scope.launch { var message: String? = null
            try { withContext(Dispatchers.IO) {
                val part = app.library.draft(); try { put(part) } catch (e: Throwable) { part.delete(); throw e } finally { free() }
                val x = exposed(r); val i = Info(l.size.width, l.size.height, 1, 0f, x.iso, x.time / 1e9f, l.aperture, l.focal, 0f, 0f, "", "")
                val p = app.library.add(part, "Film$note", taken, how, listOf(Darkroom.describe(i), more()).filter { it.isNotEmpty() }.joinToString(" · "), meter); app.fresh++; if (app.settings.autoDevelop) app.darkroom.develop(listOf(p.id)); app.darkroom.thumb(p); app.fresh++
            } } catch (e: Exception) { Log.w("Camera", "save", e); message = if (app.library.free < 60_000_000) "Not saved: the phone's storage is full." else "Not saved: ${e.message}" } finally { saving-- }
            message?.let { problem = it } }
    }
    fun forget() { problem = null }

    // ---- measuring with a polariser ----
    /**
     * The photographer turns a polariser in front of the lens while light, colour and focus stay as they are. The frames tell the filter's angle and with it the
     * polarisation of every spot. Returns the new photo, or throws with a hint for the next try.
     */
    suspend fun measure(): Photo = one.withLock {
        val l = lens; val now = report; if (l == null || now == null || !l.manual) throw IllegalStateException("The camera is not ready.")
        val before = controls; val e = darker(Exposure(now.time, now.iso), before, l.iso, l.time); val plain = asked(before) + if (before.time != null && before.iso != null) missing else 0f; val dim = log2(now.time.toDouble() * now.iso / (e.time.toDouble() * e.iso)).toFloat(); val meter = plain + dim; val how = brighter(wish(before, plain), dim)
        var native = 0L; var best: TotalCaptureResult? = null; var turned = 1; var where: Location? = null; var level: Exposure? = null
        try {
            measuring = Measuring(0f, "Turn the filter slowly"); controls = before.copy(iso = e.iso, time = e.time, focus = before.focus ?: now.focus.takeIf { l.nearest > 0 }, whiteLock = true); handler.post { run() }
            delay(400); val start = SystemClock.elapsedRealtime(); var news = start; val told = FloatArray(3); var cover = 0f                  // frames ordered earlier have to pass first
            while (cover < 1f) {
                val t = SystemClock.elapsedRealtime(); val gone = t - start; if (gone > PATIENCE || (cover >= ENOUGH && t - news > 1500)) break
                val s = next(4000, "The camera changed its exposure while measuring. Try again.") { r -> r.request[RQ.SENSOR_EXPOSURE_TIME] == e.time && r.request[RQ.SENSOR_SENSITIVITY] == e.iso && exposed(r).let { x -> level.let { it == null || (abs(x.time - it.time) <= it.time / 100 && x.iso == it.iso) } } }
                try {
                    level = level ?: exposed(s.result); withContext(Dispatchers.Default) {
                        if (native == 0L) { val x = record(s.result); native = Native.measureNew(l.ints.copyOf(6), floatArrayOf(*(x[RS.SENSOR_DYNAMIC_BLACK_LEVEL] ?: l.black), x[RS.SENSOR_DYNAMIC_WHITE_LEVEL]?.toFloat() ?: l.white)); if (native == 0L) throw IllegalStateException("The phone has too little free memory for measuring.") }
                        val p = s.image.planes[0]; Native.measureAdd(native, p.buffer, p.rowStride, told)
                    }
                    if (told[2] > 0) { best = s.result; turned = orientation(l); where = place }                                                   // this frame will be the photo, unless a better one comes
                } finally { s.close() }
                if (told[0] > cover) { cover = told[0]; news = SystemClock.elapsedRealtime() }; measuring = Measuring(cover, hint(cover, told[1].toInt(), gone))
            }
            measuring = Measuring(cover, "Calculating", true); val r = best ?: throw IllegalStateException("The camera sent no picture. Try again.")
            withContext(Dispatchers.IO) {
                val part = app.library.draft(); val pol = File(part.path.removeSuffix(".dng.part") + ".pol.part")
                try {
                    Native.measureSolve(native, pol.path)?.let { throw IllegalStateException(it) }
                    write(part, l, r, turned, where) { writeByteBuffer(it, l.size, Native.measurePhoto(native), 0) }
                    val x = exposed(r); val i = Info(l.size.width, l.size.height, 1, 0f, x.iso, x.time / 1e9f, l.aperture, l.focal, 0f, 0f, "", "")
                    app.library.add(part, "Film, measured", System.currentTimeMillis(), how, Darkroom.describe(i), meter, pol)
                } catch (x: Throwable) { part.delete(); pol.delete(); throw x }
            }.also { p -> app.fresh++; app.scope.launch { withContext(Dispatchers.IO) { app.darkroom.thumb(p) }; app.fresh++ } }
        } finally { measuring = null; if (native != 0L) Native.measureFree(native); controls = before; handler.post { run() } }
    }
    private fun exposed(r: TotalCaptureResult) = record(r).let { Exposure(it[RS.SENSOR_EXPOSURE_TIME] ?: 0L, (it[RS.SENSOR_SENSITIVITY] ?: 0).let { i -> lens?.real(i) ?: i }) }

    companion object {
        private const val HEADROOM = .5                                     // stops kept free while a polariser is turned
        private const val PATIENCE = 30_000L                                // longest measurement, in ms
        private const val ENOUGH = .9f                                      // of the turn; the same as in measure.h
        private const val DEPTH = 7                                         // frames in flight; each takes 24 MB
        private const val SMOOTH = 66_000_000L                              // longest time that still gives a usable viewfinder
        private const val HANDHELD = 100_000_000.0
        private const val USUAL = 1.2f                                      // stops a RAW frame of the phone's own meter is short of a normal exposure
        private const val PEAK = 14f
        private const val SPARE = 400_000_000L                              // memory that stays free while frames wait; merging itself takes a quarter of it
        /** Most the film is lifted by itself. In darkness there is only noise left to brighten. Of that, [frames] merged have less, by half their number in stops: no photo gets noisier than one frame at 3 stops. */
        internal fun deepest(frames: Int) = USUAL + 3f + log2(frames.coerceAtLeast(1).toFloat()) / 2
        /**
         * The exposure for measuring: half a stop darker than [now], because turned the right way a filter lets much more of the sky's light through. ISO goes down
         * first: lamps flicker, and the phone picks times that fit them. What the photographer has set by hand in [c] stays.
         */
        internal fun darker(now: Exposure, c: Controls, iso: IntRange, time: LongRange): Exposure {
            if (c.iso != null && c.time != null) return now; val light = now.time.toDouble() * now.iso * 2.0.pow(-HEADROOM); val i = if (c.iso != null) now.iso else (now.iso * 2.0.pow(-HEADROOM)).roundToInt().coerceIn(iso)
            return Exposure(if (c.time != null) now.time else (light / i).toLong().coerceIn(time.first, SMOOTH), i)
        }
        /** Stops by which a frame with [now] steps of light is darker than one with [before]. In pitch darkness both are hardly more than an error in black: then [stated] has to do. */
        internal fun compare(before: Float, now: Float, stated: Float) = if (before < 2 || now < 2) stated else log2(before / now).coerceIn(-4f, 4f)
        private const val FIRST = 3                                         // frames among which the sharpest is chosen
        /** Hands on what comes out of [queue], the [sharp]est of the first [among] before all others. Returns how many. Whatever is not handed on is [drop]ped, even when the photographer has left. */
        internal suspend fun <T> sharpestFirst(queue: ReceiveChannel<T>, among: Int, sharp: (T) -> Float, drop: (T) -> Unit, use: (T) -> Unit): Int {
            val wait = ArrayDeque<T>(); var n = 0; fun go() { while (wait.isNotEmpty()) { use(wait.removeFirst()); n++ } }
            try { for (x in queue) { wait += x; if (n == 0 && wait.size < among) continue; if (n == 0) wait.maxByOrNull(sharp)?.let { wait.remove(it); wait.addFirst(it) }; go() }
                if (n == 0) wait.maxByOrNull(sharp)?.let { wait.remove(it); wait.addFirst(it) }; go() } finally { while (wait.isNotEmpty()) drop(wait.removeFirst()) }
            return n
        }
        private const val BELOW = 64                                        // steps kept free below black where the sensor itself has none
        /** Merged photos have finer steps than the sensor: sixteenths, or as many as still fit into the 16 bits of a RAW file. */
        internal fun finest(white: Float) = (65535 / white.coerceAtLeast(1f)).toInt().coerceIn(1, 16)
        private const val MOST = 12                                         // frames the app takes by itself; more would keep people waiting
        private const val CLEAN = 125.0                                     // ISO at which the S23 Ultra's main lens shows no noise worth mentioning: merged frames together aim for that
        private const val BRIEF = 30_000_000L                               // frames of a night photo need not be shorter
        private const val MAINS_50 = 10_000_000L                            // lamps flash twice per wave of the mains: 100 times a second in most countries,
        private const val MAINS_60 = 8_333_333L                             // 120 times in some
        /**
         * Only a whole number of a lamp's flashes is equally bright in every frame. Otherwise brightness swings by up to 8 %, merging takes that for movement, and two or three times
         * as much noise stays (results/evidence/night.txt). The next longer whole number, or the last one that a hand still holds.
         */
        internal fun flashes(time: Double, longest: Double, flash: Long): Long { val n = ceil(time / flash - .02); return (if (time < flash) time else if (n * flash <= longest) n * flash else floor(longest / flash) * flash).toLong().coerceAtLeast(1) }
        private const val WORTH = 4.0                                       // below 4 times that noise (ISO 450 at 1/30 s, or 500 by hand) one frame is good enough
        /**
         * The brightness of a photo stays what the viewfinder shows; only the way to it changes: many frames gather the light, so each needs less of it. They are as short as
         * [MOST] of them allow, because people walk and hands shake, and never longer than a hand holds still ([still]). What ISO cannot do is made up in brightness.
         * [lift]: stops the phone's own exposure falls short. [grasp]: how much light the lens catches, see [Lens.grasp]. [choice]: frames asked for by the photographer,
         * 0 = by the light. What is set by hand in [c] stays.
         */
        internal fun plan(now: Exposure, lift: Float, c: Controls, choice: Int, still: Long, iso: IntRange, grasp: Float, flash: Long = MAINS_50): Plan {
            val light = now.time.toDouble() * now.iso; val byHand = c.time != null || c.iso != null; if (light <= 0 || (c.time != null && c.time > SMOOTH)) return Plan(now, 1, 0f)      // a long time set by hand is a long exposure on purpose
            val whole = light * 2.0.pow(lift.toDouble()) * (25.0 / grasp.coerceIn(2f, 60f)) / CLEAN                                // ns of light this scene needs in all
            if (choice == 1 || (choice == 0 && whole < WORTH * (if (byHand) now.time else BRIEF))) return Plan(now, 1, 0f)
            val most = if (choice > 0) choice else MOST; val longest = min(still.toDouble(), light / iso.first)
            val time = if (byHand) now.time else (whole / (most - 1)).coerceAtLeast(min(now.time, BRIEF).toDouble()).coerceAtMost(longest).let { flashes(it, longest, flash) }; val i = if (byHand) now.iso else (light / time).roundToInt().coerceIn(iso)
            return Plan(Exposure(time, i), if (choice > 0) choice else ceil(whole / time + 1).toInt().coerceIn(2, MOST), log2(light / (time.toDouble() * i)).toFloat())
        }
        /** What to tell someone who turns a filter: [cover] of the turn is done, [kept] frames differed from each other, [gone] ms have passed. */
        internal fun hint(cover: Float, kept: Int, gone: Long) = when { cover > .75f -> "Almost there"; kept < 3 && gone > 2500 -> "Nothing changes yet. Is the filter in front of this lens?"; cover <= 0f && gone > 7000 -> "No effect. Try the filter the other way round"; else -> "Turn the filter slowly" }
    }
}
