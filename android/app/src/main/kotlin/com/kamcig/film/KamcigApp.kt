package com.kamcig.film

import android.app.Application
import android.content.ComponentCallbacks2
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Holds the few things that live as long as the app does. */
class KamcigApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var settings: Settings; private set
    lateinit var library: Library; private set
    lateinit var quick: Engine; internal set           // pictures for the screen and the viewfinder
    lateinit var full: Engine; internal set           // full quality: queue, zoomed-in view, thumbnails
    lateinit var darkroom: Darkroom; internal set
    var copied by mutableStateOf<Look?>(null)         // a look on its way from one photo to others
    var trouble by mutableStateOf<String?>(null)      // something the user should know wherever they are
    var fresh by mutableIntStateOf(0)                 // counts up when a thumbnail has been made

    override fun onCreate() {
        super.onCreate(); Cabinet.open(java.io.File(filesDir, "films"), assets.open("library.bin").use { it.readBytes() }) { Engine.folder(this) }; settings = Settings(this); library = Library(this); quick = Engine(this, "quick"); full = Engine(this, "full"); darkroom = Darkroom(this, library, full, scope, settings)
        scope.launch(Dispatchers.IO) { library.read(); darkroom.go(); Cabinet.tidy(films()) }
    }
    override fun onTrimMemory(level: Int) { super.onTrimMemory(level); if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) scope.launch { quick.rest(); if (darkroom.waiting == 0) full.rest() } }
    /** Every film that a photo, a finished picture, a preset or the camera names. */
    fun films(): Set<String> = (library.photos.flatMap { p -> p.prints.map { it.look.film } + p.look.film } + settings.presets.map { it.second.film } + settings.film + listOfNotNull(copied?.film)).toSet()
    fun thumbs(ids: Collection<String>) { scope.launch { ids.toList().forEach { id -> library[id]?.let { darkroom.thumb(it) }; fresh++ } } }
}
