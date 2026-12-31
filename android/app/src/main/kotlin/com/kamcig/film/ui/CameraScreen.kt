package com.kamcig.film.ui

import androidx.core.location.LocationManagerCompat
import android.annotation.SuppressLint
import android.graphics.ImageDecoder
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.LocationManager
import android.os.PowerManager
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.core.content.getSystemService
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.kamcig.film.Darkroom
import com.kamcig.film.Films
import com.kamcig.film.Filter
import com.kamcig.film.Format
import com.kamcig.film.KamcigApp
import com.kamcig.film.MainActivity
import com.kamcig.film.camera.CameraBox
import com.kamcig.film.camera.Controls
import com.kamcig.film.camera.Flash
import com.kamcig.film.camera.Lens
import com.kamcig.film.camera.Gathering
import com.kamcig.film.camera.Measuring
import com.kamcig.film.camera.Metering
import com.kamcig.film.camera.Report
import com.kamcig.film.camera.Scales
import com.kamcig.film.camera.View
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class Turn { ISO, TIME, EV, FOCUS, LIGHT, FILTER, ANGLE }
private val WHITE = listOf(0) + (2000..10000 step 100)

@Composable fun CameraScreen(app: KamcigApp, activity: MainActivity, allowed: Boolean, onAllow: () -> Unit, onPhotos: () -> Unit, onOpen: (String) -> Unit, say: (String) -> Unit, box: CameraBox = remember { CameraBox(app) }) {
    if (!allowed) { Column(Modifier.fillMaxSize().background(Ink.paper).statusBarsPadding().padding(32.dp), Arrangement.Center) {
        Text("Camera", Type.title); Text("The viewfinder shows your film live. For that the app needs to use the camera.", Type.body, Modifier.padding(top = 8.dp, bottom = 20.dp), Ink.soft); Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { MainKey("Allow camera", onClick = onAllow); SideKey("Photos", onClick = onPhotos) } }; return }

    val s = app.settings; val scope = rememberCoroutineScope(); val touch = LocalHapticFeedback.current; val context = LocalContext.current
    LifecycleResumeEffect(box) { box.start(); activity.awake(true); locate(app, box); onPauseOrDispose { box.stop(); activity.awake(false) } }
    DisposableEffect(box) { onDispose { box.end() } }
    val roll = roll { box.tilt = it }; val c = box.controls; val lens = box.lens; val r = box.report
    var turning by remember { mutableStateOf<Turn?>(null) }; var timer by remember { mutableIntStateOf(0) }; var bracket by remember { mutableIntStateOf(0) }; var pause by remember { mutableIntStateOf(0) }
    var count by remember { mutableIntStateOf(0) }; var job by remember { mutableStateOf<Job?>(null) }; var blink by remember { mutableLongStateOf(0L) }; var taken by remember { mutableIntStateOf(0) }

    var pro by remember { mutableStateOf(false) }; BackHandler(pro) { pro = false }      // the panel with everything beyond the five main settings
    var guide by remember { mutableStateOf(false) }                            // instructions for measuring with a polariser
    fun caught() { blink = SystemClock.uptimeMillis(); taken++; touch.performHapticFeedback(HapticFeedbackType.Confirm) }
    fun fire() { val j = job; if (j?.isActive == true) { if (count > 0 || pause > 0 || box.exposing != null || box.measuring != null) { j.cancel(); count = 0 }; return }; guide = false; pro = false
        job = scope.launch { try { for (i in timer downTo 1) { count = i; touch.performHapticFeedback(HapticFeedbackType.SegmentTick); delay(1000) }; count = 0; taken = 0
            do { if (bracket > 0) box.shoot(if (bracket > 2) 5 else 3, if (bracket % 2 == 1) 1f else 2f, onCaught = ::caught) else box.shoot(1, 0f, onCaught = ::caught); if (pause > 0) delay(pause * 1000L) } while (pause > 0) } catch (e: CancellationException) { throw e } catch (e: Exception) { say(e.message ?: "The photo was not taken") } finally { count = 0 } } }
    DisposableEffect(Unit) { activity.shutter = ::fire; onDispose { activity.shutter = null } }

    fun measure() { guide = false; job = scope.launch { try { val p = box.measure(); touch.performHapticFeedback(HapticFeedbackType.Confirm); onOpen(p.id) } catch (e: CancellationException) { throw e } catch (e: Exception) { say(e.message ?: "The measurement did not work") } } }
    fun load(id: String) { box.look = box.look.on(Films[id]).let { if (s.scan) it.asScan(true) else it }.copy(exposure = 0f); s.film = id }
    val iso = remember(lens) { listOf<Int?>(null) + (lens?.let { Scales.iso(it.iso) } ?: emptyList()) }; val time = remember(lens) { listOf<Long?>(null) + (lens?.let { Scales.time(it.time.first..box.longest) } ?: emptyList()) }; val focus = remember(lens) { listOf<Float?>(null) + (lens?.takeIf { it.nearest > 0 }?.let { Scales.focus(it.nearest) } ?: emptyList()) }

    val hand = c.iso != null && c.time != null; fun pick(t: Turn) { turning = if (turning == t) null else t }
    // how many settings of the panel are not as usual: shown on its key, so that nothing works unseen
    val extra = listOf(box.look.filter != Filter.NONE, box.look.scanned != Films[box.look.film].look.scanned, s.frames > 0, c.lightLock, c.whiteLock, c.metering != Metering.WHOLE, c.flash != Flash.OFF, timer > 0, bracket > 0, pause > 0, box.look.format != Format.FULL, box.loupe != null).count { it }
    Column(Modifier.fillMaxSize().background(Ink.black).statusBarsPadding().navigationBarsPadding()) {
        Box(Modifier.fillMaxWidth().weight(1f, fill = false).aspectRatio(3f / 4, matchHeightConstraintsFirst = false).background(Color.Black)) {
            Finder(box, s.grid, roll.takeIf { s.level }, blink, onFilm = { d -> val films = Films.choice(s.hidden, box.look.film, s.order).dropLast(1); val i = films.indexOfFirst { it.id == box.look.film }; if (films.isNotEmpty()) load(films[(i + d).coerceIn(films.indices)].id); touch.performHapticFeedback(HapticFeedbackType.SegmentTick) }, onEv = { box.set(c.copy(ev = (box.controls.ev + it).coerceIn(-4f, 4f))) })
            if (s.histogram && r != null) Histogram(r, Modifier.align(Alignment.TopStart).padding(12.dp).size(112.dp, 46.dp))
            Column(Modifier.align(Alignment.TopEnd).padding(10.dp), Arrangement.spacedBy(6.dp), Alignment.End) { if (r != null && r.burnt > .02f) Tag("${(r.burnt * 100).roundToInt()}% burnt out"); if (box.held || c.lightLock) Tag("AE locked"); if (c.whiteLock) Tag("WB locked"); if (box.saving > 1) Tag("Saving ${box.saving}"); warm(context)?.let { Tag(it) }; room(app)?.let { Tag(it) } }
            if (count > 0) Text("$count", Type.title.copy(fontSize = Type.title.fontSize * 4), Modifier.align(Alignment.Center))
            box.exposing?.let { Running(it, Modifier.align(Alignment.Center)) }
            box.gathering?.let { Hold(it, Modifier.align(Alignment.Center)) }
            box.measuring?.let { Turning(it, Modifier.align(Alignment.Center)) }
            if (guide) Guide(Modifier.align(Alignment.Center), ::measure) { guide = false }
            if (pause > 0 && job?.isActive == true && box.exposing == null) Tag("Photo $taken, every $pause s. Press to stop.", Modifier.align(Alignment.Center))
            val back = box.lenses.filter { !it.front }; if (box.lenses.size > 1 && box.exposing == null) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp).background(Ink.black.copy(alpha = .6f), CircleShape).padding(3.dp)) { box.lenses.forEach { l -> val on = l === lens
                Box(Modifier.size(width = if (l.front) 58.dp else 46.dp, height = 44.dp).clip(CircleShape).background(if (on) Ink.text else Color.Transparent).clickable(role = Role.Tab, onClickLabel = "Use this lens") { box.start(l) }, Alignment.Center) { Text(Lens.label(l, box.lenses), Type.label, color = if (on) Ink.black else Ink.text) } } }
            box.problem?.let { Column(Modifier.align(Alignment.Center).padding(28.dp).background(Ink.black.copy(alpha = .8f), RoundedCornerShape(8.dp)).clickable { box.forget(); box.start() }.padding(20.dp)) { Text(it, Type.body) } }
            if (pro) BoxWithConstraints(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Ink.black.copy(alpha = .9f)).pointerInput(Unit) { detectTapGestures { } }.padding(horizontal = 6.dp, vertical = 8.dp)) { val cell = Modifier.width((maxWidth - 1.dp) / 4)
                FlowRow {
                    ValueKey("Filter", if (box.look.filter == Filter.NONE) "Off" else box.look.filter.label, turning == Turn.FILTER, changed = box.look.filter != Filter.NONE, modifier = cell) { pick(Turn.FILTER); pro = false }
                    if (box.look.filter != Filter.NONE) ValueKey("Turn", "${box.look.turn.roundToInt()}°", turning == Turn.ANGLE, changed = box.look.turn != 0f, modifier = cell) { pick(Turn.ANGLE); pro = false }
                    val planned = if (r != null) box.plan().frames else 1; ValueKey("Frames", if (s.frames > 0) "${s.frames}" else "A $planned", false, changed = s.frames > 0, enabled = lens?.manual == true, modifier = cell) { s.frames = when (s.frames) { 0 -> 1; 1 -> 4; 4 -> 8; 8 -> 16; else -> 0 } }
                    ValueKey("Finish", if (box.look.scanned) "Scanner" else "Paper", false, changed = box.look.scanned != Films[box.look.film].look.scanned, enabled = com.kamcig.film.Cabinet.scannable(box.look.film), modifier = cell) { s.scan = !box.look.scanned; box.look = box.look.asScan(s.scan) }
                    ValueKey("AE lock", if (c.lightLock) "On" else "Off", false, changed = c.lightLock, enabled = !hand, modifier = cell) { box.set(c.copy(lightLock = !c.lightLock)) }
                    ValueKey("WB lock", if (c.whiteLock) "On" else "Off", false, changed = c.whiteLock, modifier = cell) { box.set(c.copy(whiteLock = !c.whiteLock)) }
                    ValueKey("Metering", c.metering.label, false, changed = c.metering != Metering.WHOLE, modifier = cell) { box.set(c.copy(metering = Metering.entries[(c.metering.ordinal + 1) % 3])) }
                    ValueKey("Flash", when (c.flash) { Flash.OFF -> "Off"; Flash.ON -> "On"; Flash.TORCH -> "Torch" }, false, changed = c.flash != Flash.OFF, enabled = lens?.flash == true, modifier = cell) { box.set(c.copy(flash = Flash.entries[(c.flash.ordinal + 1) % 3])) }
                    ValueKey("Timer", if (timer == 0) "Off" else "$timer s", false, changed = timer > 0, modifier = cell) { timer = when (timer) { 0 -> 2; 2 -> 5; 5 -> 10; else -> 0 } }
                    ValueKey("Bracket", listOf("Off", "3 × 1", "3 × 2", "5 × 1", "5 × 2")[bracket], false, changed = bracket > 0, enabled = lens?.manual == true, modifier = cell) { bracket = (bracket + 1) % 5 }
                    ValueKey("Interval", if (pause == 0) "Off" else "$pause s", false, changed = pause > 0, modifier = cell) { pause = when (pause) { 0 -> 5; 5 -> 10; 10 -> 30; 30 -> 60; else -> 0 } }
                    ValueKey("Format", box.look.format.label, false, changed = box.look.format != Format.FULL, modifier = cell) { val f = Format.entries[(box.look.format.ordinal + 1) % Format.entries.size]; box.look = box.look.copy(format = f); s.format = f }
                    ValueKey("Polariser", "Measure", guide || box.measuring != null, enabled = lens?.manual == true && box.measuring == null, modifier = cell) { guide = !guide; pro = false }
                    if (c.focus != null) ValueKey("Magnify", if (box.loupe != null) "On" else "Off", false, changed = box.loupe != null, modifier = cell) { box.loupe = if (box.loupe == null) box.spot ?: Offset(.5f, .5f) else null }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(60.dp), Alignment.Center) {
            when (turning) {
                null -> Names(Films.choice(s.hidden, box.look.film, s.order).dropLast(1), Films[box.look.film], { it.id }, { it.name }, "Use this film") { load(it.id) }
                Turn.FILTER -> Names(Filter.entries, box.look.filter, { it.name }, { it.label }, "Use this filter") { box.look = box.look.behind(it) }
                Turn.ANGLE -> Ring(72, (box.look.turn / 5).roundToInt().coerceIn(0, 71), "Turn the filter", { "${it * 5}°" }, { box.look = box.look.copy(turn = it * 5f) }, home = 0, mark = { it % 9 == 0 })
                Turn.ISO -> Ring(iso.size, iso.nearest(c.iso?.toDouble()) { it?.toDouble() }, "ISO", { iso[it]?.toString() ?: "Auto" }, { box.set(c.copy(iso = iso[it])) }, home = 0, mark = { it % 3 == 1 })
                Turn.TIME -> Ring(time.size, time.nearest(c.time?.toDouble()) { it?.toDouble() }, "Shutter time", { time[it]?.let { t -> Darkroom.shutter(t / 1e9) } ?: "Auto" }, { box.set(c.copy(time = time[it])) }, home = 0, mark = { it % 3 == 1 })
                Turn.EV -> Ring(41, ((c.ev + 4) * 5).roundToInt(), "Exposure", { "%+.1f".format(it / 5f - 4) }, { box.set(c.copy(ev = it / 5f - 4)) }, home = 20)
                Turn.FOCUS -> Ring(focus.size, focus.nearest(c.focus?.toDouble()) { it?.toDouble() }, "Focus", { focus[it]?.let(Scales::metres) ?: "Auto" }, { box.set(c.copy(focus = focus[it])); if (focus[it] == null) box.loupe = null }, home = 0, mark = { it % 10 == 1 }, notch = 8.dp)
                Turn.LIGHT -> Ring(WHITE.size, WHITE.indices.minBy { abs(WHITE[it] - box.look.kelvin) }, "White balance", { if (it == 0) "Auto" else "${WHITE[it]} K" }, { box.look = box.look.copy(kelvin = WHITE[it].toFloat()) }, home = WHITE.indexOf(Films[box.look.film].look.kelvin.toInt()), mark = { it % 10 == 1 })
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) { val key = Modifier.weight(1f)
            ValueKey("ISO", (c.iso ?: r?.iso)?.toString() ?: "–", turning == Turn.ISO, changed = c.iso != null, enabled = lens?.manual == true, modifier = key, side = 1.dp) { pick(Turn.ISO) }
            ValueKey("Shutter", (c.time ?: r?.time)?.let { Darkroom.shutter(it / 1e9) } ?: "–", turning == Turn.TIME, changed = c.time != null, enabled = lens?.manual == true, modifier = key, side = 1.dp) { pick(Turn.TIME) }
            ValueKey(if (hand) "Meter" else "EV", if (hand) "%+.1f".format((r?.meter ?: 0f) + c.ev) else if (c.ev == 0f) "0" else "%+.1f".format(c.ev), turning == Turn.EV, changed = c.ev != 0f, modifier = key, side = 1.dp) { pick(Turn.EV) }
            ValueKey("Focus", c.focus?.let(Scales::metres) ?: "Auto", turning == Turn.FOCUS, changed = c.focus != null, enabled = focus.size > 1, modifier = key, side = 1.dp) { pick(Turn.FOCUS) }
            ValueKey("White", if (box.look.kelvin == 0f) r?.kelvin?.let { "A ${(it / 50).roundToInt() * 50}" } ?: "Auto" else "${box.look.kelvin.toInt()} K", turning == Turn.LIGHT, changed = box.look.kelvin != Films[box.look.film].look.kelvin, modifier = key, side = 1.dp) { pick(Turn.LIGHT) }
            ValueKey("Pro", if (pro) "Close" else if (extra > 0) "$extra on" else "Off", pro, key, changed = extra > 0, side = 1.dp) { pro = !pro }
        }
        Spacer(Modifier.weight(.001f))
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Latest(app, justTaken(app.library.photos.firstOrNull()?.id, blink), onOpen, onPhotos)
            Shutter(job?.isActive == true && (count > 0 || pause > 0 || box.exposing != null || box.measuring != null), onPress = ::fire, onHold = { down -> scope.launch { while (down()) { try { if (app.library.free > 200_000_000 && box.saving < 4) box.shoot(1, 0f, false, ::caught) else delay(60) } catch (e: Exception) { if (e is CancellationException) throw e; say(e.message ?: "The burst stopped"); break } } } })
            val auto = c == Controls() && timer + bracket + pause == 0 && box.look.filter == Filter.NONE; Box(Modifier.size(56.dp).clip(CircleShape).clickable(enabled = !auto, role = Role.Button, onClickLabel = "Everything back to automatic") { box.set(Controls()); box.aim(null); box.loupe = null; timer = 0; bracket = 0; pause = 0; turning = null; box.look = box.look.behind(Filter.NONE) }, Alignment.Center) { Text(if (auto) "Auto" else "Reset", Type.label, color = if (auto) Ink.soft else Ink.text) }
        }
    }
}
private fun <T> List<T>.nearest(v: Double?, number: (T) -> Double?): Int = if (v == null) 0 else (1 until size).minByOrNull { i -> val x = number(this[i]) ?: 0.0; if (x > 0 && v > 0) abs(ln(x / v)) else abs(x - v) } ?: 0
@Composable private fun Tag(text: String, modifier: Modifier = Modifier) = Text(text, Type.small, modifier.background(Ink.black.copy(alpha = .7f), RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 4.dp), Ink.text)

/** The live picture with focus point, grid and level. Tap to measure there, hold to keep it, swipe sideways for another film, up or down for brightness. */
@Composable private fun Finder(box: CameraBox, grid: Boolean, roll: Float?, blink: Long, onFilm: (Int) -> Unit, onEv: (Float) -> Unit) {
    var room by remember { mutableStateOf(Size.Zero) }; val p = box.picture; val lens = box.lens; val turn = p?.info?.turn ?: 90; val flip = lens?.front == true
    val view = if (lens == null || room == Size.Zero) null else View(Size(lens.size.width.toFloat(), lens.size.height.toFloat()), View.window(lens.size.width, lens.size.height, box.look.format, box.loupe), turn, flip, room); val now by rememberUpdatedState(view)
    var dark by remember { mutableFloatStateOf(0f) }; LaunchedEffect(blink) { if (blink > 0) { val t0 = withFrameMillis { it }; do { val t = withFrameMillis { it } - t0; dark = (1 - t / 160f).coerceIn(0f, 1f) } while (dark > 0) } }
    Canvas(Modifier.fillMaxSize().clipToBounds().onSizeChanged { room = it.toSize() }
        .pointerInput(Unit) { detectTapGestures(onTap = { now?.sensor(it)?.let { q -> if (box.loupe != null) box.loupe = q else box.aim(q) } }, onLongPress = { now?.sensor(it)?.let { q -> box.aim(q, hold = true) } }, onDoubleTap = { box.aim(null) }) }
        .pointerInput(Unit) { var sum = Offset.Zero; var way = 0; detectDragGestures(onDragStart = { sum = Offset.Zero; way = 0 }) { ch, d -> ch.consume(); sum += d; if (way == 0 && sum.getDistance() > 18.dp.toPx()) way = if (abs(sum.x) > abs(sum.y)) 1 else 2; if (way == 1 && abs(sum.x) > 70.dp.toPx()) { onFilm(if (sum.x < 0) 1 else -1); sum = Offset.Zero; way = 3 }; if (way == 2) onEv(-d.y / 90.dp.toPx()) } }
        .semantics { contentDescription = "Viewfinder. Tap to focus and measure light, hold to lock" }) {
        if (p != null && view != null) { val s = view.fit * p.info.width / p.bitmap.width; withTransform({ translate(size.width / 2, size.height / 2); if (flip) scale(-1f, 1f, Offset.Zero); rotate(turn.toFloat(), Offset.Zero); scale(s, s, Offset.Zero) }) { drawImage(p.bitmap.asImageBitmap(), dstOffset = IntOffset(-p.bitmap.width / 2, -p.bitmap.height / 2), dstSize = IntSize(p.bitmap.width, p.bitmap.height), filterQuality = FilterQuality.Medium) } }
        if (grid && p != null && view != null) { val a = view.width * view.fit; val b = view.height * view.fit; val faint = Color.White.copy(alpha = .3f); for (i in 1..2) { val x = view.left + a * i / 3; val y = view.top + b * i / 3; drawLine(faint, Offset(x, view.top), Offset(x, view.top + b), 1.dp.toPx()); drawLine(faint, Offset(view.left, y), Offset(view.left + a, y), 1.dp.toPx()) } }
        if (roll != null) { val off = ((roll + 45 + 360) % 90) - 45; val straight = abs(off) < .6f; val base = ((roll - off) / 90).roundToInt() * 90f; rotate(-roll) { drawLine(if (straight) Ink.hot else Color.White, Offset(center.x - 46.dp.toPx(), center.y), Offset(center.x + 46.dp.toPx(), center.y), 2.dp.toPx(), StrokeCap.Round) }; rotate(-base) { for (k in listOf(-1, 1)) drawLine(Color.White.copy(alpha = .6f), Offset(center.x + k * 54.dp.toPx(), center.y), Offset(center.x + k * 72.dp.toPx(), center.y), 2.dp.toPx(), StrokeCap.Round) } }
        box.spot?.let { view?.screen(it) }?.let { o -> val a = 34.dp.toPx(); drawRoundRect(if (box.held) Ink.hot else if (box.report?.focused == true) Color.White else Color.White.copy(alpha = .6f), o - Offset(a, a), Size(2 * a, 2 * a), androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()), Stroke(2.dp.toPx())) }
        if (dark > 0) drawRect(Color.Black.copy(alpha = dark * .8f))
    }
}

@Composable private fun Histogram(r: Report, modifier: Modifier) = Canvas(modifier.background(Ink.black.copy(alpha = .55f), RoundedCornerShape(4.dp)).padding(4.dp).semantics { contentDescription = "Histogram" }) {
    val top = (0 until 256).filter { it % 64 in 1..62 }.maxOf { r.histogram[it] }.coerceAtLeast(1f)
    fun line(k: Int, fill: Boolean, color: Color) { val path = Path(); path.moveTo(0f, size.height); for (i in 0 until 64) path.lineTo(i / 63f * size.width, size.height * (1 - min(1f, r.histogram[k * 64 + i] / top))); path.lineTo(size.width, size.height); if (fill) drawPath(path, color) else drawPath(path, color, style = Stroke(1.2.dp.toPx())) }
    line(3, true, Color.White.copy(alpha = .5f)); line(0, false, Color(0xFFFF6B5E)); line(1, false, Color(0xFF6BE07A)); line(2, false, Color(0xFF6AA8FF))
}

/** How far a long exposure is. */
@Composable private fun Running(e: Pair<Long, Long>, modifier: Modifier) { var now by remember { mutableLongStateOf(SystemClock.uptimeMillis()) }; LaunchedEffect(e) { while (true) { delay(50); now = SystemClock.uptimeMillis() } }
    val gone = now - e.first; Column(modifier.background(Ink.black.copy(alpha = .7f), RoundedCornerShape(8.dp)).padding(horizontal = 22.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) { Text(if (gone < e.second) "%.0f s".format((e.second - gone) / 1000f + .5f) else "Reading out", Type.title); Text("Hold still", Type.small) } }

/** What to do before measuring with a real polariser. */
@Composable internal fun Guide(modifier: Modifier, onStart: () -> Unit, onClose: () -> Unit) = Column(modifier.padding(24.dp).background(Ink.black.copy(alpha = .86f), RoundedCornerShape(8.dp)).padding(20.dp)) {
    Text("Measure with a polariser", Type.head); Text("Then every filter works exactly, on water, glass and metal too.", Type.body, Modifier.padding(top = 4.dp), Ink.soft)
    listOf("Hold a polarising filter or polarised sunglasses close to the lens.", "Rest the phone on something, or hold it still.", "Press Start and turn the filter slowly, a good half turn, until the ring is full.").forEachIndexed { i, s -> Row(Modifier.padding(top = 10.dp)) { Text("${i + 1}", Type.head, Modifier.width(22.dp), Ink.hot); Text(s, Type.body) } }
    Row(Modifier.padding(top = 18.dp), Arrangement.spacedBy(12.dp)) { MainKey("Start", onClick = onStart); SideKey("Not now", onClick = onClose) } }

/** A night photo is being gathered: the ring fills with its frames. */
@Composable private fun Hold(g: Gathering, modifier: Modifier) = Column(modifier.background(Ink.black.copy(alpha = .55f), RoundedCornerShape(8.dp)).padding(horizontal = 18.dp, vertical = 14.dp).semantics(true) { contentDescription = "Hold still" }, horizontalAlignment = Alignment.CenterHorizontally) {
    Canvas(Modifier.size(56.dp)) { val w = 5.dp.toPx(); drawArc(Ink.line, 0f, 360f, false, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w)); drawArc(Ink.hot, -90f, 360f * g.have / g.of, false, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w, cap = StrokeCap.Round)) }
    Text("Hold still", Type.label, Modifier.padding(top = 8.dp)) }

/** The ring fills as the turning filter covers all angles. */
@Composable private fun Turning(m: Measuring, modifier: Modifier) = Column(modifier.background(Ink.black.copy(alpha = .7f), RoundedCornerShape(8.dp)).padding(horizontal = 22.dp, vertical = 18.dp).semantics(true) { contentDescription = "${m.hint}, ${(m.cover * 100).roundToInt()}%" }, horizontalAlignment = Alignment.CenterHorizontally) {
    Canvas(Modifier.size(96.dp)) { val w = 8.dp.toPx(); drawArc(Ink.line, 0f, 360f, false, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w)); drawArc(Ink.hot, -90f, 360 * m.cover, false, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w, cap = StrokeCap.Round)) }
    Text(m.hint, Type.label, Modifier.padding(top = 12.dp)); if (!m.done) Text("Press the shutter to stop", Type.small, Modifier.padding(top = 2.dp)) }

/** Names of films or filters; their pictures would need a photo, these need only a tap. */
@Composable private fun <T> Names(all: List<T>, chosen: T, key: (T) -> String, name: (T) -> String, click: String, onPick: (T) -> Unit) { val list = rememberLazyListState(); val at = all.indexOf(chosen); LaunchedEffect(at) { list.animateScrollToItem(max(0, at - 1), -40) }
    LazyRow(state = list, contentPadding = PaddingValues(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) { itemsIndexed(all, key = { _, f -> key(f) }) { i, f -> Box(Modifier.defaultMinSize(minHeight = 52.dp).clickable(role = Role.Tab, onClickLabel = click) { onPick(f) }.padding(horizontal = 12.dp), Alignment.Center) { Text(name(f), Type.head, color = if (i == at) Ink.hot else Ink.soft) } } } }

/** The photo you have just taken, for five seconds from the moment it can be opened. [shot]: when this screen last took one; 0 = not yet, so a photo that is merely the newest does not count. */
@Composable internal fun justTaken(newest: String?, shot: Long): String? { var id by remember { mutableStateOf<String?>(null) }; val taken by rememberUpdatedState(shot); LaunchedEffect(newest) { id = newest.takeIf { taken > 0 }; if (id != null) { delay(5000); id = null } }; return id }

/** The newest photo, small. Right after a shot it opens that photo, otherwise the list. */
@Composable private fun Latest(app: KamcigApp, fresh: String?, onOpen: (String) -> Unit, onPhotos: () -> Unit) { val p = app.library.photos.firstOrNull()
    val image by produceState<ImageBitmap?>(null, p?.id, p?.version, app.fresh) { val f = p?.let(app.library::thumb); value = withContext(Dispatchers.IO) { if (f?.exists() == true) runCatching { ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)).asImageBitmap() }.getOrNull() else null } }
    Box(Modifier.size(56.dp).clip(RoundedCornerShape(6.dp)).background(Ink.raised).border(1.5.dp, if (fresh != null) Ink.hot else Ink.line, RoundedCornerShape(6.dp)).clickable(onClickLabel = "Photos") { if (fresh != null) onOpen(fresh) else onPhotos() }.semantics { contentDescription = if (fresh != null) "Open the photo you just took" else "Open photos" }) { image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } } }

/** Press for a photo, keep pressed for a burst. While something runs, press to stop it. */
@Composable private fun Shutter(running: Boolean, onPress: () -> Unit, onHold: (() -> Boolean) -> Unit) { var down by remember { mutableStateOf(false) }; val scope = rememberCoroutineScope(); val press by rememberUpdatedState(onPress); val hold by rememberUpdatedState(onHold)
    Box(Modifier.size(80.dp).border(3.dp, Ink.text, CircleShape).padding(8.dp).clip(if (running) RoundedCornerShape(12.dp) else CircleShape).background(if (down) Ink.hot.copy(alpha = .6f) else Ink.hot)
        .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(); down = true; var burst = false; val wait = scope.launch { delay(450); burst = true; hold { down } }; waitForUpOrCancellation()?.consume(); wait.cancel(); down = false; if (!burst) press() } }
        .semantics { contentDescription = if (running) "Stop" else "Take photo"; role = Role.Button; onClick { press(); true } }) }

/** How far the phone is turned clockwise from upright, in degrees. */
@Composable private fun roll(onTilt: (Int) -> Unit): Float { val context = LocalContext.current; var deg by remember { mutableFloatStateOf(0f) }
    LifecycleResumeEffect(Unit) { val m = context.getSystemService<SensorManager>(); var tilt = 0
        val l = object : SensorEventListener { override fun onAccuracyChanged(s: Sensor?, a: Int) {}; override fun onSensorChanged(e: SensorEvent) { val x = e.values[0]; val y = e.values[1]; if (x * x + y * y < 6f) return; val a = Math.toDegrees(atan2(-x, y).toDouble()).toFloat(); deg += (((a - deg) + 540) % 360 - 180) * .3f; val t = ((a + 360) % 360); val near = ((t / 90).roundToInt() * 90) % 360; if (near != tilt && abs(((t - near) + 540) % 360 - 180) < 30) { tilt = near; onTilt(near) } } }
        m?.getDefaultSensor(Sensor.TYPE_GRAVITY)?.let { m.registerListener(l, it, SensorManager.SENSOR_DELAY_UI) }; onPauseOrDispose { m?.unregisterListener(l) } }
    return deg }
/** A word of warning when only few photos fit any more. An original takes 25 MB, its finished picture about 10. */
@Composable private fun room(app: KamcigApp): String? { val left by produceState(Int.MAX_VALUE, app.library.photos.size) { value = withContext(Dispatchers.IO) { ((app.library.free - 300_000_000) / 35_000_000).toInt() } }; return when { left <= 0 -> "Storage full"; left < 60 -> "Room for $left photos"; else -> null } }
@Composable private fun warm(context: android.content.Context): String? { val s by produceState(0) { val p = context.getSystemService<PowerManager>(); while (true) { value = p?.currentThermalStatus ?: 0; delay(4000) } }; return when { s >= PowerManager.THERMAL_STATUS_SEVERE -> "Phone is hot"; s >= PowerManager.THERMAL_STATUS_MODERATE -> "Phone is warm"; else -> null } }
@SuppressLint("MissingPermission") private fun locate(app: KamcigApp, box: CameraBox) { if (!app.settings.location || app.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) { box.place = null; return }
    runCatching { app.getSystemService<LocationManager>()?.let { m -> LocationManagerCompat.getCurrentLocation(m, if (android.os.Build.VERSION.SDK_INT >= 31) LocationManager.FUSED_PROVIDER else LocationManager.GPS_PROVIDER, null as android.os.CancellationSignal?, app.mainExecutor) { box.place = it } } } }
