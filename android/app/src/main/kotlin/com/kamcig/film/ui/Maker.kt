package com.kamcig.film.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.kamcig.film.At
import com.kamcig.film.Cabinet
import com.kamcig.film.Film
import com.kamcig.film.Films
import com.kamcig.film.KamcigApp
import com.kamcig.film.Parts
import com.kamcig.film.Picture
import com.kamcig.film.Recipe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

/** Making a film: the photo you came from, the recipe while you change it, and the way back. */
class Lab(private val app: KamcigApp, private val id: String) {
    private val photo = app.library[id]; private val file = app.library.original(id)
    /** The film this one starts from: the photo's own, or a plain colour film if that one has no recipe. */
    val from: Film = photo?.look?.film?.let { Films[it] }?.takeIf { Cabinet.recipe(it.id) != null } ?: Films["cine500"]
    val mine = Films.own.any { it.id == from.id }
    val first: Recipe = Cabinet.recipe(from.id)!!
    var recipe by mutableStateOf(first); private set
    var name by mutableStateOf(if (mine) from.name else "My ${from.name}")
    var part by mutableIntStateOf(0)                                         // 0 .. 5: a layer, FILM or PRINT
    var picture by mutableStateOf<Picture?>(null); private set
    var sharp by mutableStateOf<Picture?>(null); private set
    var before by mutableStateOf(false); var near by mutableStateOf(false); var problem by mutableStateOf<String?>(null)
    private val past = ArrayDeque<Recipe>(); var undoable by mutableIntStateOf(0); private set
    val changed get() = recipe != first
    fun mark() { if (past.lastOrNull() != recipe) { past.addLast(recipe); if (past.size > 80) past.removeFirst(); undoable = past.size } }
    fun turn(r: Recipe) { recipe = r; if (part < At.MOST && part >= r.layers) part = r.layers - 1 }
    fun set(r: Recipe) { if (r != recipe) { mark(); turn(r) } }
    fun undo() { while (past.isNotEmpty()) { val r = past.removeLast(); if (r != recipe) { turn(r); break } }; undoable = past.size }

    /** The look a photo gets with this film: what you decided about the photo itself stays. */
    private fun look(r: Recipe) = (photo?.look ?: from.look).on(Film("", "", "", 0, Cabinet.look(Cabinet.draft(r), r)))
    suspend fun run() = coroutineScope {
        launch { val spare = arrayOfNulls<Bitmap>(3); var n = 0; snapshotFlow { if (before) first else recipe }.conflate().collect { r -> attempt { picture = app.quick.picture(file, 2, look(r), spare[n], photo?.meter).also { spare[n] = it.bitmap; n = (n + 1) % 3 }; problem = null } } }
        launch { val large = arrayOfNulls<Bitmap>(2); var n = 0; snapshotFlow { (if (before) first else recipe) to near }.collectLatest { (r, close) -> sharp = null; if (close) { delay(300); attempt { sharp = app.full.picture(file, 1, look(r), large[n], photo?.meter).also { large[n] = it.bitmap; n = 1 - n } } } } }
    }
    private suspend fun attempt(what: suspend () -> Unit) = try { what() } catch (e: CancellationException) { throw e } catch (e: Exception) { problem = e.message ?: "This film cannot be shown" }
    /** Keeps the film and puts it into the photo. [new]: beside the one it came from, otherwise in its place. */
    fun save(new: Boolean): Film { val f = Cabinet.save(name.trim().ifEmpty { "My film" }.take(30), recipe, from.id.takeIf { mine && !new }); app.library.change(id) { it.copy(look = it.look.on(f), version = it.version + 1) }; app.thumbs(listOf(id)); return f }
    fun close() = Cabinet.tidy(app.films())
    companion object { const val FILM = 6; const val PRINT = 7 }
}

/** One property on a ring. [every]: which notches get a long line. */
internal class Knob(val name: String, val help: String, val count: Int, val at: (Recipe) -> Int, val put: (Recipe, Int) -> Recipe, val every: Int = 10, val text: (Recipe) -> String)
/** A property with a few fixed choices. */
internal class Pick(val name: String, val text: (Recipe) -> String, val next: (Recipe) -> Recipe)
private fun even(name: String, help: String, from: Float, to: Float, step: Float, every: Int, get: (Recipe) -> Float, put: (Recipe, Float) -> Recipe, text: (Float) -> String) =
    Knob(name, help, ((to - from) / step).roundToInt() + 1, { ((get(it) - from) / step).roundToInt().coerceIn(0, ((to - from) / step).roundToInt()) }, { r, i -> put(r, from + i * step) }, every) { text(get(it)) }
private fun percent(v: Float) = "${(100 * v).roundToInt()}%"
private fun signed(v: Float, digits: Int = 1) = if (abs(v) < .5f / 10f.pow(digits)) "0" else "%+.${digits}f".format(v)
private const val NM = "nm"
/** Where the sensitivity of a real layer peaks, for the colour of its dot and the number beside "Colour". */
internal fun peak(r: Recipe, k: Int, p: Parts): Float = if (r.of(k, At.PEAK) > 0) r.of(k, At.PEAK) else when { p.sens.getOrElse(r.of(k, At.SENS).toInt()) { "" }.endsWith("/red") -> 650f; p.sens.getOrElse(r.of(k, At.SENS).toInt()) { "" }.endsWith("/green") -> 545f; p.sens.getOrElse(r.of(k, At.SENS).toInt()) { "" }.endsWith("/blue") -> 440f; p.sens.getOrElse(r.of(k, At.SENS).toInt()) { "" }.endsWith("/cyan") -> 520f; else -> 550f } + r.of(k, At.SHIFT)
/** About the colour of light of one wavelength, bright enough to be seen on grey. */
internal fun spectral(nm: Float): Color {
    fun b(m: Float, w: Float) = exp(-((nm - m) / w).pow(2))
    return Color((.25f + b(620f, 55f) + .5f * b(405f, 28f) + if (nm > 620) .6f else 0f).coerceAtMost(1f), (.25f + b(545f, 42f)).coerceAtMost(1f), (.25f + b(450f, 38f)).coerceAtMost(1f)) }
private val COLOURS = listOf("red", "green", "blue"); private val DYES = listOf("cyan", "magenta", "yellow")

internal fun layerKnobs(r: Recipe, k: Int): List<Knob> = buildList {
    val single = r.of(k, At.PEAK) > 0; val dye = r.of(k, At.DYE_PEAK) > 0
    add(even("Speed", "How much light the layer needs, in stops. More: it answers earlier", -6f, 6f, .1f, 10, { it.of(k, At.SPEED) }, { q, v -> q.with(k, At.SPEED, v) }) { signed(it) })
    if (single) { add(even("Colour", "The light this layer sees best", 380f, 740f, 5f, 4, { it.of(k, At.PEAK) }, { q, v -> q.with(k, At.PEAK, v) }) { "${it.roundToInt()} $NM" }); add(even("Width", "How wide a band of colours it sees", 20f, 300f, 5f, 4, { it.of(k, At.WIDE) }, { q, v -> q.with(k, At.WIDE, v) }) { "${it.roundToInt()} $NM" }) }
    else add(even("Colour", "Moves what the layer sees towards blue or red", -120f, 120f, 2f, 10, { it.of(k, At.SHIFT) }, { q, v -> q.with(k, At.SHIFT, v) }) { signed(it, 0) + if (it == 0f) "" else " $NM" })
    add(even("Contrast", "How steeply its dye grows with light", .3f, 3f, .05f, 10, { it.of(k, At.CONTRAST) }, { q, v -> q.with(k, At.CONTRAST, v) }, ::percent))
    add(even("Density", "How much dye it can form at most", 0f, 3f, .05f, 10, { it.of(k, At.DENSITY) }, { q, v -> q.with(k, At.DENSITY, v) }, ::percent))
    if (dye) { add(even("Dye colour", "The light its dye swallows in the negative", 380f, 740f, 5f, 4, { it.of(k, At.DYE_PEAK) }, { q, v -> q.with(k, At.DYE_PEAK, v) }) { "${it.roundToInt()} $NM" }); add(even("Dye width", "Narrow dyes are pure, wide ones grey", 20f, 300f, 5f, 4, { it.of(k, At.DYE_WIDE) }, { q, v -> q.with(k, At.DYE_WIDE, v) }) { "${it.roundToInt()} $NM" }) }
    else add(even("Dye colour", "Moves the light its dye swallows", -80f, 80f, 2f, 10, { it.of(k, At.DYE_SHIFT) }, { q, v -> q.with(k, At.DYE_SHIFT, v) }) { signed(it, 0) + if (it == 0f) "" else " $NM" })
    add(even("Dye strength", "How deep the colour of the dye is", 0f, 2.5f, .05f, 10, { it.of(k, At.DYE_AMOUNT) }, { q, v -> q.with(k, At.DYE_AMOUNT, v) }, ::percent))
    add(Knob("Crystals", "Width of the silver crystals. Twice as wide: coarser grain, two stops faster", 49, { (8 * log2(it.of(k, At.CRYSTAL) / it.of(k, At.CRYSTAL0))).roundToInt().coerceIn(-24, 24) + 24 }, { q, i -> q.with(k, At.CRYSTAL, Recipe.notch(q.of(k, At.CRYSTAL0), i - 24)) }, 8) { "%.2f µm".format(it.of(k, At.CRYSTAL)) })
    add(even("Packing", "How densely the crystals lie. Fewer: coarser grain", .2f, 4f, .1f, 5, { it.of(k, At.COVERAGE) }, { q, v -> q.with(k, At.COVERAGE, v) }, ::percent))
    add(even("Mixture", "How much the crystals differ in size. More: a few large ones do the work", 0f, 1.5f, .05f, 5, { it.of(k, At.SPREAD) }, { q, v -> q.with(k, At.SPREAD, v) }, ::percent))
    add(even("Dye clouds", "Radius of the dye around a developed crystal", .5f, 15f, .25f, 4, { it.of(k, At.CLOUD) }, { q, v -> q.with(k, At.CLOUD, v) }) { "%.1f µm".format(it) })
    add(even("Scatter", "How far light spreads inside the layer", .3f, 12f, .1f, 10, { it.of(k, At.CORE) }, { q, v -> q.with(k, At.CORE, v) }) { "%.1f µm".format(it) })
    add(even("Haze", "Share of the light that spreads further", 0f, 1f, .02f, 10, { it.of(k, At.TAIL_SHARE) }, { q, v -> q.with(k, At.TAIL_SHARE, v) }, ::percent))
    add(even("Haze reach", "How far that share spreads", 1f, 40f, .5f, 10, { it.of(k, At.TAIL) }, { q, v -> q.with(k, At.TAIL, v) }) { "%.1f µm".format(it) })
    add(even("Glow", "Light that comes back from the film base: the red halo around lamps", 0f, 1f, .01f, 10, { it.of(k, At.HALATION) }, { q, v -> q.with(k, At.HALATION, v) }, ::percent))
    for (j in 0 until r.layers) add(even(if (j == k) "Holds itself" else "Holds layer ${j + 1}", if (j == k) "Holds itself back while developing: sharper edges, softer contrast" else "Holds another layer back while developing: purer colours", 0f, 1.5f, .02f, 10, { it.holds(k, j) }, { q, v -> q.holding(k, j, v) }) { "%.2f".format(it) })
}
internal fun layerPicks(r: Recipe, k: Int, p: Parts): List<Pick> {
    val base = p.base.getOrElse(r[At.BASE].toInt()) { "kodak_vision3_500t" }
    fun sees(q: Recipe) = p.sens.getOrElse(q.of(k, At.SENS).toInt()) { "" }
    fun dye(q: Recipe) = p.dye.getOrElse(q.of(k, At.DYE).toInt()) { "" }
    // measured layers of this very film, one that sees everything, and a single band of colour
    val light = COLOURS.map { "$base/$it" } + listOf("fuji400h/cyan", "mono400/silver") + if (sees(r).substringBefore('/') != base && sees(r) !in listOf("fuji400h/cyan", "mono400/silver")) listOf(sees(r)) else emptyList()
    return listOf(Pick("Sees", { q -> if (q.of(k, At.PEAK) > 0) "One colour" else sees(q).substringAfter('/').let { if (it == "silver") "All" else it.replaceFirstChar(Char::uppercase) } }) { q ->
            val i = if (q.of(k, At.PEAK) > 0) light.size else light.indexOf(sees(q)); val n = (i + 1) % (light.size + 1); if (n == light.size) q.with(k, At.PEAK, peak(q, k, p).coerceIn(380f, 740f)).with(k, At.WIDE, 60f) else q.with(k, At.PEAK, 0f).with(k, At.SHIFT, 0f).with(k, At.SENS, p.sens.indexOf(light[n]).toFloat()) },
        Pick("Forms", { q -> if (q.of(k, At.DYE_PEAK) > 0) if (q.of(k, At.DYE_WIDE) > 1000) "Grey" else "One colour" else COLOURS.indexOf(dye(q).substringAfter('/')).let { DYES.getOrElse(it) { "Dye" } }.replaceFirstChar(Char::uppercase) }) { q ->
            val now = if (q.of(k, At.DYE_PEAK) > 0) 3 else COLOURS.indexOf(dye(q).substringAfter('/')); val n = (now + 1) % 4; if (n == 3) q.with(k, At.DYE_PEAK, 545f).with(k, At.DYE_WIDE, 80f) else q.with(k, At.DYE_PEAK, 0f).with(k, At.DYE_SHIFT, 0f).with(k, At.DYE, p.dye.indexOf("$base/${COLOURS[n]}").toFloat()) })
}
internal val filmKnobs = listOf(
    even("Balance", "The light in which white looks white on this film", 2000f, 10000f, 100f, 10, { it[At.LIGHT] }, { r, v -> r.with(At.LIGHT, v) }) { "${it.roundToInt()} K" },
    even("Base", "Thickness of the plastic. Thicker: wider glow", 25f, 400f, 5f, 5, { it[At.BASE_UM] }, { r, v -> r.with(At.BASE_UM, v) }) { "${it.roundToInt()} µm" },
    even("Camera back", "How much light the plate behind the film sends back", 0f, 1f, .05f, 5, { it[At.PLATE] }, { r, v -> r.with(At.PLATE, v) }, ::percent),
    even("Mood", "How much of the light's own colour stays while White is on Auto", 0f, 1f, .05f, 5, { it[At.MOOD] }, { r, v -> r.with(At.MOOD, v) }, ::percent),
    even("Grain", "Where the Grain slider starts. 100%: as the crystals make it", 0f, 6f, .1f, 10, { it[At.GRAIN] }, { r, v -> r.with(At.GRAIN, v) }, ::percent))
internal val turnedKnobs = listOf(
    even("Layers hold", "Light each layer takes away from the next, as density", 0f, 2f, .05f, 5, { it[At.ABSORB] }, { r, v -> r.with(At.ABSORB, v) }) { "%.2f".format(it) },
    even("Yellow filter", "Density of the filter that now protects the blue layer", 0f, 3f, .05f, 5, { it[At.YELLOW] }, { r, v -> r.with(At.YELLOW, v) }) { "%.2f".format(it) },
    even("Blue light", "How much blue the red and green layers catch without that filter", 0f, 2f, .05f, 5, { it[At.BLUE] }, { r, v -> r.with(At.BLUE, v) }, ::percent))
internal val printKnobs = listOf(
    even("Brightness", "How bright middle grey is printed", .04f, .4f, .005f, 10, { it[At.MID0] }, { r, v -> (if (r[At.LAMP_SET] == 1f && r[At.LAMP_MID] == 0f) r.with(At.LAMP_MID, r[At.MID0]) else r).with(At.MID1, r[At.MID1] * v / r[At.MID0]).with(At.MID0, v) }, ::percent),      // filters with fixed values: note the brightness they were made for, so that they can follow
    even("Paper", "Mixes soft and hard paper. The Punch slider starts here", 0f, 1.5f, .05f, 10, { it[At.PUNCH] }, { r, v -> r.with(At.PUNCH, v) }, ::percent),
    lamp(0, "Cyan–Red", "Colour filter in the enlarger"), lamp(1, "Magenta–Green", "Colour filter in the enlarger"), lamp(2, "Yellow–Blue", "Colour filter in the enlarger"))
/** The enlarger's filters. Films that find their neutral grey by themselves keep doing so; the ring then adds to it. */
private fun lamp(c: Int, name: String, help: String) = even(name, help, -1.5f, 1.5f, .01f, 10, { if (it[At.LAMP_SET] == 0f) 0f else it[At.LAMP + c] }, { r, v -> (if (r[At.LAMP_SET] == 0f) r.with(At.LAMP_SET, 2f) else r).with(At.LAMP + c, v) }) { signed(it, 2) }
private val WIDTHS = listOf(36f to "35 mm", 56f to "6 × 4.5", 70f to "6 × 7", 12.5f to "Super 16", 24.9f to "Super 35")
internal val filmPicks = listOf(
    Pick("Negative", { r -> WIDTHS.minBy { abs(it.first - r[At.WIDTH]) }.second }) { r -> val i = WIDTHS.indices.minBy { abs(WIDTHS[it].first - r[At.WIDTH]) }; r.with(At.WIDTH, WIDTHS[(i + 1) % WIDTHS.size].first) },
    Pick("Loaded", { r -> if (r[At.TURNED] > 0) "Back to front" else "Normal" }) { r -> if (r[At.TURNED] > 0) r.with(At.TURNED, 0f) else r.with(At.TURNED, 1f).let { if (it[At.ABSORB] == 0f) it.with(At.ABSORB, .9f).with(At.YELLOW, 1f).with(At.BLUE, 1.2f) else it } },
    Pick("Green tint", { r -> if (r[At.PLAIN].toInt() and 2 != 0) "Kept" else "Removed" }) { r -> r.with(At.PLAIN, (r[At.PLAIN].toInt() xor 2).toFloat()) },      // of neon light, as far as Mood lets the light's colour through
    Pick("Metering", { r -> if (r[At.AUTO] > 0) "Auto" else "As shot" }) { r -> r.with(At.AUTO, if (r[At.AUTO] > 0) 0f else 1f) })
/** Papers by the names people know. */
internal fun paper(id: String) = when (id) { "kodak_portra_endura" -> "Portra Endura"; "kodak_supra_endura" -> "Supra Endura"; "kodak_ultra_endura" -> "Ultra Endura"; "fujifilm_crystal_archive_typeii" -> "Crystal Archive"; "kodak_2383" -> "Cinema 2383"; "kodak_2393" -> "Premier 2393"; "fujifilm_fcp" -> "Fuji F-CP"; else -> if (id.startsWith("ilford_multigrade_")) "Black-white ${id.removePrefix("ilford_multigrade_")}" else id }
internal fun printPicks(p: Parts) = listOf(At.PAPER0 to "Soft paper", At.PAPER1 to "Hard paper").map { (at, name) -> Pick(name, { r -> paper(p.paper.getOrElse(r[at].toInt()) { "" }) }) { r -> r.with(at, ((r[at].toInt() + 1) % p.paper.size).toFloat()) } } +
    Pick("Filters", { r -> if (r[At.LAMP_SET] == 0f) "Neutral" else "By hand" }) { r -> if (r[At.LAMP_SET] == 0f) r.with(At.LAMP_SET, 2f) else r.with(At.LAMP_SET, 0f).with(At.LAMP, 0f).with(At.LAMP + 1, 0f).with(At.LAMP + 2, 0f) }

@Composable fun FilmMaker(app: KamcigApp, id: String, onBack: () -> Unit, say: (String) -> Unit) {
    val b = remember(id) { Lab(app, id) }; val p = Cabinet.parts; LaunchedEffect(b) { b.run() }; DisposableEffect(b) { onDispose { b.close() } }
    var knob by remember { mutableIntStateOf(0) }; var leave by remember { mutableStateOf(false) }; val r = b.recipe; val part = b.part
    fun back() { if (b.changed && !leave) { leave = true; say("Not saved yet. Go back once more to leave it") } else onBack() }
    BackHandler { back() }; LaunchedEffect(r) { leave = false }
    val knobs = when (part) { Lab.FILM -> filmKnobs + if (r[At.TURNED] > 0) turnedKnobs else emptyList(); Lab.PRINT -> printKnobs; else -> remember(r.layers, part, r.of(part, At.PEAK) > 0, r.of(part, At.DYE_PEAK) > 0) { layerKnobs(r, part) } }
    val picks = when (part) { Lab.FILM -> filmPicks; Lab.PRINT -> printPicks(p); else -> layerPicks(r, part, p) }; val k = knobs[knob.coerceIn(knobs.indices)]
    Column(Modifier.fillMaxSize().background(Ink.paper).statusBarsPadding().navigationBarsPadding()) {
        Bar {
            IconKey(Icons.AutoMirrored.Filled.ArrowBack, "Back", onClick = ::back)
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                BasicTextField(b.name, { b.name = it.take(30) }, Modifier.fillMaxWidth().semantics { contentDescription = "Name of the film" }, textStyle = Type.head, singleLine = true, cursorBrush = SolidColor(Ink.hot), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done))
                Text(if (b.mine) "Your film" else "Copy of ${b.from.name}", Type.small, lines = 1)
            }
            IconKey(UndoIcon, "Undo", enabled = b.undoable > 0) { b.undo() }
            if (b.mine) IconKey(Icons.Filled.Delete, "Take this film off the shelf") { Cabinet.remove(b.from.id); say("${b.from.name} is gone from the list. Photos taken with it keep their look"); onBack() }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Viewer(b.picture, b.sharp, Modifier.fillMaxSize(), onHold = { b.before = it }, onNear = { b.near = it })
            if (b.before) Text("Before", Type.label, Modifier.align(Alignment.TopCenter).padding(12.dp).background(Ink.black.copy(alpha = .7f), RoundedCornerShape(4.dp)).padding(horizontal = 10.dp, vertical = 5.dp))
            b.problem?.let { Text(it, Type.body, Modifier.align(Alignment.Center).padding(32.dp).background(Ink.black.copy(alpha = .7f), RoundedCornerShape(4.dp)).padding(12.dp)) }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            for (i in 0 until r.layers) Chip("Layer ${i + 1}", part == i, spectral(peak(r, i, p))) { b.part = i; knob = 0 }
            if (r.layers < At.MOST) Chip("+", false, null, "Add a layer") { b.set(r.plus(part.coerceAtMost(r.layers - 1))); b.part = r.layers; knob = 0 }
            Chip("Film", part == Lab.FILM, null) { b.part = Lab.FILM; knob = 0 }; Chip("Print", part == Lab.PRINT, null) { b.part = Lab.PRINT; knob = 0 }
        }
        Text(k.help, Type.small, Modifier.padding(horizontal = 20.dp).height(34.dp), lines = 2)
        Ring(k.count, k.at(r), k.name, { k.text(k.put(r, it)) }, { b.turn(k.put(b.recipe, it)) }, home = if (part >= At.MOST || part < b.first.layers) k.at(b.first) else -1, mark = { it % k.every == 0 }, onStart = b::mark)
        Row(Modifier.horizontalScroll(rememberScrollState()).height(56.dp).padding(horizontal = 8.dp)) {
            picks.forEach { x -> ValueKey(x.name, x.text(r), false, changed = (part >= At.MOST || part < b.first.layers) && x.text(r) != x.text(b.first)) { b.set(x.next(r)) } }
            knobs.forEachIndexed { i, x -> ValueKey(x.name, x.text(r), x === k, changed = (part >= At.MOST || part < b.first.layers) && x.at(r) != x.at(b.first)) { knob = i } }
            if (part < At.MOST && r.layers > 1) ValueKey("This layer", "Remove", false) { b.set(r.minus(part)); knob = 0 }
        }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Text(if (!b.changed) "Change anything you like. Hold the photo to compare" else "${r.layers} ${if (r.layers == 1) "layer" else "layers"}, ${signed(Recipe.faster(r) - Recipe.faster(b.first))} stops", Type.small, Modifier.weight(1f), lines = 2)
            if (b.mine) SideKey("Save as new", enabled = b.changed) { val f = b.save(true); say("${f.name} is on the shelf"); onBack() }
            MainKey("Save", enabled = b.changed || b.name != b.from.name) { val f = b.save(false); say("${f.name} is on the shelf"); onBack() }
        }
    }
}
/** A part of the film to work on; the dot shows the light a layer sees. */
@Composable private fun Chip(text: String, on: Boolean, dot: Color?, spoken: String = text, onClick: () -> Unit) = Row(Modifier.height(40.dp).background(if (on) Ink.raised else Color.Transparent, RoundedCornerShape(20.dp)).border(1.dp, if (on) Ink.hot else Ink.line, RoundedCornerShape(20.dp)).clickable(role = Role.Tab, onClickLabel = spoken, onClick = onClick).padding(horizontal = 14.dp).clearAndSetSemantics { selected = on; contentDescription = spoken; role = Role.Tab; onClick(spoken) { onClick(); true } }, Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
    if (dot != null) Box(Modifier.size(10.dp).background(dot, CircleShape)); Text(text, Type.label, color = if (on) Ink.text else Ink.soft) }
