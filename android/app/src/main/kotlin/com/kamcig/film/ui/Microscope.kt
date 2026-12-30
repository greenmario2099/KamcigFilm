package com.kamcig.film.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.kamcig.film.Bench
import com.kamcig.film.Emulsion
import com.kamcig.film.Films
import com.kamcig.film.Format
import com.kamcig.film.KamcigApp
import com.kamcig.film.Picture
import com.kamcig.film.Probe
import com.kamcig.film.Seen
import com.kamcig.film.Side
import com.kamcig.film.Sight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/** A soft round spot, for dye clouds. */
private fun spot() = Bitmap.createBitmap(Bench.SPOT, Bench.SPOT, Bitmap.Config.ARGB_8888).also { b -> android.graphics.Canvas(b).drawCircle(32f, 32f, 32f, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(32f, 32f, 32f, intArrayOf(-1, 0xd9ffffff.toInt(), 0x73ffffff, 0x24ffffff, 0x00ffffff), floatArrayOf(0f, .3f, .55f, .8f, 1f), Shader.TileMode.CLAMP) }) }
private fun length(um: Float) = if (um < 1) "%.1f µm".format(um) else if (um < 1000) "%.0f µm".format(um) else "%.0f mm".format(um / 1000)

/**
 * Looks at the film itself: single crystals or the dye clouds they leave, from above, from the edge or turned freely. What develops where comes from the
 * engine, for exactly this photo with its current look. Zoomed out it shows the finished picture's own pixels.
 */
@Composable fun Microscope(app: KamcigApp, id: String, onBack: () -> Unit) {
    val photo = app.library[id]; if (photo == null) { LaunchedEffect(Unit) { onBack() }; return }
    BackHandler(onBack = onBack); val film = Films[photo.look.film]; val e = remember(id) { Emulsion.of(film) }; val file = app.library.original(id); var problem by remember { mutableStateOf<String?>(null) }
    val picture by produceState<Picture?>(null, id) { try { value = app.full.picture(file, 1, photo.look.copy(format = Format.FULL), null, photo.meter) } catch (x: CancellationException) { throw x } catch (x: Exception) { problem = x.message } }
    val i = picture?.info; val pixel = 36000f / max(i?.width ?: 4000, i?.height ?: 3000); val turn = i?.turn ?: 0; val bench = remember(id, pixel) { Bench(e, id.hashCode(), pixel) }
    var sight by remember(id) { mutableStateOf(Sight(0f, 0f, 24f)) }; LaunchedEffect(i) { if (i != null && sight.x == 0f) sight = sight.copy(x = i.width * pixel / 2, y = i.height * pixel / 2) }
    var probe by remember(id) { mutableStateOf<Probe?>(null) }
    LaunchedEffect(i) { if (i != null) snapshotFlow { sight.x / pixel to sight.y / pixel }.collectLatest { (x, y) -> val reach = max(6f, bench.widest / pixel); if (probe?.covers(x, y, reach) != true) { delay(60); try { probe = Probe(app.full.probe(file, photo.look, x / i.width, y / i.height, photo.meter)) } catch (c: CancellationException) { throw c } catch (c: Exception) { problem = c.message } } } }
    fun move(to: Sight) { sight = to.copy(x = to.x.coerceIn(0f, (i?.width ?: 1) * pixel), y = to.y.coerceIn(0f, (i?.height ?: 1) * pixel), wide = to.wide.coerceIn(3f, 1500f), pitch = to.pitch.coerceIn(0f, 1.5f)) }
    val single = sight.wide <= bench.widest; var room by remember { mutableStateOf(IntSize(1, 1)) }
    // the crystals are placed in the direction of the file, so for an upright photo the picture is turned while drawing; the other views have no fixed direction
    val lying = turn % 180 != 0 && sight.side == Side.TOP; val count = remember(bench, sight, probe, room, turn, single) { if (single && probe != null) { if (lying) bench.set(sight.copy(wide = sight.wide * room.height / room.width), probe, room.height.toFloat(), room.width.toFloat()) else bench.set(sight, probe, room.width.toFloat(), room.height.toFloat()) }; bench.total to bench.developed }

    Column(Modifier.fillMaxSize().background(Ink.paper).statusBarsPadding().navigationBarsPadding()) {
        Bar { IconKey(Icons.AutoMirrored.Filled.ArrowBack, "Back", onClick = onBack); Column(Modifier.weight(1f).padding(horizontal = 4.dp)) { Text("Microscope", Type.head); Text("${film.name}, crystals up to about ${"%.1f".format(e.size)} µm wide", Type.small, lines = 1) } }
        Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black).onSizeChanged { room = it }) {
            Stage(bench, count, sight, probe != null, picture, turn, single, Modifier.fillMaxSize().pointerInput(id, turn, pixel) {
                detectTransformGestures { _, pan, zoom, _ -> val s = sight; val scale = size.width / s.wide
                    if (s.side == Side.SPACE && s.wide <= bench.widest) move(s.copy(yaw = s.yaw - pan.x / 300f, pitch = s.pitch - pan.y / 300f, wide = s.wide / zoom)) else { val (dx, dy) = Bench.turned(pan.x, if (s.side == Side.EDGE && s.wide <= bench.widest) 0f else pan.y, (360 - turn) % 360); move(s.copy(x = s.x - dx / scale, y = s.y - dy / scale, wide = s.wide / zoom)) } }
            }.pointerInput(id) { detectTapGestures(onDoubleTap = { move(sight.copy(wide = if (sight.wide > bench.widest) 24f else 250f)) }) })
            if (i != null) Guide(app, id, Offset(sight.x / pixel / i.width, sight.y / pixel / i.height), turn, i.upright, Modifier.align(Alignment.TopEnd).padding(12.dp)) { u, v -> move(sight.copy(x = u * i.width * pixel, y = v * i.height * pixel)) }
            Text(problem?.let { "This photo cannot be shown: $it" } ?: if (i == null || single && probe == null) "Developing" else if (single) "${"%,d".format(count.first)} crystals here, ${if (count.first > 0) 100 * count.second / count.first else 0}% developed" else "${(sight.wide / pixel).roundToInt()} pixels of the photo. Zoom in to see crystals", Type.small, Modifier.align(Alignment.TopStart).padding(12.dp).background(Ink.black.copy(alpha = .7f), RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 4.dp), Ink.text)
            val bar = Bench.bar(sight.wide); Column(Modifier.align(Alignment.BottomStart).padding(16.dp).background(Ink.black.copy(alpha = .7f), RoundedCornerShape(4.dp)).padding(horizontal = 10.dp, vertical = 6.dp)) { Text(length(bar), Type.label); Box(Modifier.padding(top = 4.dp).size(with(LocalDensity.current) { (bar / sight.wide * room.width).toDp() }, 2.dp).background(Ink.text)) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 8.dp)) {
            ValueKey("Show", if (sight.seen == Seen.CRYSTALS) "Crystals" else "Dye clouds", false) { sight = sight.copy(seen = Seen.entries[1 - sight.seen.ordinal]) }
            ValueKey("View", when (sight.side) { Side.TOP -> "Top"; Side.SPACE -> "3D"; Side.EDGE -> "Edge" }, false, changed = sight.side != Side.TOP) { sight = sight.copy(side = Side.entries[(sight.side.ordinal + 1) % 3]) }
            if (e.layers > 1) ValueKey("Layer", listOf("All", "Red", "Green", "Blue")[sight.layer + 1], false, changed = sight.layer >= 0) { sight = sight.copy(layer = if (sight.layer == 2) -1 else sight.layer + 1) }
            ValueKey("Negative", if (sight.negative) "On" else "Off", false, changed = sight.negative) { sight = sight.copy(negative = !sight.negative) }
            ValueKey("Unexposed", if (sight.unexposed) "Shown" else "Hidden", false, changed = !sight.unexposed, enabled = sight.seen == Seen.CRYSTALS) { sight = sight.copy(unexposed = !sight.unexposed) }
        }
        Text(when (sight.side) { Side.SPACE -> "Drag to turn, pinch to zoom"; Side.EDGE -> "The layers from the edge: blue on top, then green and red"; Side.TOP -> "Drag to move, pinch to zoom" }, Type.small, Modifier.padding(start = 20.dp, bottom = 12.dp))
    }
}
/** Draws what [bench] holds; [version] changes whenever that does. */
@Composable private fun Stage(bench: Bench, version: Any, s: Sight, ready: Boolean, picture: Picture?, turn: Int, single: Boolean, modifier: Modifier) {
    val sprite = remember { spot() }; val solid = remember { Paint(Paint.ANTI_ALIAS_FLAG) }; val soft = remember { Paint().apply { shader = BitmapShader(sprite, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP); isFilterBitmap = true } }
    Canvas(modifier.clipToBounds().semantics { contentDescription = "Film under the microscope" }) {
        if (!single) { picture?.let { pixels(it, s, turn) }; return@Canvas }
        drawRect(if (s.seen == Seen.CLOUDS) (if (s.negative) (if (bench.grey) Color(0xFFE8E4DC) else Color(0xFFFFC08A)) else Color.Black) else if (s.negative) Color(0xFFEDE8DF) else Color(0xFF101012))
        if (ready && bench.drawn > 0) rotate(if (s.side == Side.TOP) turn.toFloat() else 0f) { withTransform({ translate(size.width / 2, size.height / 2) }) {
            val c = drawContext.canvas.nativeCanvas
            if (s.seen == Seen.CLOUDS) { soft.blendMode = if (s.negative) BlendMode.MULTIPLY else BlendMode.PLUS; c.drawVertices(android.graphics.Canvas.VertexMode.TRIANGLES, bench.drawn * 8, bench.points, 0, bench.places, 0, bench.colours, 0, bench.order, 0, bench.indices, soft) }
            else c.drawVertices(android.graphics.Canvas.VertexMode.TRIANGLES, bench.drawn * 12, bench.points, 0, null, 0, bench.colours, 0, bench.order, 0, bench.indices, solid)
        } }
    }
}
/** The photo's own pixels at the same place and size. */
private fun DrawScope.pixels(p: Picture, s: Sight, turn: Int) { val one = 36000f / max(p.info.width, p.info.height); val scale = size.width / s.wide * one * p.info.width / p.bitmap.width
    withTransform({ translate(size.width / 2, size.height / 2); rotate(turn.toFloat(), Offset.Zero); scale(scale, scale, Offset.Zero); translate(-s.x / one * p.bitmap.width / p.info.width, -s.y / one * p.bitmap.width / p.info.width) }) { drawImage(p.bitmap.asImageBitmap(), dstOffset = IntOffset.Zero, dstSize = IntSize(p.bitmap.width, p.bitmap.height), filterQuality = if (scale > 1.5f) FilterQuality.None else FilterQuality.Medium) } }

/** Where on the photo we are; tap to look somewhere else. */
@Composable private fun Guide(app: KamcigApp, id: String, at: Offset, turn: Int, upright: Boolean, modifier: Modifier, onGo: (Float, Float) -> Unit) {
    val p = app.library[id]; val image by produceState<ImageBitmap?>(null, p?.version, app.fresh) { val f = p?.let(app.library::thumb); value = withContext(Dispatchers.IO) { if (f?.exists() == true) runCatching { ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)).asImageBitmap() }.getOrNull() else null } }
    Box(modifier.size(if (upright) 96.dp else 72.dp, if (upright) 72.dp else 96.dp).clip(RoundedCornerShape(4.dp)).background(Ink.raised).border(1.dp, Ink.text.copy(alpha = .5f), RoundedCornerShape(4.dp)).semantics { contentDescription = "Map of the photo. Tap to look elsewhere" }.pointerInput(id, turn) { detectTapGestures { o -> val (u, v) = Bench.turned(o.x / size.width - .5f, o.y / size.height - .5f, (360 - turn) % 360); onGo((u + .5f).coerceIn(0f, 1f), (v + .5f).coerceIn(0f, 1f)) } }) {
        image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
        Canvas(Modifier.fillMaxSize()) { val (u, v) = Bench.turned(at.x - .5f, at.y - .5f, turn); val o = Offset((u + .5f) * size.width, (v + .5f) * size.height); drawCircle(Color.Black.copy(alpha = .5f), 5.5.dp.toPx(), o); drawCircle(Ink.hot, 4.dp.toPx(), o) }
    }
}
