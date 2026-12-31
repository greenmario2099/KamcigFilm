package com.kamcig.film

import androidx.core.content.IntentCompat
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.kamcig.film.ui.CameraScreen
import com.kamcig.film.ui.Editor
import com.kamcig.film.ui.FilmMaker
import com.kamcig.film.ui.Ink
import com.kamcig.film.ui.Microscope
import com.kamcig.film.ui.Notice
import com.kamcig.film.ui.Photos
import com.kamcig.film.ui.SettingsScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import com.kamcig.film.ui.FilmsScreen

class MainActivity : ComponentActivity() {
    private val app get() = application as KamcigApp
    private var notice by mutableStateOf<String?>(null)
    private var camera by mutableStateOf(false)                              // allowed to use it
    private var jump by mutableStateOf<String?>(null)                        // a place to go to, from outside the screens
    /** Set by the camera screen while it is open: lets the volume keys take a photo. */
    var shutter: (() -> Unit)? = null

    private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { camera = it; if (!it) notice = "Without the camera permission you can still import RAW photos." }
    private val askNotes = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private val askPlace = registerForActivityResult(ActivityResultContracts.RequestPermission()) { app.settings.location = it; if (!it) notice = "Photos stay without a location." }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT)); camera = granted(Manifest.permission.CAMERA)
        if (savedInstanceState == null) take(intent)
        setContent {
            var place by rememberSaveable { mutableStateOf(if (camera) "camera" else "photos") }       // "camera", "photos", "settings", "edit/<id>" or "micro/<id>"
            jump?.let { place = it; jump = null }
            val grid = rememberLazyGridState()                               // kept here, so that the photo list is where you left it when you come back from a photo
            val touch = LocalHapticFeedback.current; val still = remember { object : HapticFeedback { override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {} } }
            CompositionLocalProvider(LocalHapticFeedback provides if (app.settings.haptics) touch else still) { Box(Modifier.fillMaxSize().background(Ink.paper)) {
                when {
                    place.startsWith("edit/") -> Editor(app, place.removePrefix("edit/"), { place = "photos" }, { id, original -> share(listOf(id), original) }, { notice = it }, { place = "micro/$it" }, { place = "films/$place" }) { place = "make/${place.removePrefix("edit/")}" }
                    place.startsWith("craft/") -> { val (film, from) = place.removePrefix("craft/").split('/', limit = 2); val id = remember(place) { app.library.photos.firstOrNull()?.id }; if (id == null) LaunchedEffect(Unit) { place = from } else FilmMaker(app, id, { place = from }, ::shareFilm, film) { notice = it } }
                    place.startsWith("make/") -> place.removePrefix("make/").let { id -> FilmMaker(app, id, { place = "edit/$id" }, ::shareFilm) { notice = it } }
                    place.startsWith("micro/") -> place.removePrefix("micro/").let { id -> Microscope(app, id) { place = "edit/$id" } }
                    place.startsWith("films/") -> place.removePrefix("films/").let { from -> BackHandler { place = from }; FilmsScreen(app, ::shareFilm, ::addFilm, ::import, { if (app.library.photos.isEmpty()) notice = "Take or import a photo first. The film creator shows your changes on it" else place = "craft/$it/$place" }) { place = from } }
                    place == "settings" -> { BackHandler { place = "photos" }; SettingsScreen(app, { if (it) askPlace.launch(Manifest.permission.ACCESS_FINE_LOCATION) else app.settings.location = false }, { place = "films/settings" }) { place = "photos" } }
                    place == "camera" -> CameraScreen(app, this@MainActivity, camera, { askCamera.launch(Manifest.permission.CAMERA) }, { grid.requestScrollToItem(0); place = "photos" }, { place = "edit/$it" }, { notice = it }, { place = "films/camera" })
                    else -> { BackHandler(camera) { place = "camera" }; Photos(app, { place = "edit/$it" }, { if (!camera) askCamera.launch(Manifest.permission.CAMERA); place = "camera" }, { place = "settings" }, { share(it, false) }, ::import, { notice = it }, grid) }
                }
                LaunchedEffect(app.trouble) { app.trouble?.let { notice = it } }
                Notice(notice, 96.dp) { notice = null }
            } }
        }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); take(intent) }
    override fun onStart() { super.onStart(); camera = granted(Manifest.permission.CAMERA); app.darkroom.go() }
    override fun onKeyDown(code: Int, event: KeyEvent): Boolean { val s = shutter; if (s != null && app.settings.volumeShutter && (code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_CAMERA)) { if (event.repeatCount == 0) s(); return true }; return super.onKeyDown(code, event) }

    fun awake(yes: Boolean) = if (yes) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    fun askForNotifications() { if (android.os.Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) askNotes.launch(Manifest.permission.POST_NOTIFICATIONS) }
    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /** Hands a film to another app: as text to paste anywhere, or as a small file. */
    private fun shareFilm(name: String, r: Recipe, file: Boolean) {
        val text = Parcel.wrap(name, r, Cabinet.parts)
        if (!file) { getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Film", text)); notice = "$name is copied. Paste it into a message, or under Films on another phone"; return }
        val f = java.io.File(java.io.File(cacheDir, "films").apply { deleteRecursively(); mkdirs() }, name.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifEmpty { "film" } + ".kamcigfilm"); f.writeText(text)
        val uri = FileProvider.getUriForFile(this, "$packageName.files", f); startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/octet-stream").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
    }
    /** Puts a film that came as text on the shelf, after the engine has really made it. */
    private fun addFilm(text: String) { app.scope.launch {
        notice = try { val (name, r) = Parcel.open(text, Cabinet.parts); val there = Films.own.any { it.id == Cabinet.number(name, r) }; if (there) "$name is already in your films" else { val f = Cabinet.save(name, r); try { withContext(Dispatchers.Default) { Cabinet.ensure(f.id) } } catch (e: Exception) { Cabinet.remove(f.id); throw e }; "$name is in your films" } } catch (e: CancellationException) { throw e } catch (e: Exception) { e.message ?: "This film cannot be used" }
    } }
    /** The text of a film file, or null for anything else. Films are tiny, so only the start of a file is read. */
    private fun film(u: Uri): String? = runCatching { contentResolver.openInputStream(u)?.use { s -> val b = ByteArray(70_000); var n = 0; while (n < b.size) { val k = s.read(b, n, b.size - n); if (k < 0) break; n += k }; String(b, 0, n, Charsets.UTF_8) } }.getOrNull()?.takeIf(Parcel::holds)

    /** RAW files and films sent here from a gallery, a file manager or a message. */
    private fun take(i: Intent?) {
        if (i?.action == Intent.ACTION_SEND) i.getStringExtra(Intent.EXTRA_TEXT)?.let { if (Parcel.holds(it)) { jump = "films/photos"; addFilm(it) } else notice = "There is no film in this text"; return }
        val uris = when (i?.action) { Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java)); Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(i, Intent.EXTRA_STREAM, Uri::class.java).orEmpty(); Intent.ACTION_VIEW -> listOfNotNull(i.data); else -> return }
        if (uris.isNotEmpty()) { jump = "photos"; import(uris) }      // a film among them is recognised there
    }

    private fun import(uris: List<Uri>) {
        app.scope.launch {
            var good = 0; var reason: String? = null; if (uris.size > 1) { notice = "Importing ${uris.size} photos"; askForNotifications() }
            for (u in uris) try { val f = withContext(Dispatchers.IO) { film(u) }; if (f != null) { jump = "films/photos"; addFilm(f); if (uris.size == 1) return@launch else continue }; app.darkroom.import(u); app.fresh++; good++ } catch (e: CancellationException) { throw e } catch (e: Exception) { reason = e.message }
            notice = when { reason == null && good == 1 -> null; reason == null -> "$good photos imported"; good == 0 -> "Not imported: $reason. The app needs RAW photos (DNG) straight from a camera."; else -> "$good imported, ${uris.size - good} not: $reason" }
        }
    }

    /** Shares finished pictures, developing them first where needed, or the untouched originals. */
    private fun share(ids: List<String>, originals: Boolean) {
        lifecycleScope.launch {
            val photos = ids.mapNotNull { app.library[it] }; if (photos.isEmpty()) return@launch
            val uris = if (originals) photos.map { FileProvider.getUriForFile(this@MainActivity, "$packageName.files", app.library.original(it.id), it.name.substringBeforeLast('.') + ".dng") } else {
                val open = photos.filter { it.prints.isEmpty() || it.edited || it.stage != Stage.SAVED }; if (open.isNotEmpty()) { notice = "Developing ${open.size} first"; app.darkroom.develop(open.map { it.id }) }
                androidx.compose.runtime.snapshotFlow { ids.map { app.library[it]?.stage } }.first { all -> all.none { it == Stage.WAITING || it == Stage.DEVELOPING } }
                ids.mapNotNull { app.library[it]?.takeIf { p -> p.stage == Stage.SAVED }?.saved?.let(Uri::parse) }
            }
            notice = null; if (uris.isEmpty()) { notice = "Nothing could be developed to share"; return@launch }
            val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0]) else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            startActivity(Intent.createChooser(i.setType(if (originals) "image/x-adobe-dng" else "image/jpeg").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
        }
    }
}
