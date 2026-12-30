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
            val touch = LocalHapticFeedback.current; val still = remember { object : HapticFeedback { override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {} } }
            CompositionLocalProvider(LocalHapticFeedback provides if (app.settings.haptics) touch else still) { Box(Modifier.fillMaxSize().background(Ink.paper)) {
                when {
                    place.startsWith("edit/") -> Editor(app, place.removePrefix("edit/"), { place = "photos" }, { id, original -> share(listOf(id), original) }, { notice = it }, { place = "micro/$it" }) { place = "make/${place.removePrefix("edit/")}" }
                    place.startsWith("make/") -> place.removePrefix("make/").let { id -> FilmMaker(app, id, { place = "edit/$id" }) { notice = it } }
                    place.startsWith("micro/") -> place.removePrefix("micro/").let { id -> Microscope(app, id) { place = "edit/$id" } }
                    place == "settings" -> { BackHandler { place = "photos" }; SettingsScreen(app, { if (it) askPlace.launch(Manifest.permission.ACCESS_FINE_LOCATION) else app.settings.location = false }) { place = "photos" } }
                    place == "camera" -> CameraScreen(app, this@MainActivity, camera, { askCamera.launch(Manifest.permission.CAMERA) }, { place = "photos" }, { place = "edit/$it" }, { notice = it })
                    else -> { BackHandler(camera) { place = "camera" }; Photos(app, { place = "edit/$it" }, { if (!camera) askCamera.launch(Manifest.permission.CAMERA); place = "camera" }, { place = "settings" }, { share(it, false) }, ::import, { notice = it }) }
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

    /** RAW files sent here from a gallery or a file manager. */
    private fun take(i: Intent?) {
        val uris = when (i?.action) { Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java)); Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(i, Intent.EXTRA_STREAM, Uri::class.java).orEmpty(); Intent.ACTION_VIEW -> listOfNotNull(i.data); else -> return }
        if (uris.isNotEmpty()) { jump = "photos"; import(uris) }
    }

    private fun import(uris: List<Uri>) {
        app.scope.launch {
            var good = 0; var reason: String? = null; if (uris.size > 1) { notice = "Importing ${uris.size} photos"; askForNotifications() }
            for (u in uris) try { app.darkroom.import(u); app.fresh++; good++ } catch (e: CancellationException) { throw e } catch (e: Exception) { reason = e.message }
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
