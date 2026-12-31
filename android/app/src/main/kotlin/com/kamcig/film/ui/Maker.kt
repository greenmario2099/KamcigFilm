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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Share
import androidx.compose.runtime.key
import androidx.compose.ui.draw.clip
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
import com.kamcig.film.Look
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

/** Making a film from [film], or changing it if it is yours: the recipe while you turn it, and the way back. The photo [id] only shows what you do and keeps its own look. */
class Lab(private val app: KamcigApp, private val id: String, film: String) {
    private val photo = app.library[id]; private val file = app.library.original(id)
    /** The film this one starts from; a plain colour film if that one has no recipe. */
    val from: Film = Films[film].takeIf { Cabinet.recipe(it.id) != null } ?: Films["cine500"]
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

    /** Without a switch of the photo's own: here the film decides between paper and scanner, or turning the paper would show nothing. */
    private fun bare(l: Look) = l.copy(scanned = Films[l.film].look.scanned)
    /** The look a photo gets with this film: what you decided about the photo itself stays. */
    private fun look(r: Recipe) = bare(photo?.look ?: from.look).on(Film("", "", "", 0, Cabinet.look(Cabinet.draft(r), r)))
    suspend fun run() = coroutineScope {
        launch { val spare = arrayOfNulls<Bitmap>(3); var n = 0; snapshotFlow { if (before) first else recipe }.conflate().collect { r -> attempt { picture = app.quick.picture(file, 2, look(r), spare[n], photo?.meter).also { spare[n] = it.bitmap; n = (n + 1) % 3 }; problem = null } } }
        launch { val large = arrayOfNulls<Bitmap>(2); var n = 0; snapshotFlow { (if (before) first else recipe) to near }.collectLatest { (r, close) -> sharp = null; if (close) { delay(300); attempt { sharp = app.full.picture(file, 1, look(r), large[n], photo?.meter).also { large[n] = it.bitmap; n = 1 - n } } } } }
    }
    private suspend fun attempt(what: suspend () -> Unit) = try { what() } catch (e: CancellationException) { throw e } catch (e: Exception) { problem = e.message ?: "This film cannot be shown" }
    /** Keeps the film. [new]: beside the one it came from, otherwise in its place. */
    fun save(new: Boolean): Film { val f = Cabinet.save(name.trim().ifEmpty { "My film" }.take(30), recipe, from.id.takeIf { mine && !new }); if (mine && !new) app.settings.renamed(from.id, f.id); return f }
    fun close() = Cabinet.tidy(app.films())
    companion object { const val FILM = 6; const val PRINT = 7 }
}

/** One property on a ring. [every]: which notches get a long line. */
internal class Knob(val name: String, val help: String, val count: Int, val at: (Recipe) -> Int, val put: (Recipe, Int) -> Recipe, val every: Int = 10, /** A colour to show beside the value. */ val dot: ((Recipe) -> Color)? = null, val text: (Recipe) -> String) { fun with(dot: (Recipe) -> Color) = Knob(name, help, count, at, put, every, dot, text) }
/** A property with a few fixed choices, all of them on one wheel. */
internal class Pick(val name: String, val help: String, val options: List<String>, val at: (Recipe) -> Int, val put: (Recipe, Int) -> Recipe) { fun text(r: Recipe) = options.getOrElse(at(r)) { "" } }
/** Settings that belong together. */
internal class Section(val title: String, val picks: List<Pick>, val knobs: List<Knob>)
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
/** How the dye of layer [k] looks against white light: the light it lets through, seen by the eye (colour matching functions after Wyman and others, 2013). Taken at full strength, so that a weak dye can be told apart as well. */
internal fun dyeColour(r: Recipe, k: Int, p: Parts): Color {
    val own = p.dyes.getOrNull(r.of(k, At.DYE).toInt()); val top = own?.max()?.coerceAtLeast(1e-3f) ?: 1f; val peak = r.of(k, At.DYE_PEAK); val wide = r.of(k, At.DYE_WIDE); val shift = r.of(k, At.DYE_SHIFT)
    fun lobe(w: Float, m: Float, a: Float, b: Float) = exp(-.5f * ((w - m) / if (w < m) a else b).pow(2))
    val s = FloatArray(3); val white = FloatArray(3)
    for (i in 0 until 81) { val w = 380f + 5 * i; val d = if (peak > 0) exp(-4 * kotlin.math.ln(2f) * ((w - peak) / wide).pow(2)) else { val at = (i - shift / 5).coerceIn(0f, 80f); val j = at.toInt().coerceAtMost(79); own?.let { (it[j] + (it[j + 1] - it[j]) * (at - j)) / top } ?: 0f }; val t = 10f.pow(-1.2f * d)
        val eye = floatArrayOf(1.056f * lobe(w, 599.8f, 37.9f, 31f) + .362f * lobe(w, 442f, 16f, 26.7f) - .065f * lobe(w, 501.1f, 20.4f, 26.2f), .821f * lobe(w, 568.8f, 46.9f, 40.5f) + .286f * lobe(w, 530.9f, 16.3f, 31.1f), 1.217f * lobe(w, 437f, 11.8f, 36f) + .681f * lobe(w, 459f, 26f, 13.8f)); for (c in 0..2) { s[c] += t * eye[c]; white[c] += eye[c] } }
    val x = .9505f * s[0] / white[0]; val y = s[1] / white[1]; val z = 1.089f * s[2] / white[2]; fun show(v: Float) = v.coerceIn(0f, 1f).let { if (it <= .0031308f) 12.92f * it else 1.055f * it.pow(1 / 2.4f) - .055f }
    return Color(show(3.2406f * x - 1.5372f * y - .4986f * z), show(-.9689f * x + 1.8758f * y + .0415f * z), show(.0557f * x - .204f * y + 1.057f * z)) }
private val COLOURS = listOf("red", "green", "blue"); private val DYES = listOf("cyan", "magenta", "yellow")

internal fun layerKnobs(r: Recipe, k: Int): List<Knob> = buildList {
    val single = r.of(k, At.PEAK) > 0; val dye = r.of(k, At.DYE_PEAK) > 0
    add(even("Speed", "How much light the layer needs, in stops. More: it answers earlier", -6f, 6f, .1f, 10, { it.of(k, At.SPEED) }, { q, v -> q.with(k, At.SPEED, v) }) { signed(it) })
    if (single) { add(even("Colour", "The light this layer sees best", 380f, 740f, 5f, 4, { it.of(k, At.PEAK) }, { q, v -> q.with(k, At.PEAK, v) }) { "${it.roundToInt()} $NM" }); add(even("Width", "How wide a band of colours it sees", 20f, 300f, 5f, 4, { it.of(k, At.WIDE) }, { q, v -> q.with(k, At.WIDE, v) }) { "${it.roundToInt()} $NM" }) }
    else add(even("Colour", "Moves what the layer sees towards blue or red", -120f, 120f, 2f, 10, { it.of(k, At.SHIFT) }, { q, v -> q.with(k, At.SHIFT, v) }) { signed(it, 0) + if (it == 0f) "" else " $NM" })
    add(even("Contrast", "How steeply its dye grows with light", .3f, 3f, .05f, 10, { it.of(k, At.CONTRAST) }, { q, v -> q.with(k, At.CONTRAST, v) }, ::percent))
    add(even("Density", "How much dye it can form at most", 0f, 3f, .05f, 10, { it.of(k, At.DENSITY) }, { q, v -> q.with(k, At.DENSITY, v) }, ::percent))
    if (dye && r.of(k, At.DYE_WIDE) > 1000) Unit      // silver is grey, whatever its colour is set to
    else if (dye) { add(even("Dye colour", "The light its dye swallows in the negative", 380f, 740f, 5f, 4, { it.of(k, At.DYE_PEAK) }, { q, v -> q.with(k, At.DYE_PEAK, v) }) { "${it.roundToInt()} $NM" }); add(even("Dye width", "Narrow dyes are pure, wide ones grey", 20f, 300f, 5f, 4, { it.of(k, At.DYE_WIDE) }, { q, v -> q.with(k, At.DYE_WIDE, v) }) { "${it.roundToInt()} $NM" }) }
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
/** [first]: the film as it was before you changed it. Layers of its own, measured or solved, stay on the wheel while you try others. */
internal fun layerPicks(r: Recipe, k: Int, p: Parts, first: Recipe): List<Pick> {
    val base = p.base.getOrElse(r[At.BASE].toInt()) { "kodak_vision3_500t" }; val special = listOf("fuji400h/cyan", "mono400/silver")
    fun sees(q: Recipe) = p.sens.getOrElse(q.of(k, At.SENS).toInt()) { "" }
    fun dye(q: Recipe) = p.dye.getOrElse(q.of(k, At.DYE).toInt()) { "" }
    val known = COLOURS.map { "$base/$it" } + special; val own = listOfNotNull(if (k < first.layers) sees(first) else null, sees(r)).distinct().filter { it !in known && it.isNotEmpty() }; val light = known + own
    fun name(s: String) = s.substringAfter('/').let { if (it == "silver") "All" else it.replaceFirstChar(Char::uppercase) }
    return listOf(
        Pick("Sees", "Which light the layer answers to: that of a real film's layer, or one band of colour you choose", light.map { if (it in own) "${name(it)}, its own" else name(it) } + "One colour", { q -> if (q.of(k, At.PEAK) > 0) light.size else light.indexOf(sees(q)).coerceAtLeast(0) }) { q, n ->
            if (n == light.size) { if (q.of(k, At.PEAK) > 0) q else q.with(k, At.PEAK, peak(q, k, p).coerceIn(380f, 740f)).with(k, At.WIDE, 60f) } else q.with(k, At.PEAK, 0f).with(k, At.SHIFT, 0f).with(k, At.SENS, p.sens.indexOf(light[n]).toFloat()) },
        Pick("Forms", "The dye that grows in this layer", DYES.map { it.replaceFirstChar(Char::uppercase) } + "One colour" + "Grey", { q -> if (q.of(k, At.DYE_PEAK) > 0) if (q.of(k, At.DYE_WIDE) > 1000) 4 else 3 else COLOURS.indexOf(dye(q).substringAfter('/')).coerceAtLeast(0) }) { q, n ->
            when (n) { 4 -> q.with(k, At.DYE_PEAK, 560f).with(k, At.DYE_WIDE, 6000f); 3 -> q.with(k, At.DYE_PEAK, 545f).with(k, At.DYE_WIDE, 80f); else -> q.with(k, At.DYE_PEAK, 0f).with(k, At.DYE_SHIFT, 0f).with(k, At.DYE, p.dye.indexOf("$base/${COLOURS[n]}").toFloat()) } })
}
/** Everything about a layer, in the order in which light and developer meet it. */
internal fun layerSections(r: Recipe, k: Int, p: Parts, first: Recipe): List<Section> {
    val knobs = layerKnobs(r, k); val (sees, forms) = layerPicks(r, k, p, first); fun of(vararg n: String) = knobs.filter { it.name in n }
    return listOf(Section("Light", listOf(sees), of("Speed", "Colour", "Width", "Contrast")), Section("Dye", listOf(forms), of("Density", "Dye colour", "Dye width", "Dye strength")), Section("Crystals", emptyList(), of("Crystals", "Packing", "Mixture", "Dye clouds")),
        Section("Scatter and glow", emptyList(), of("Scatter", "Haze", "Haze reach", "Glow")), Section("Holding back", emptyList(), knobs.filter { it.name.startsWith("Holds") }))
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
private val WIDTHS = listOf(12.5f to "Super 16", 21.95f to "Cinema 1.85", 24.9f to "Super 35", 36f to "35 mm", 56f to "6 × 4.5", 70f to "6 × 7")
internal val filmPicks = listOf(
    Pick("Negative", "Size of the picture on the film. Smaller: coarser grain, wider glow", WIDTHS.map { it.second }, { r -> WIDTHS.indices.minBy { abs(WIDTHS[it].first - r[At.WIDTH]) } }) { r, i -> r.with(At.WIDTH, WIDTHS[i].first) },
    Pick("Loaded", "Back to front, light reaches the red layer first, through the film base", listOf("Normal", "Back to front"), { r -> if (r[At.TURNED] > 0) 1 else 0 }) { r, i -> if (i == 0) r.with(At.TURNED, 0f) else r.with(At.TURNED, 1f).let { if (it[At.ABSORB] == 0f) it.with(At.ABSORB, .9f).with(At.YELLOW, 1f).with(At.BLUE, 1.2f) else it } },
    Pick("Green tint", "The green of neon light: taken out, or kept as far as Mood lets the light's colour through", listOf("Removed", "Kept"), { r -> r[At.PLAIN].toInt() shr 1 and 1 }) { r, i -> r.with(At.PLAIN, ((r[At.PLAIN].toInt() and 2.inv()) or (i shl 1)).toFloat()) },
    Pick("Metering", "Whether the app finds the exposure of each photo, or leaves it as shot", listOf("Auto", "As shot"), { r -> if (r[At.AUTO] > 0) 0 else 1 }) { r, i -> r.with(At.AUTO, 1f - i) })
internal fun filmSections(r: Recipe) = listOf(Section("Film", filmPicks, filmKnobs)) + if (r[At.TURNED] > 0) listOf(Section("Back to front", emptyList(), turnedKnobs)) else emptyList()
/** Papers by the names people know. */
internal fun paper(id: String) = when (id) { "kodak_portra_endura" -> "Portra Endura"; "kodak_supra_endura" -> "Supra Endura"; "kodak_ultra_endura" -> "Ultra Endura"; "fujifilm_crystal_archive_typeii" -> "Crystal Archive"; "kodak_2383" -> "Cinema 2383"; "kodak_2393" -> "Premier 2393"; "fujifilm_fcp" -> "Fuji F-CP"; "slide_projector" -> "Projector"; "slide_table" -> "Light table"; "scanner" -> "Scanner"; "scanner_hard" -> "Scanner, hard"; "scanner_mono" -> "Scanner b/w"; "scanner_mono_hard" -> "Scanner b/w, hard"; else -> if (id.startsWith("ilford_multigrade_")) "Black-white ${id.removePrefix("ilford_multigrade_")}" else id }
internal val finishPick = Pick("Finish", "What becomes of the negative: printed on paper, or scanned. The scanner takes the place of both papers; they are kept for when you come back", listOf("Paper", "Scanner"), { r -> if (r.scans) 1 else 0 }) { r, i -> r.finish(i == 1) }
/** [used]: films from version 0.11 may name a scanner as one of their papers. They keep it, but it is no longer offered. */
internal fun printPicks(p: Parts, vararg used: Recipe): List<Pick> { val at_ = p.paper.indices.filter { i -> !p.paper[i].startsWith("scanner") || used.any { it[At.PAPER0].toInt() == i || it[At.PAPER1].toInt() == i } }; val papers = at_.map { paper(p.paper[it]) }
    return listOf(At.PAPER0 to "Soft paper", At.PAPER1 to "Hard paper").map { (at, name) -> Pick(name, if (at == At.PAPER0) "What the film is printed on while Paper is at 0%. Projector and Light table show it without paper, as a slide" else "What it is printed on while Paper is at 100%. Choose both as slide or both as paper", papers, { r -> at_.indexOf(r[at].toInt()).coerceAtLeast(0) }) { r, i -> r.with(at, at_[i].toFloat()) } } +
        Pick("Filters", "Neutral: grey stays grey. By hand: colour the print with the three rings below", listOf("Neutral", "By hand"), { r -> if (r[At.LAMP_SET] == 0f) 0 else 1 }) { r, i -> if (i == 1) { if (r[At.LAMP_SET] == 0f) r.with(At.LAMP_SET, 2f) else r } else r.with(At.LAMP_SET, 0f).with(At.LAMP, 0f).with(At.LAMP + 1, 0f).with(At.LAMP + 2, 0f) } }
/** The scanner's rings: those of the paper that make sense here, and its own. */
internal val scanKnobs = listOf(
    even("Brightness", "How bright middle grey becomes", .04f, .4f, .004f, 10, { if (it[At.SCAN_MID] > 0) it[At.SCAN_MID] else Recipe.GREY }, { r, v -> r.with(At.SCAN_MID, if (abs(v - Recipe.GREY) < .001f) 0f else v) }, ::percent),
    even("Contrast", "0%: normal scanner, 100%: a hard one. The Punch slider starts here", 0f, 1.5f, .05f, 10, { it[At.PUNCH] }, { r, v -> r.with(At.PUNCH, v) }, ::percent),
    even("Density range", "How deep the scanner can see into the negative. Low: bright tones turn white sooner. High: they keep more detail", 1.4f, 4f, .05f, 10, { if (it[At.SCAN_TOP] > 0) it[At.SCAN_TOP] else 2.2f }, { r, v -> r.with(At.SCAN_TOP, if (abs(v - 2.2f) < .01f) 0f else v) }) { "%.2f".format(it) },
    even("Faded black", "Lifts the shadows: how much of the clear film's own haze stays. 0%: it is taken off, black is black", 0f, 1f, .05f, 5, { it[At.SCAN_BLACK] }, { r, v -> r.with(At.SCAN_BLACK, v) }, ::percent))
private fun scanLamp(c: Int, name: String) = even(name, "Colour filter in front of the scanner", -1.5f, 1.5f, .01f, 10, { it[At.SCAN_FILTER + c] }, { r, v -> r.with(At.SCAN_FILTER + c, if (abs(v) < .005f) 0f else v) }) { signed(it, 2) }
internal val scanFilters = listOf(scanLamp(0, "Cyan–Red"), scanLamp(1, "Magenta–Green"), scanLamp(2, "Yellow–Blue"))
internal val scanColours = Pick("Colours", "Natural: sRGB, as files from a photo lab. Strong: Display P3, about 15% richer", listOf("Natural", "Strong"), { r -> if (r[At.SCAN_WIDE] > 0) 1 else 0 }) { r, i -> r.with(At.SCAN_WIDE, i.toFloat()) }
/** Only films whose print has a colour of its own have something to choose here. */
internal val scanBalance = Pick("Balance", "Like the print: middle grey keeps the tint this film has on paper. Neutral: grey is grey", listOf("Like the print", "Neutral"), { r -> if (r[At.SCAN_NEUTRAL] > 0) 1 else 0 }) { r, i -> r.with(At.SCAN_NEUTRAL, i.toFloat()) }
/** Only what has an effect: a scanned film shows no papers and filters. */
internal fun printSections(p: Parts, r: Recipe, first: Recipe): List<Section> { val able = Cabinet.scannable(r); if (r.scans && able) return listOf(Section("Finish", listOf(finishPick), emptyList()), Section("Scanner", listOf(scanColours), scanKnobs), Section("Filters", if (r[At.LAMP_SET] != 0f) listOf(scanBalance) else emptyList(), scanFilters))
    val (soft, hard, filters) = printPicks(p, r, first); return listOfNotNull(if (able) Section("Finish", listOf(finishPick), emptyList()) else null, Section("Paper", listOf(soft, hard), printKnobs.take(2)), Section("Enlarger", listOf(filters), printKnobs.drop(2))) }

@Composable fun FilmMaker(app: KamcigApp, id: String, film: String, onBack: () -> Unit, onShare: (String, Recipe, Boolean) -> Unit = { _, _, _ -> }, say: (String) -> Unit) {
    var sharing by remember { mutableStateOf(false) }; val b = remember(id, film) { Lab(app, id, film) }; val p = Cabinet.parts; LaunchedEffect(b) { b.run() }; DisposableEffect(b) { onDispose { b.close() } }
    var leave by remember { mutableStateOf(false) }; val r = b.recipe; val part = b.part
    fun back() { if (b.changed && !leave) { leave = true; say("Not saved yet. Go back once more to leave it") } else onBack() }
    BackHandler { back() }; LaunchedEffect(r) { leave = false }
    val sections = when (part) { Lab.FILM -> filmSections(r); Lab.PRINT -> remember(p, r.scans, Cabinet.scannable(r), r[At.LAMP_SET]) { printSections(p, r, b.first) }; else -> layerSections(r, part, p, b.first) }
    val known = part >= At.MOST || part < b.first.layers      // a layer you added has nothing to go back to
    Column(Modifier.fillMaxSize().background(Ink.paper).statusBarsPadding().navigationBarsPadding()) {
        Bar {
            IconKey(Icons.AutoMirrored.Filled.ArrowBack, "Back", onClick = ::back)
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                BasicTextField(b.name, { b.name = it.take(30) }, Modifier.fillMaxWidth().semantics { contentDescription = "Name of the film" }, textStyle = Type.head, singleLine = true, cursorBrush = SolidColor(Ink.hot), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done))
                Text(if (b.mine) "Your film" else "Copy of ${b.from.name}", Type.small, lines = 1)
            }
            IconKey(UndoIcon, "Undo", enabled = b.undoable > 0) { b.undo() }
            IconKey(Icons.Filled.Share, "Share this film") { sharing = !sharing }
            if (b.mine) IconKey(Icons.Filled.Delete, "Take this film off the shelf") { Cabinet.remove(b.from.id); say("${b.from.name} is gone from the list. Photos taken with it keep their look"); onBack() }
        }
        if (sharing) ShareKeys { onShare(b.name.trim().ifEmpty { "My film" }, b.recipe, it); sharing = false }
        Box(Modifier.fillMaxHeight(.31f).fillMaxWidth()) {
            Viewer(b.picture, b.sharp, Modifier.fillMaxSize(), onHold = { b.before = it }, onNear = { b.near = it })
            if (b.before) Text("Before", Type.label, Modifier.align(Alignment.TopCenter).padding(12.dp).background(Ink.black.copy(alpha = .7f), RoundedCornerShape(4.dp)).padding(horizontal = 10.dp, vertical = 5.dp))
            b.problem?.let { Text(it, Type.body, Modifier.align(Alignment.Center).padding(32.dp).background(Ink.black.copy(alpha = .7f), RoundedCornerShape(4.dp)).padding(12.dp)) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            val layers = rememberScrollState(); LaunchedEffect(r.layers, layers.maxValue) { if (part == r.layers - 1) layers.animateScrollTo(layers.maxValue) }      // a new layer comes into view, and the plus behind it
            Row(Modifier.weight(1f).horizontalScroll(layers), Arrangement.spacedBy(6.dp)) {
                for (i in 0 until r.layers) Chip("${i + 1}", part == i, spectral(peak(r, i, p)), "Layer ${i + 1}") { b.part = i }
                if (r.layers < At.MOST) Chip("+", false, null, "Add a layer") { b.set(r.plus(part.coerceAtMost(r.layers - 1))); b.part = r.layers }
            }
            Chip("Film", part == Lab.FILM, null) { b.part = Lab.FILM }; Chip(if (r.scans && Cabinet.scannable(r)) "Scan" else "Print", part == Lab.PRINT, null, "Print") { b.part = Lab.PRINT }      // always in sight, however many layers there are
        }
        key(part) { Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            sections.forEach { g ->
                Text(if (part < At.MOST && g === sections.first()) "Layer ${part + 1}: ${g.title.lowercase()}" else g.title, Type.head, Modifier.padding(start = 20.dp, top = 14.dp, bottom = 2.dp))
                g.picks.forEach { x -> key(x.name) { val now = x.at(r); val home = if (known) x.at(b.first) else -1
                    Setting(x.name, x.help, if (known && now != home) "was ${x.options.getOrElse(home) { "" }}" else "", known && now != home, { b.set(x.put(r, home)) }) { Wheel(x.options, now, x.name, { b.turn(x.put(b.recipe, it)) }, home = home, onStart = b::mark) } } }
                g.knobs.map { if (part >= At.MOST) it else if (it.name == "Dye colour") it.with { q -> dyeColour(q, part, p) } else if (it.name == "Colour") it.with { q -> spectral(peak(q, part, p)) } else it }.forEach { x -> key(x.name) { val now = x.at(r); val home = if (known) x.at(b.first) else -1; fun step(d: Int) { val to = (now + d).coerceIn(0, x.count - 1); if (to != now) b.set(x.put(r, to)) }
                    Setting(x.name, x.help, x.text(r), known && now != home, { b.set(x.put(r, home)) }, x.dot?.invoke(r)) { Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Step("−", "${x.name}, one step less", now > 0) { step(-1) }
                        Ring(x.count, now, x.name, { x.text(x.put(r, it)) }, { b.turn(x.put(b.recipe, it)) }, Modifier.weight(1f), home = home, mark = { it % x.every == 0 }, tap = false, height = 48.dp, onStart = b::mark)
                        Step("+", "${x.name}, one step more", now < x.count - 1) { step(1) } } } } }
            }
            if (part < At.MOST && r.layers > 1) SideKey("Remove this layer", Modifier.padding(start = 20.dp, top = 18.dp)) { b.set(r.minus(part)) }
        } }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Text(if (!b.changed) "Change anything you like. Hold the photo to compare" else "${r.layers} ${if (r.layers == 1) "layer" else "layers"}, ${signed(Recipe.faster(r) - Recipe.faster(b.first))} stops", Type.small, Modifier.weight(1f), lines = 2)
            if (b.mine) SideKey("Save as new", enabled = b.changed) { val f = b.save(true); say("${f.name} is on the shelf"); onBack() }
            MainKey("Save", enabled = b.changed || b.name != b.from.name) { val f = b.save(false); say("${f.name} is on the shelf"); onBack() }
        }
    }
}
/** One setting: name and value above, its ring or wheel below. A tap on the name explains it, a tap on a changed value takes it back. */
@Composable private fun Setting(name: String, help: String, value: String, changed: Boolean, onUndo: () -> Unit, dot: Color? = null, control: @Composable () -> Unit) { var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Row(Modifier.fillMaxWidth().height(36.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).fillMaxHeight().clickable(onClickLabel = "Explain") { open = !open }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Text(name, Type.label); androidx.compose.material3.Icon(Icons.Filled.Info, null, Modifier.size(14.dp), if (open) Ink.text else Ink.line) }
            Row(Modifier.fillMaxHeight().clickable(enabled = changed, onClickLabel = "Take $name back", onClick = onUndo), verticalAlignment = Alignment.CenterVertically) { if (dot != null) Box(Modifier.padding(end = 8.dp).size(18.dp).background(dot, CircleShape).border(1.dp, Ink.line, CircleShape)); Text(value, Type.value, color = if (changed) Ink.hot else Ink.text, lines = 1) }
        }
        if (open) Text(help, Type.small, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 4.dp)); control()
    } }
@Composable private fun Step(sign: String, spoken: String, on: Boolean, onClick: () -> Unit) = Box(Modifier.size(48.dp).clip(CircleShape).clickable(enabled = on, onClickLabel = spoken, role = Role.Button, onClick = onClick).clearAndSetSemantics { contentDescription = spoken; role = Role.Button; onClick(spoken) { if (on) onClick(); on } }, Alignment.Center) { Text(sign, Type.title, color = if (on) Ink.soft else Ink.line) }
/** A part of the film to work on; the dot shows the light a layer sees. */
@Composable private fun Chip(text: String, on: Boolean, dot: Color?, spoken: String = text, onClick: () -> Unit) = Row(Modifier.height(40.dp).background(if (on) Ink.raised else Color.Transparent, RoundedCornerShape(20.dp)).border(1.dp, if (on) Ink.hot else Ink.line, RoundedCornerShape(20.dp)).clickable(role = Role.Tab, onClickLabel = spoken, onClick = onClick).padding(horizontal = 14.dp).clearAndSetSemantics { selected = on; contentDescription = spoken; role = Role.Tab; onClick(spoken) { onClick(); true } }, Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
    if (dot != null) Box(Modifier.size(10.dp).background(dot, CircleShape)); Text(text, Type.label, color = if (on) Ink.text else Ink.soft) }
