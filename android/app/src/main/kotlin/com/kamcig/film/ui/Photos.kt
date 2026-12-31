package com.kamcig.film.ui

import android.graphics.ImageDecoder
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kamcig.film.Films
import com.kamcig.film.KamcigApp
import com.kamcig.film.Photo
import com.kamcig.film.Stage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalFoundationApi::class)
@Composable fun Photos(app: KamcigApp, onOpen: (String) -> Unit, onCamera: () -> Unit, onSettings: () -> Unit, onFilms: () -> Unit, onShare: (List<String>) -> Unit, onImport: (List<android.net.Uri>) -> Unit, say: (String) -> Unit, list: LazyGridState = rememberLazyGridState()) {
    var picked by remember { mutableStateOf(setOf<String>()) }; var sure by remember { mutableStateOf(false) }; val photos = app.library.photos; val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) onImport(it) }
    fun choose() = open.launch(arrayOf("image/x-adobe-dng", "image/dng", "image/*", "application/octet-stream"))
    fun flip(id: String) { picked = if (id in picked) picked - id else picked + id }
    BackHandler(picked.isNotEmpty() || sure) { if (sure) sure = false else picked = emptySet() }
    Column(Modifier.fillMaxSize().background(Ink.paper).statusBarsPadding().navigationBarsPadding()) {
        if (picked.isEmpty()) Bar(Modifier.padding(start = 16.dp)) {
            Text("Photos", Type.title, Modifier.weight(1f))
            IconKey(Icons.Filled.Add, "Import RAW photos") { choose() }; IconKey(FilmIcon, "Films", onClick = onFilms); IconKey(Icons.Filled.Settings, "Settings", onClick = onSettings)
        } else Bar { IconKey(Icons.Filled.Close, "Cancel selection") { picked = emptySet() }; Text("${picked.size} chosen", Type.head, Modifier.weight(1f)); if (picked.size < photos.size) SideKey("All") { picked = photos.map { it.id }.toSet() } }

        val room = app.darkroom; val left = room.waiting
        if (left > 0) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (room.paused) "Queue paused, $left waiting" else "Developing ${room.done + 1} of ${room.done + left}", Type.label, Modifier.weight(1f)); SideKey(if (room.paused) "Go on" else "Pause") { room.pause(!room.paused) }
        }
        if (photos.isEmpty()) Column(Modifier.weight(1f).fillMaxWidth().padding(32.dp), Arrangement.Center, Alignment.Start) {
            Text("No photos yet", Type.title); Text("Take one with the camera, or import RAW files (DNG) from your phone. Originals are never changed.", Type.body, Modifier.padding(top = 8.dp, bottom = 20.dp), Ink.soft)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { MainKey("Open camera", onClick = onCamera); SideKey("Import") { choose() } }
        } else LazyVerticalGrid(GridCells.Adaptive(112.dp), Modifier.weight(1f), list, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(photos, key = { it.id }) { p -> Frame(app, p, p.id in picked, picked.isNotEmpty(), Modifier.combinedClickable(onClickLabel = "Open", onLongClickLabel = "Choose", onLongClick = { flip(p.id) }) { if (picked.isEmpty()) onOpen(p.id) else flip(p.id) }) }
        }
        if (sure) Row(Modifier.fillMaxWidth().background(Ink.raised).padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Text("Delete ${picked.size} ${if (picked.size == 1) "original" else "originals"} for good? Pictures already in your gallery stay.", Type.body, Modifier.weight(1f)); SideKey("Keep") { sure = false }; MainKey("Delete") { app.library.remove(picked); picked = emptySet(); sure = false }
        } else if (picked.isNotEmpty()) Row(Modifier.fillMaxWidth().background(Ink.raised).horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp)) {
            MainKey("Save ${picked.size}") { room.develop(photos.filter { it.id in picked }.reversed().map { it.id }); picked = emptySet() }
            app.copied?.let { c -> SideKey("Paste look") { picked.forEach { id -> app.library.change(id) { it.copy(look = c.copy(exposure = it.look.exposure, brush = it.look.brush), version = it.version + 1) } }; app.thumbs(picked); say("Look pasted onto ${picked.size}"); picked = emptySet() } }
            if (picked.size == 1) SideKey("Copy look") { app.copied = app.library[picked.first()]?.look; picked = emptySet(); say("Look copied") }
            SideKey("Share") { onShare(picked.toList()) }; SideKey("HDR TIFF") { room.export(photos.filter { it.id in picked }.reversed().map { it.id }, say); picked = emptySet() }; SideKey("DNG") { room.originals(photos.filter { it.id in picked }.reversed().map { it.id }, say); picked = emptySet() }; if (left > 0) SideKey("Take off queue") { room.withdraw(picked); picked = emptySet() }; SideKey("Delete") { sure = true }
        } else if (photos.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp), Arrangement.Center) { MainKey("Camera", onClick = onCamera) }
    }
}

@Composable private fun Frame(app: KamcigApp, p: Photo, picked: Boolean, picking: Boolean, modifier: Modifier) {
    val image by produceState<ImageBitmap?>(null, p.id, p.version, app.fresh) {
        val f = app.library.thumb(p); value = withContext(Dispatchers.IO) { if (f.exists()) runCatching { ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)).asImageBitmap() }.getOrNull() else null } ?: value
        if (!f.exists()) app.scope.launch { app.darkroom.thumb(p); app.fresh++ }
    }
    val state = when (p.stage) { Stage.WAITING -> "in the queue"; Stage.DEVELOPING -> "developing"; Stage.FAILED -> "not saved"; Stage.SAVED -> if (p.edited) "changed since saved" else "saved"; Stage.READY -> "not saved yet" }
    Box(modifier.aspectRatio(1f).clip(RoundedCornerShape(4.dp)).background(Ink.raised).semantics(true) { contentDescription = "${Films[p.look.film].name}, $state"; selected = picked }.then(if (picked) Modifier.border(3.dp, Ink.hot, RoundedCornerShape(4.dp)) else Modifier)) {
        image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        val badge = Modifier.align(Alignment.BottomStart).padding(6.dp)
        when { p.stage == Stage.DEVELOPING -> CircularProgressIndicator(badge.size(18.dp), Ink.hot, 2.5.dp); p.stage == Stage.WAITING -> Badge("Waiting", badge); p.stage == Stage.FAILED -> Badge("Not saved", badge); p.edited -> Badge("Changed", badge); p.stage == Stage.READY -> Badge("New", badge) }
        if (picking) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).clip(CircleShape).background(if (picked) Ink.hot else Ink.black.copy(alpha = .5f)).border(1.5.dp, Ink.text, CircleShape), Alignment.Center) { if (picked) androidx.compose.material3.Icon(Icons.Filled.Check, null, Modifier.size(15.dp), Ink.onHot) }
    }
}
@Composable private fun Badge(text: String, modifier: Modifier) = Text(text, Type.small, modifier.background(Ink.black.copy(alpha = .72f), RoundedCornerShape(3.dp)).padding(horizontal = 6.dp, vertical = 1.dp), Ink.text)
