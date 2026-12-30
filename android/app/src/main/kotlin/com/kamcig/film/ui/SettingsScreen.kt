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

@Composable fun SettingsScreen(app: KamcigApp, onLocation: (Boolean) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current; val s = app.settings; val space by produceState(0L to 0L, app.library.photos.size) { value = withContext(Dispatchers.IO) { app.library.used to app.library.free } }
    Column(Modifier.fillMaxSize().background(Ink.paper).statusBarsPadding().navigationBarsPadding()) {
        Bar { IconKey(Icons.AutoMirrored.Filled.ArrowBack, "Back", onClick = onBack); Text("Settings", Type.title) }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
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
@Composable private fun Head(text: String) = Text(text, Type.head, Modifier.padding(start = 20.dp, top = 26.dp, bottom = 6.dp))
fun size(b: Long) = if (b >= 1_000_000_000) "%.1f GB".format(b / 1e9) else "%.0f MB".format(b / 1e6)
