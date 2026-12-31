package com.kamcig.film.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.kamcig.film.Brush
import com.kamcig.film.Film
import com.kamcig.film.Films
import com.kamcig.film.Filter
import com.kamcig.film.Format
import com.kamcig.film.KamcigApp
import com.kamcig.film.Look
import com.kamcig.film.Picture
import com.kamcig.film.Stage
import com.kamcig.film.Where
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** What the editor works with: one photo, its look while you change it, and the pictures for the screen. */
class Desk(private val app: KamcigApp, val id: String) {
    private val file = app.library.original(id)
    var look by mutableStateOf(app.library[id]?.look ?: Films.all.first().look); private set
    var bare by mutableStateOf(false)                                        // while held: the photo without film
    var near by mutableStateOf(false)                                        // zoomed in so far that every pixel counts
    var picture by mutableStateOf<Picture?>(null); private set
    var sharp by mutableStateOf<Picture?>(null); private set
    var problem by mutableStateOf<String?>(null)
    private val meter = app.library[id]?.meter
    val strip = mutableStateMapOf<String, Bitmap>()                          // the photo on every film
    val measured = app.library.measurement(id).exists()                      // polarisation measured with a real filter: nothing has to be guessed
    var front by mutableStateOf(measured)                                       // choosing the filter in front of the lens instead of the film
    val filters = mutableStateMapOf<Filter, Bitmap>()                        // the photo behind every filter
    private val past = ArrayDeque<Look>(); var undoable by mutableIntStateOf(0); private set
    private val shown get() = if (bare) Films["plain"].look.copy(format = look.format) else look

    /** Call before a change, so that undo knows where to go back to. */
    fun mark() { if (past.lastOrNull() != look) { past.addLast(look); if (past.size > 80) past.removeFirst(); undoable = past.size } }
    fun turn(l: Look) { look = l }
    fun set(l: Look) { if (l != look) { mark(); look = l } }
    fun undo() { while (past.isNotEmpty()) { val l = past.removeLast(); if (l != look) { look = l; break } }; undoable = past.size }

    /** Keeps the pictures in step with the look until the editor closes. A slider can move faster than the engine: then the steps in between are skipped. */
    suspend fun run() = coroutineScope {
        launch { val spare = arrayOfNulls<Bitmap>(3); var n = 0; snapshotFlow { shown }.conflate().collect { l -> attempt { picture = app.quick.picture(file, 2, l, spare[n], meter).also { spare[n] = it.bitmap; n = (n + 1) % 3 } } } }
        launch { val large = arrayOfNulls<Bitmap>(2); var n = 0; snapshotFlow { shown to near }.collectLatest { (l, close) -> sharp = null; if (close) { delay(200); attempt { sharp = app.full.picture(file, 1, l, large[n], meter).also { large[n] = it.bitmap; n = 1 - n } } } } }
        launch { snapshotFlow { look }.drop(1).collectLatest { delay(500); store() } }
        launch { snapshotFlow { if (front) null else look.on(Films["plain"]) }.collectLatest { if (it == null) return@collectLatest; delay(300); for (film in Films.choice(app.settings.hidden, look.film, app.settings.order)) attempt { strip[film.id] = app.full.picture(file, 8, look.on(film), meter = meter).bitmap } } }      // only when something changes that a film switch would keep
        launch { snapshotFlow { if (front) look.copy(filter = Filter.NONE, turn = 0f, body = 1f, amount = 1f, moveX = 0f, moveY = 0f) else null }.collectLatest { base -> if (base != null) { delay(300); for (f in Filter.entries) attempt { filters[f] = app.full.picture(file, 8, base.behind(f), meter = meter).bitmap } } } }
    }
    private suspend fun attempt(what: suspend () -> Unit) = try { what() } catch (e: CancellationException) { throw e } catch (e: Exception) { problem = e.message ?: "The photo cannot be shown" }
    // ---- painting ----
    private var strokes = app.library[id]?.look?.brush ?: 0; private var line: Brush? = null; private var passing = 0
    /** Paints from one point of the whole photo to another. The states in between are not kept, only the one a stroke ends with. */
    fun paint(from: Offset, to: Offset, radius: Float, add: Boolean, begins: Boolean) {
        val i = picture?.info ?: return; if (begins) { mark(); line = Brush.find(file, look.brush) ?: Brush.of(i.wholeWidth, i.wholeHeight); passing = 0 }
        val b = (line ?: return).stroke(from.x, from.y, to.x, to.y, radius, add); line = b; val state = ++strokes; Brush.keep(file, state, b); look = look.copy(brush = state); if (passing > 0) Brush.drop(file, passing); passing = state
    }
    private fun store() { Brush.store(file, look.brush); app.library.change(id) { if (it.look == look) it else it.copy(look = look, version = it.version + 1) } }
    suspend fun close() = withContext(NonCancellable) { store(); Brush.close(file); app.library[id]?.let { app.darkroom.thumb(it) } }
    fun save() { store(); app.darkroom.develop(listOf(id)) }
    fun keep() = store()
}

/** One adjustable setting, described by its notches. */
private class Dial(val name: String, val count: Int, val home: (Look) -> Int, val at: (Look) -> Int, val put: (Look, Int) -> Look, val text: (Look) -> String, val every: Int = 5)
private fun percent(name: String, last: Int, step: Int, base: (Film) -> Float, get: (Look) -> Float, put: (Look, Float) -> Look) = Dial(name, last / step + 1, { (100 * get(it.start) / base(Films[it.film]) / step).roundToInt() }, { (100 * get(it) / base(Films[it.film]) / step).roundToInt().coerceIn(0, last / step) }, { l, i -> put(l, i * step / 100f * base(Films[l.film])) }, { "${(100 * get(it) / base(Films[it.film])).roundToInt()}%" })
private fun stops(v: Float) = if (v == 0f) "0" else "%+.1f".format(v)
private val KELVIN = listOf(0) + (2000..10000 step 100)
private val dials = listOf(
    Dial("Exposure", 121, { 60 }, { ((it.exposure * 10).roundToInt() + 60).coerceIn(0, 120) }, { l, i -> l.copy(exposure = (i - 60) / 10f) }, { stops(it.exposure) }, 10),
    Dial("Print", 41, { 20 }, { (it.scan * 10).roundToInt() + 20 }, { l, i -> l.copy(scan = (i - 20) / 10f) }, { stops(it.scan) }, 10),
    Dial("Light", KELVIN.size, { KELVIN.indexOf(Films[it.film].look.kelvin.toInt()) }, { l -> KELVIN.indices.minBy { kotlin.math.abs(KELVIN[it] - l.kelvin) } }, { l, i -> l.copy(kelvin = KELVIN[i].toFloat()) }, { if (it.kelvin == 0f) "Auto" else "${it.kelvin.toInt()} K" }, 10),
    percent("Mood", 100, 5, { 1f }, { it.mood }, { l, v -> l.copy(mood = v) }),
    percent("Punch", 150, 5, { 1f }, { it.punch }, { l, v -> l.copy(punch = v) }),
    percent("Grain", 400, 10, { max(it.look.grain, 1f) }, { it.grain }, { l, v -> l.copy(grain = v) }),
    percent("Glow", 300, 10, { 1f }, { it.halation }, { l, v -> l.copy(halation = v) }),
    percent("Noise filter", 300, 10, { 1f }, { it.clean }, { l, v -> l.copy(clean = v) }),
)
private val ANGLE = Dial("Turn", 72, { 0 }, { (it.turn / 5).roundToInt().coerceIn(0, 71) }, { l, i -> l.copy(turn = i * 5f) }, { "${it.turn.roundToInt()}°" }, 9)
private val STRENGTH = Dial("Strength", 31, { 20 }, { (it.amount * 20).roundToInt().coerceIn(0, 30) }, { l, i -> l.copy(amount = i / 20f) }, { "${(it.amount * 100).roundToInt()}%" }, 10)
private val THICKNESS = Dial("Thickness", 49, { 18 }, { ((it.body - .1f) * 20).roundToInt().coerceIn(0, 48) }, { l, i -> l.copy(body = .1f + i / 20f) }, { "${(it.body * 100).roundToInt()}%" }, 10)
private val TINT = Dial("Tint", 21, { 6 }, { (it.body * 20).roundToInt().coerceIn(0, 20) }, { l, i -> l.copy(body = i / 20f) }, { "${(it.body * 100).roundToInt()}%" }, 10)
private fun dialsOf(f: Filter) = when { f == Filter.NONE -> emptyList(); f.plastic -> listOf(ANGLE, THICKNESS, STRENGTH); f.colours -> listOf(ANGLE, TINT, STRENGTH); else -> listOf(ANGLE, STRENGTH) }
private val help = mapOf("Exposure" to "More or less light on the film", "Print" to "Brightness of the print, grain stays the same", "Light" to "The light that looks neutral", "Mood" to "How much of the light's own colour stays when Light is on Auto", "Punch" to "0% soft paper or normal scan, 100% hard: deeper blacks, richer colour", "Grain" to "100% is this film's own grain", "Glow" to "Red glow around bright lights", "Noise filter" to "Removes the sensor's noise, not the film grain",
    "Turn" to "Turns the filter on the lens", "Thickness" to "Thicker plastic moves on through the colours", "Tint" to "How much of the filter's own colour stays in the whole picture", "Strength" to "100% is like a real filter on a clear day")

@Composable fun Editor(app: KamcigApp, id: String, onBack: () -> Unit, onShare: (String, Boolean) -> Unit, say: (String) -> Unit, onMicroscope: (String) -> Unit = {}, onFilms: () -> Unit = {}, onMake: () -> Unit = {}) {
    val desk = remember(id) { Desk(app, id) }; val scope = rememberCoroutineScope(); val photo = app.library[id]
    LaunchedEffect(desk) { desk.run() }; DisposableEffect(desk) { onDispose { app.scope.launch { desk.close() } } }
    if (photo == null) { LaunchedEffect(Unit) { onBack() }; return }
    val context = androidx.compose.ui.platform.LocalContext.current; var dial by remember { mutableIntStateOf(0) }; var knob by remember { mutableIntStateOf(0) }; var paint by remember { mutableIntStateOf(0) }; var size by remember { mutableIntStateOf(4) }; var menu by remember { mutableStateOf(false) }
    val front = desk.front; val filter = desk.look.filter; LaunchedEffect(front, filter) { if (!front || filter == Filter.NONE) paint = 0 }
    BackHandler { if (menu) menu = false else if (paint > 0) paint = 0 else onBack() }
    Column(Modifier.fillMaxSize().background(Ink.paper).statusBarsPadding().navigationBarsPadding()) {
        Bar {
            IconKey(Icons.AutoMirrored.Filled.ArrowBack, "Back", onClick = onBack)
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) { Text(Films[desk.look.film].name + if (desk.look.scanned) ", scanned" else "", Type.head, lines = 1); Text(photo.info.ifEmpty { photo.name }, Type.small, lines = 1) }
            IconKey(UndoIcon, "Undo", enabled = desk.undoable > 0) { desk.undo() }
            IconKey(Icons.Filled.Share, "Share") { onShare(id, false) }
            IconKey(Icons.Filled.MoreVert, "More") { menu = true }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Viewer(desk.picture, desk.sharp, Modifier.fillMaxSize(), onHold = { desk.bare = it }, onNear = { desk.near = it },
                onSlide = if (front && filter.plastic && paint == 0) { d, begins -> if (begins) desk.mark(); desk.turn(desk.look.copy(moveX = (desk.look.moveX + d.x).coerceIn(-1f, 1f), moveY = (desk.look.moveY + d.y).coerceIn(-1f, 1f))) } else null,
                brush = (10 + 4 * size).dp, onPaint = if (front && paint > 0) { a, b, radius, begins -> desk.paint(a, b, radius, paint == 1, begins) } else null)
            if (desk.bare) Text("No film", Type.label, Modifier.align(Alignment.TopCenter).padding(12.dp).background(Ink.black.copy(alpha = .7f), RoundedCornerShape(4.dp)).padding(horizontal = 10.dp, vertical = 5.dp))
            desk.problem?.let { Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) { Text("This photo cannot be shown", Type.head); Text(it, Type.body, Modifier.padding(top = 6.dp), Ink.soft) } }
            if (menu) Menu(app, desk, photo.saved != null, { menu = false }, { onShare(id, true) }, { desk.keep(); onMicroscope(id) }, { desk.keep(); onFilms() }, { uri -> runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(android.net.Uri.parse(uri), "image/jpeg").addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)) }.onFailure { say("No app can show it") } }, say)
        }
        val own = dialsOf(filter); val d = if (front) own.getOrNull(knob) ?: own.firstOrNull() else dials[dial]; val sky = desk.picture?.sky ?: 1f
        Text(if (!front) help[d!!.name].orEmpty() else when { filter == Filter.NONE -> if (desk.measured) "Measured with a real polariser. Pick a filter" else "Pick a filter. It works on blue sky, like a real one"; paint == 1 -> "Paint where it should work. Ring: brush size"; paint == 2 -> "Paint where it should not work. Ring: brush size"
            sky < .005f && desk.look.where == Where.SKY && desk.look.brush == 0 -> "No blue sky found. Use the brush, or set Works on to Shine too"; knob == 0 && filter.plastic -> "Turns the filter. Drag on the photo to move the pattern"; else -> help[d!!.name].orEmpty() }, Type.small, Modifier.padding(start = 20.dp, top = 8.dp, end = 20.dp), lines = 1)
        if (d == null) Spacer(Modifier.height(56.dp)) else if (paint > 0) Ring(16, size, "Brush size", { "${20 + 8 * it}" }, { size = it }, home = 4) else Ring(d.count, d.at(desk.look), d.name, { d.text(d.put(desk.look, it)) }, { desk.turn(d.put(desk.look, it)) }, home = d.home(desk.look), mark = { it % d.every == 0 }, onStart = desk::mark)
        if (front) Row(Modifier.horizontalScroll(rememberScrollState()).height(56.dp).padding(horizontal = 8.dp)) {
            own.forEachIndexed { i, x -> ValueKey(x.name, x.text(desk.look), x === d && paint == 0, changed = x.at(desk.look) != x.home(desk.look)) { knob = i; paint = 0 } }
            if (filter != Filter.NONE && !desk.measured) {
                ValueKey("Works on", desk.look.where.label, false, changed = desk.look.where != Where.SKY) { desk.set(desk.look.copy(where = Where.entries[(desk.look.where.ordinal + 1) % Where.entries.size])) }
                ValueKey("Brush", when (paint) { 1 -> "Add"; 2 -> "Remove"; else -> "Off" }, paint > 0, changed = paint > 0 || desk.look.brush > 0) { paint = (paint + 1) % 3 }
                if (desk.look.brush > 0) ValueKey("Painting", "Clear", false) { desk.set(desk.look.copy(brush = 0)); paint = 0 }
            }
            if (desk.look.moveX != 0f || desk.look.moveY != 0f) ValueKey("Pattern", "Centre", false) { desk.set(desk.look.copy(moveX = 0f, moveY = 0f)) }
        } else Row(Modifier.horizontalScroll(rememberScrollState()).height(56.dp).padding(horizontal = 8.dp)) {
            ValueKey("Scan", if (desk.look.scanned) "On" else "Off", false, changed = desk.look.scanned, enabled = com.kamcig.film.Cabinet.scannable(desk.look.film)) { desk.set(desk.look.asScan(!desk.look.scanned)); say(if (desk.look.scanned) "The negative is scanned: softer contrast, open shadows, fresher colour" else "Printed on this film's own paper") }
            dials.forEachIndexed { i, x -> ValueKey(x.name, x.text(desk.look), i == dial, changed = x.at(desk.look) != x.home(desk.look), enabled = x.name != "Mood" || desk.look.kelvin == 0f) { dial = i } }
            ValueKey("Pull", if (desk.look.pull == 0) "Off" else "−${desk.look.pull}", false, changed = desk.look.pull != 0) { desk.set(desk.look.copy(pull = (desk.look.pull + 1) % 4)); say(if (desk.look.pull == 0) "Film as usual" else "${desk.look.pull} stops more light, darker print: finer grain, softer highlights") }
            ValueKey("Metering", if (desk.look.auto) "Auto" else "As shot", false, changed = desk.look.auto != Films[desk.look.film].look.auto) { desk.set(desk.look.copy(auto = !desk.look.auto)) }
            ValueKey("Highlights", if (desk.look.rebuild) "Rebuilt" else "As shot", false, changed = desk.look.rebuild != Films[desk.look.film].look.rebuild) { desk.set(desk.look.copy(rebuild = !desk.look.rebuild)) }
            ValueKey("Format", desk.look.format.label, false, changed = desk.look.format != Format.FULL) { desk.set(desk.look.copy(format = Format.entries[(desk.look.format.ordinal + 1) % Format.entries.size])) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) { Tab("Film", !front, desk.look.film != Films.all.first().id) { desk.front = false }; Tab("Filter", front, filter != Filter.NONE) { desk.front = true }; Spacer(Modifier.weight(1f)); if (!front && desk.look.film != "plain") Tab(if (Films.own.any { it.id == desk.look.film }) "Change film" else "Make a film", false, false) { desk.keep(); onMake() } }
        val turn = desk.picture?.info?.turn ?: 0
        if (front) Strip(Filter.entries, filter, { it.name }, { it.short }, { desk.filters[it] }, turn) { desk.set(desk.look.behind(it)); knob = 0 } else FilmStrip(Films.choice(app.settings.hidden, desk.look.film, app.settings.order), desk.look.film, { desk.strip[it.id] }, turn) { desk.set(desk.look.on(it)) }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Text(app.darkroom.filming?.let { "Making the clip, ${(it * 100).roundToInt()}%" } ?: when { photo.stage == Stage.DEVELOPING -> "Developing"; photo.stage == Stage.WAITING -> "In the queue"; photo.stage == Stage.FAILED -> "Not saved: ${photo.problem}"; photo.prints.any { it.look == desk.look } -> if (photo.prints.size > 1) "Saved in your gallery, one of ${photo.prints.size} versions" else "Saved in your gallery"; photo.prints.isNotEmpty() -> "Changed. Saving adds a new picture"; else -> "Not saved yet" }, Type.small, Modifier.weight(1f), lines = 2)
            MainKey(when { photo.prints.isEmpty() -> "Save"; photo.prints.any { it.look == desk.look } -> "Save again"; else -> "Save as new" }, enabled = photo.stage != Stage.DEVELOPING && photo.stage != Stage.WAITING) { desk.save() }
        }
    }
}

@Composable private fun Menu(app: KamcigApp, desk: Desk, saved: Boolean, close: () -> Unit, shareOriginal: () -> Unit, scope: () -> Unit, films: () -> Unit, open: (String) -> Unit, say: (String) -> Unit) = Box(Modifier.fillMaxSize().clickable(onClickLabel = "Close menu", onClick = close)) {
    Column(Modifier.align(Alignment.TopEnd).padding(8.dp).width(260.dp).background(Ink.raised, RoundedCornerShape(8.dp)).padding(vertical = 6.dp)) {
        @Composable fun row(text: String, act: () -> Unit) = Text(text, Type.body, Modifier.fillMaxWidth().clickable { close(); act() }.padding(horizontal = 18.dp, vertical = 13.dp))
        row("Reset to the film's own look") { desk.set(Films[desk.look.film].look) }
        row("Copy this look") { app.copied = desk.look.bare; say("Look copied. Paste it from the photo list.") }
        app.copied?.let { c -> row("Paste copied look") { desk.set(c.copy(brush = desk.look.brush)) } }
        row("Keep as preset") { val name = "${Films[desk.look.film].name} ${app.settings.presets.size + 1}"; app.settings.presets += name to desk.look.bare; say("Saved as \"$name\"") }
        app.settings.presets.forEach { (n, l) -> row("Use \"$n\"") { desk.set(l.copy(brush = desk.look.brush)) } }
        row("Show or hide films", films)
        if (saved) row("Replace the last saved picture") { desk.keep(); app.scope.launch { app.library[desk.id]?.let { p -> runCatching { app.darkroom.save(p, over = true) }.fold({ uri -> app.library.change(p.id) { it.printed(uri.toString(), p.look) }; say("The last picture was replaced") }, { say("Not saved: ${it.message}") }) } } }
        if ((com.kamcig.film.Cabinet.recipe(desk.look.film)?.layers ?: 3) <= 3) row("Grain microscope", scope)
        if (app.settings.clips && desk.look.filter != Filter.NONE) row("Save as clip") { desk.keep(); app.darkroom.film(desk.id, say) }
        row("Save the original as DNG") { app.darkroom.originals(listOf(desk.id), say) }
        row("Export as 32-bit HDR TIFF") { desk.keep(); app.darkroom.export(listOf(desk.id), say) }
        app.library[desk.id]?.saved?.let { row("Open in gallery") { open(it) } }
        row("Share the original DNG", shareOriginal)
    }
}

/** Chooses what the strip below shows. A dot reminds you that something is chosen on the other side. */
@Composable private fun Tab(text: String, on: Boolean, used: Boolean, onPick: () -> Unit) = Row(Modifier.height(36.dp).clickable(role = Role.Tab, onClick = onPick).padding(horizontal = 8.dp).semantics { selected = on }, verticalAlignment = Alignment.CenterVertically) {
    Text(text, Type.label, color = if (on) Ink.text else Ink.soft); if (used && !on) Box(Modifier.padding(start = 5.dp).size(5.dp).background(Ink.hot, androidx.compose.foundation.shape.CircleShape)) }

/** The photo on every film, live. */
@Composable fun FilmStrip(all: List<Film>, selected: String, picture: (Film) -> Bitmap?, turn: Int, modifier: Modifier = Modifier, onPick: (Film) -> Unit) = Strip(all, Films[selected], { it.id }, { it.name }, picture, turn, modifier, onPick)

/** Small pictures to choose from; the chosen one is framed and scrolled into view. */
@Composable fun <T> Strip(all: List<T>, chosen: T, key: (T) -> String, name: (T) -> String, picture: (T) -> Bitmap?, turn: Int, modifier: Modifier = Modifier, onPick: (T) -> Unit) {
    val list = rememberLazyListState(); LaunchedEffect(chosen) { val i = all.indexOf(chosen); if (list.layoutInfo.visibleItemsInfo.none { it.index == i && it.offset >= 0 && it.offset + it.size <= list.layoutInfo.viewportEndOffset }) list.animateScrollToItem(max(0, i - 1)) }
    LazyRow(modifier.fillMaxWidth().height(106.dp), list, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(all, key = { key(it) }) { f -> val on = f == chosen
            Column(Modifier.width(78.dp).clip(RoundedCornerShape(4.dp)).clickable(onClickLabel = name(f)) { onPick(f) }.semantics(true) { contentDescription = name(f) + if (on) ", chosen" else "" }, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(78.dp, 64.dp).background(Ink.raised, RoundedCornerShape(4.dp)).then(if (on) Modifier.border(2.5.dp, Ink.hot, RoundedCornerShape(4.dp)) else Modifier).padding(if (on) 4.dp else 0.dp).clip(RoundedCornerShape(3.dp))) {
                    picture(f)?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize().rotate(turn.toFloat()), contentScale = ContentScale.Crop) }
                }
                Text(name(f), Type.small, Modifier.padding(top = 3.dp), if (on) Ink.text else Ink.soft, lines = 1)
            }
        }
    }
}

/**
 * Shows a photo upright; pinch to zoom, double tap for real pixels, hold to compare. The quick picture is replaced by the sharp one as soon as it is ready.
 * [onSlide]: one finger drags something over the photo while it is not zoomed in: way in parts of the upright whole photo, and whether the finger has just begun.
 * [onPaint]: one finger paints: from, to (0..1 over the whole photo as it lies in the file), radius in parts of its width, and whether a stroke begins.
 */
@Composable fun Viewer(quick: Picture?, sharp: Picture?, modifier: Modifier, onHold: (Boolean) -> Unit, onNear: (Boolean) -> Unit, onSlide: ((Offset, Boolean) -> Unit)? = null, brush: androidx.compose.ui.unit.Dp = 26.dp, onPaint: ((Offset, Offset, Float, Boolean) -> Unit)? = null) {
    var room by remember { mutableStateOf(Size.Zero) }; var zoom by remember { mutableFloatStateOf(1f) }; var pan by remember { mutableStateOf(Offset.Zero) }; val scope = rememberCoroutineScope(); val move = remember { Animatable(0f) }
    val info = quick?.info; val w = info?.let { if (it.upright) it.width else it.height }?.toFloat() ?: 1f; val h = info?.let { if (it.upright) it.height else it.width }?.toFloat() ?: 1f; val fit = if (room.width > 0) min(room.width / w, room.height / h) else 1f; val real = max(1f / fit, 2f)
    fun hold(p: Offset, z: Float): Offset { val x = max(0f, (w * fit * z - room.width) / 2); val y = max(0f, (h * fit * z - room.height) / 2); return Offset(p.x.coerceIn(-x, x), p.y.coerceIn(-y, y)) }
    val slide by rememberUpdatedState(onSlide); val paint by rememberUpdatedState(onPaint); val seen by rememberUpdatedState(info); val painting = onPaint != null; val thick by rememberUpdatedState(brush)
    fun whole(p: Offset): Offset? { val i = seen ?: return null; val o = (p - Offset(room.width / 2, room.height / 2) - pan) / (fit * zoom); val q = when (i.turn) { 90 -> Offset(o.y, -o.x); 180 -> -o; 270 -> Offset(-o.y, o.x); else -> o }; return Offset((i.left + i.width / 2f + q.x) / i.wholeWidth, (i.top + i.height / 2f + q.y) / i.wholeHeight) }
    LaunchedEffect(zoom > 1.6f) { onNear(zoom > 1.6f) }
    LaunchedEffect(w, h) { zoom = 1f; pan = Offset.Zero }
    Canvas(modifier.clipToBounds().onSizeChanged { room = it.toSize() }
        .pointerInput(w, h, room, painting) { if (painting) awaitEachGesture {      // painting: one finger; a second one zooms instead
            val first = awaitFirstDown(); val radius = { thick.toPx() / (fit * zoom) / (seen?.wholeWidth ?: 1) }; var last = whole(first.position); var begun = false; first.consume()
            while (true) { val e = awaitPointerEvent(); val c = e.changes.firstOrNull { it.id == first.id } ?: break; if (e.changes.count { it.pressed } > 1) break; val at = whole(c.position); val from = last
                if (from != null && at != null && (at != from || !c.pressed && !begun)) { paint?.invoke(from, at, radius(), !begun); begun = true; last = at }; c.consume(); if (!c.pressed) break } } }
        .pointerInput(w, h, room) { var begun = 0L; detectTransformGestures { c, p, z, _ -> val s = slide; val i = seen
            if (s != null && z == 1f && zoom < 1.02f && i != null) { val now = android.os.SystemClock.uptimeMillis(); val u = if (i.upright) i.wholeWidth else i.wholeHeight; val v = if (i.upright) i.wholeHeight else i.wholeWidth; s(Offset(p.x / fit / u, p.y / fit / v), now - begun > 400); begun = now; return@detectTransformGestures }
            val to = (zoom * z).coerceIn(1f, real * 4); val at = c - Offset(room.width / 2, room.height / 2); pan = hold((pan - at) * (to / zoom) + at + p, to); zoom = to } }
        .pointerInput(w, h, room, painting) { if (!painting) detectTapGestures(onDoubleTap = { c -> val from = zoom; val to = if (zoom > 1.05f) 1f else real; val p0 = pan; val at = c - Offset(room.width / 2, room.height / 2); val p1 = if (to == 1f) Offset.Zero else hold(at - at * (to / from) + p0 * (to / from), to); scope.launch { move.snapTo(0f); move.animateTo(1f) { zoom = from + (to - from) * value; pan = hold(p0 + (p1 - p0) * value, zoom) } } }, onLongPress = { onHold(true) }, onPress = { tryAwaitRelease(); onHold(false) }) }
        .semantics { contentDescription = "Photo. Double tap to zoom, hold to see it without film" }) {
        fun DrawScope.put(p: Picture) { val s = fit * zoom * p.info.width / p.bitmap.width; withTransform({ translate(size.width / 2 + pan.x, size.height / 2 + pan.y); rotate(p.info.turn.toFloat(), Offset.Zero); scale(s, s, Offset.Zero) }) { drawImage(p.bitmap.asImageBitmap(), dstOffset = IntOffset(-p.bitmap.width / 2, -p.bitmap.height / 2), dstSize = IntSize(p.bitmap.width, p.bitmap.height), filterQuality = if (s > 1.5f) FilterQuality.None else FilterQuality.Medium) } }
        (if (zoom > 1.6f) sharp else null)?.let { put(it) } ?: quick?.let { put(it) }
    }
}
