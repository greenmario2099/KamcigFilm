package com.kamcig.film.ui

import androidx.compose.ui.platform.LocalContext
import com.kamcig.film.Report
import kotlinx.coroutines.launch
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.zIndex
import com.kamcig.film.Cabinet
import com.kamcig.film.Recipe
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.kamcig.film.Engine
import com.kamcig.film.Films
import com.kamcig.film.KamcigApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable fun SettingsScreen(app: KamcigApp, onLocation: (Boolean) -> Unit, onFilms: () -> Unit = {}, onBack: () -> Unit) {
    val context = LocalContext.current; val s = app.settings; val space by produceState(0L to 0L, app.library.photos.size) { value = withContext(Dispatchers.IO) { app.library.used to app.library.free } }
    Column(Modifier.fillMaxSize().background(Ink.paper).statusBarsPadding().navigationBarsPadding()) {
        Bar { IconKey(Icons.AutoMirrored.Filled.ArrowBack, "Back", onClick = onBack); Text("Settings", Type.title) }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Head("Films")
            Column(Modifier.fillMaxWidth().clickable(onClick = onFilms).padding(horizontal = 20.dp, vertical = 10.dp)) { Text("Choose and arrange your films"); Text("${Films.sorted(s.order).count { it.id !in s.hidden }} shown, ${Films.sorted(s.order).count { it.id in s.hidden }} hidden", Type.small) }
            Head("Camera")
            SwitchRow("Develop new photos at once", "Otherwise they wait until you save them", s.autoDevelop) { s.autoDevelop = it }
            SwitchRow("Volume keys take the photo", null, s.volumeShutter) { s.volumeShutter = it }
            SwitchRow("Vibration", "A click for every notch of a ring and every photo", s.haptics) { s.haptics = it }
            SwitchRow("Grid", "Thirds", s.grid) { s.grid = it }
            SwitchRow("Level", "Shows when the phone is straight", s.level) { s.level = it }
            SwitchRow("Histogram", "Brightness of the finished picture", s.histogram) { s.histogram = it }
            SwitchRow("Overexposure stripes", "Marks what the sensor can no longer record", s.zebra) { s.zebra = it }
            SwitchRow("Focus peaking", "Marks sharp edges in green while you focus by hand", s.peaking) { s.peaking = it }
            SwitchRow("Remember where photos were taken", "Stored in the photo. Off unless you turn it on", s.location, onLocation)
            Head("Saving")
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("Picture quality"); Text("JPEG in full colour resolution, wide colour", Type.small) }; listOf(85, 92, 97).forEach { q -> ValueKey(when (q) { 85 -> "Small"; 92 -> "High"; else -> "Best" }, "$q", s.quality == q) { s.quality = q } } }
            SwitchRow("Clips", "Adds \"Save as clip\" to the menu of a photo with a filter: 5 seconds of video in which the filter moves", s.clips) { s.clips = it }
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
                Text("Folder in Pictures"); Text("For new pictures. Those already saved stay where they are", Type.small)
                BasicTextField(s.album, { s.album = it.take(60) }, Modifier.fillMaxWidth().padding(top = 8.dp).background(Ink.raised, RoundedCornerShape(6.dp)).padding(horizontal = 14.dp, vertical = 13.dp).semantics { contentDescription = "Folder name" }, textStyle = Type.body, singleLine = true, cursorBrush = SolidColor(Ink.hot), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done))
            }
            if (s.presets.isNotEmpty()) { Head("Presets"); s.presets.forEach { p -> Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(p.first); Text(Films[p.second.film].name, Type.small) }; IconKey(Icons.Filled.Delete, "Delete ${p.first}") { s.presets -= p } } } }
            Head("Storage")
            Text("${app.library.photos.size} originals, ${size(space.first)}. ${size(space.second)} free on this phone.", Type.body, Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            Head("Kamcig Film ${remember { runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull().orEmpty() }}")
            Text(remember { Report.explain(Engine.verdict(app)) }, Type.body, Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            Column(Modifier.fillMaxWidth().clickable { app.scope.launch { val t = Report.text(app); runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t), null)) } } }.padding(horizontal = 20.dp, vertical = 10.dp)) {
                Text("Share the phone report"); Text("What this phone says about its graphics chip and lenses, for when pictures look wrong. Nothing about you or your photos", Type.small)
            }
            Text("Film data from Spektrafilm (CC BY-SA). Grain and sharpness data from Kodak. Barlow typeface by Jeremy Tribby (OFL).", Type.small, Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        }
    }
}
/** The two ways a film can travel. */
@Composable internal fun ShareKeys(onPick: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().background(Ink.raised).padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(10.dp)) { SideKey("Copy as text") { onPick(false) }; SideKey("Share as file") { onPick(true) } }

/** Which films the pickers offer. Hiding one changes nothing about photos taken with it. */
@Composable fun FilmsScreen(app: KamcigApp, onShare: (String, Recipe, Boolean) -> Unit, onPaste: (String) -> Unit, onOpen: (List<android.net.Uri>) -> Unit, onEdit: (String) -> Unit = {}, onBack: () -> Unit) = Column(Modifier.fillMaxSize().background(Ink.paper).statusBarsPadding().navigationBarsPadding()) {
    val context = LocalContext.current; val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) onOpen(it) }; var sharing by remember { mutableStateOf<String?>(null) }
    val s = app.settings; Bar { IconKey(Icons.AutoMirrored.Filled.ArrowBack, "Back", onClick = onBack); Text("Films", Type.title, Modifier.weight(1f)); SideKey("Show all", Modifier.padding(end = 12.dp), enabled = s.hidden.isNotEmpty()) { s.hidden = emptySet() } }
    val scroll = rememberScrollState(); var films by remember { mutableStateOf(Films.sorted(s.order)) }; LaunchedEffect(Films.own, s.order) { films = Films.sorted(s.order) }
    var held by remember { mutableStateOf<String?>(null) }; var off by remember { mutableFloatStateOf(0f) }; var top by remember { mutableFloatStateOf(0f) }; val tall = with(LocalDensity.current) { ROW.toPx() }; val touch = LocalHapticFeedback.current
    fun swap(from: Int, to: Int) { films = films.toMutableList().also { it.add(to, it.removeAt(from)) }; touch.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    fun moved(by: Float) { off += by; var i = films.indexOfFirst { it.id == held }; if (i < 0) return; while (off > tall / 2 && i < films.lastIndex) { swap(i, i + 1); i++; off -= tall }; while (off < -tall / 2 && i > 0) { swap(i, i - 1); i--; off += tall } }
    fun keep() { if (held != null) { s.order = films.map { it.id }; held = null; off = 0f } }
    // a film held at the edge of the screen pulls the list along
    LaunchedEffect(held) { while (held != null) { withFrameMillis { }; val y = top + films.indexOfFirst { it.id == held } * tall + off - scroll.value; val go = if (y < tall / 2) -tall / 6 else if (y > scroll.viewportSize - 1.5f * tall) tall / 6 else 0f; if (go != 0f) moved(scroll.scrollBy(go)) } }
    Column(Modifier.weight(1f).verticalScroll(scroll).padding(bottom = 24.dp)) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(10.dp)) { SideKey("Paste a film") { onPaste(context.getSystemService(android.content.ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()) }; SideKey("Open a film file") { file.launch(arrayOf("*/*")) } }
        Text("The camera and the editor show the films that are switched on, in this order. Drag the lines on the left to move one. The pencil changes your own films and makes copies of the others. Photos stay as they are, and a film in use stays visible until you choose another.", Type.small, Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        Column(Modifier.onPlaced { top = it.positionInParent().y }) { films.forEachIndexed { i, f -> key(f.id) { val r = if (f.id.startsWith(Cabinet.OWN)) Cabinet.recipe(f.id) else null; val on = f.id !in s.hidden
            Row(Modifier.fillMaxWidth().zIndex(if (held == f.id) 1f else 0f).graphicsLayer { translationY = if (held == f.id) off else 0f }.background(if (held == f.id) Ink.raised else Ink.paper).height(ROW).padding(end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.size(56.dp, ROW).pointerInput(f.id) { detectDragGestures(onDragStart = { sharing = null; off = 0f; held = f.id }, onDragEnd = ::keep, onDragCancel = ::keep) { c, d -> c.consume(); moved(d.y) } }.semantics { contentDescription = "Move ${f.name}"
                    customActions = listOfNotNull(if (i > 0) CustomAccessibilityAction("Move up") { swap(i, i - 1); s.order = films.map { it.id }; true } else null, if (i < films.lastIndex) CustomAccessibilityAction("Move down") { swap(i, i + 1); s.order = films.map { it.id }; true } else null) }) { for (k in -1..1) drawLine(Ink.soft, center + Offset(-9.dp.toPx(), k * 5.dp.toPx()), center + Offset(9.dp.toPx(), k * 5.dp.toPx()), 1.8.dp.toPx(), StrokeCap.Round) }
                Row(Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Switch, onClickLabel = if (on) "Hide" else "Show") { s.hidden = if (on) s.hidden + f.id else s.hidden - f.id }, verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f).padding(end = 12.dp)) { Text(f.name, color = if (on) Ink.text else Ink.soft, lines = 1); Text(f.note, Type.small, lines = 1) } }
                if (r != null) IconKey(Icons.Filled.Share, "Share ${f.name}") { sharing = if (sharing == f.id) null else f.id }
                if (Cabinet.recipe(f.id) != null) IconKey(Icons.Filled.Edit, if (r != null) "Change ${f.name}" else "Make a copy of ${f.name}", tint = Ink.soft) { onEdit(f.id) }
                androidx.compose.foundation.layout.Box(Modifier.fillMaxHeight().clickable(role = Role.Switch, onClickLabel = if (on) "Hide" else "Show") { s.hidden = if (on) s.hidden + f.id else s.hidden - f.id }.padding(start = 8.dp), Alignment.Center) { SwitchMark(on) }
            }
            if (r != null && sharing == f.id) ShareKeys { onShare(f.name, r, it); sharing = null }
        } } }
        if (s.order.isNotEmpty()) SideKey("Back to the usual order", Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) { s.order = emptyList() }
    }
}
private val ROW = 64.dp
@Composable private fun Head(text: String) = Text(text, Type.head, Modifier.padding(start = 20.dp, top = 26.dp, bottom = 6.dp))
fun size(b: Long) = if (b >= 1_000_000_000) "%.1f GB".format(b / 1e9) else "%.0f MB".format(b / 1e6)
