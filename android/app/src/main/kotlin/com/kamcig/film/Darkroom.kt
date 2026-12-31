package com.kamcig.film

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Develops photos in full quality, one after the other, and puts them in the gallery. */
class Darkroom(private val context: Context, private val library: Library, private val engine: Engine, private val scope: CoroutineScope, private val settings: Settings) {
    private var job: Job? = null
    var paused by mutableStateOf(false); private set
    var done by mutableIntStateOf(0); private set           // finished since the queue last ran empty
    val waiting get() = library.photos.count { it.stage == Stage.WAITING || it.stage == Stage.DEVELOPING }

    fun develop(ids: Collection<String>) { ids.forEach { id -> library.change(id) { it.copy(stage = Stage.WAITING, problem = null) } }; go() }
    fun withdraw(ids: Collection<String>) = ids.forEach { id -> library.change(id) { if (it.stage == Stage.WAITING) it.copy(stage = if (it.prints.isNotEmpty()) Stage.SAVED else Stage.READY) else it } }
    fun pause(yes: Boolean) { paused = yes; if (!yes) go() }

    fun go() {
        if (paused || job?.isActive == true || waiting == 0) return
        if (waiting > 1) DarkroomService.start(context)      // several photos: keep going when you leave the app
        job = scope.launch(Dispatchers.Default) {
            while (!paused) { val p = library.photos.lastOrNull { it.stage == Stage.WAITING } ?: break; one(p); done++ }
            if (waiting == 0) done = 0; engine.rest()
        }
    }

    private suspend fun one(p: Photo) {
        library.change(p.id) { it.copy(stage = Stage.DEVELOPING) }
        val result = runCatching { save(p) }
        result.exceptionOrNull()?.let { if (it is CancellationException) throw it; Log.w("Darkroom", p.id, it) }
        library.change(p.id) { result.fold({ uri -> it.printed(uri.toString(), p.look) }, { e -> it.copy(stage = Stage.FAILED, problem = e.message ?: "unknown problem") }) }
    }

    /** Writes the finished picture. Every look gets a file of its own, named after its film; only a picture with the very same look is replaced, or the last one if [over] asks for it. */
    suspend fun save(p: Photo, over: Boolean = false): Uri = withContext(Dispatchers.IO) {
        val old = p.replaced(over)?.uri?.let(Uri::parse)?.takeIf { runCatching { context.contentResolver.openFileDescriptor(it, "rw")?.use { true } ?: false }.getOrDefault(false) }
        put(fileName(p, ".jpg"), "image/jpeg", p.taken, old) { engine.save(library.original(p.id), 1, p.look, settings.quality, it.fd, p.meter) }
    }

    /** Puts a file into the gallery, new or in the place of [old]. Other apps see a new one only when it is complete. */
    private suspend fun put(name: String, mime: String, taken: Long, old: Uri?, write: suspend (ParcelFileDescriptor) -> Unit): Uri {
        val resolver = context.contentResolver
        val uri = old ?: resolver.insert(if (mime.startsWith("video")) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name); put(MediaStore.Images.Media.MIME_TYPE, mime); put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/${album(settings.album)}")
            put(MediaStore.Images.Media.DATE_TAKEN, taken); put(MediaStore.Images.Media.IS_PENDING, 1)
        }) ?: throw IOException("the gallery refused the photo")
        try {
            resolver.openFileDescriptor(uri, "rwt")?.use { write(it) } ?: throw IOException("the gallery refused the photo")
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null); if (old != null) runCatching { resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.DISPLAY_NAME, name) }, null, null) }; return uri
        } catch (e: Throwable) { if (old == null) resolver.delete(uri, null, null); throw e }
    }

    /** Writes 32-bit HDR TIFF files for editing on a computer, one after the other, and reports how it went. */
    fun export(ids: List<String>, say: (String) -> Unit) = scope.launch { write(ids, "HDR TIFF", 400_000_000, say) { p -> put(fileName(p, "_HDR.tif"), "image/tiff", p.taken, null) { engine.tiff(library.original(p.id), p.look, it.fd, p.meter) } } }

    /** Copies the originals into the gallery folder: the RAW photo as it was taken, byte for byte, without film. */
    fun originals(ids: List<String>, say: (String) -> Unit) = scope.launch { write(ids, "DNG", 100_000_000, say) { p -> put("RAW_${p.id}.dng", "image/x-adobe-dng", p.taken, null) { fd -> copy(library.original(p.id), fd) } } }

    private suspend fun write(ids: List<String>, what: String, room: Long, say: (String) -> Unit, each: suspend (Photo) -> Unit) {
        var good = 0; var reason: String? = null
        for ((i, id) in ids.withIndex()) {
            val p = library[id] ?: continue; say(if (ids.size == 1) "Writing the $what" else "Writing $what ${i + 1} of ${ids.size}")
            try { if (library.free < room) throw IOException("not enough free storage"); withContext(Dispatchers.IO) { each(p) }; good++ } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w("Darkroom", "$what $id", e); reason = e.message }
        }
        say(when { reason == null && good == 1 -> "$what saved in Pictures / ${album(settings.album)}"; reason == null -> "$good ${what}s saved in Pictures / ${album(settings.album)}"; good == 0 -> "$what not saved: $reason"; else -> "$good ${what}s saved, ${ids.size - good} not: $reason" })
        if (waiting == 0) engine.rest()
    }

    /** How far the clip that is being made has got, 0 to 1. */
    var filming by mutableStateOf<Float?>(null); private set
    /** Saves the photo as a short video in which its filter moves. */
    fun film(id: String, say: (String) -> Unit) = scope.launch {
        val p = library[id] ?: return@launch; if (filming != null) { say("Another clip is still being made"); return@launch }; filming = 0f
        try { if (library.free < 300_000_000) throw IOException("not enough free storage"); withContext(Dispatchers.IO) { put(fileName(p, "_clip.mp4"), "video/mp4", System.currentTimeMillis(), null) { fd -> Clip.write(engine, library.original(p.id), p.look, p.meter, fd.fileDescriptor) { filming = it } } }; say("Clip saved in Pictures / ${album(settings.album)}") }
        catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w("Darkroom", "clip $id", e); say("Clip not saved: ${e.message}") } finally { filming = null; if (waiting == 0) engine.rest() }
    }

    /** Copies a RAW file into the app, after making sure the engine can read it. */
    suspend fun import(uri: Uri): Photo = withContext(Dispatchers.IO) {
        val part = library.draft()
        try {
            (context.contentResolver.openInputStream(uri) ?: throw IOException("the file could not be opened")).use { i -> part.outputStream().use { i.copyTo(it, 1 shl 20) } }
            val look = Films[settings.film].look.copy(format = settings.format); val i = engine.info(part, look)
            library.add(part, library.fileName(uri), when0(i.taken), look, describe(i)).also { thumb(it) }
        } catch (e: Throwable) { part.delete(); throw e }
    }

    /** A small picture for the grid, in the photo's own look. */
    suspend fun thumb(p: Photo) = withContext(Dispatchers.IO) {
        val to = library.thumb(p); if (to.exists()) return@withContext; val part = File(to.path + ".part")
        try { android.os.ParcelFileDescriptor.open(part, android.os.ParcelFileDescriptor.parseMode("rwt")).use { engine.save(library.original(p.id), 8, p.look, 88, it.fd, p.meter) }; part.renameTo(to) } catch (e: Exception) { part.delete(); if (e is CancellationException) throw e; Log.w("Darkroom", "thumb ${p.id}", e) }
    }

    companion object {
        /** The whole file, checked by its length. */
        fun copy(from: File, to: ParcelFileDescriptor) { val n = from.inputStream().use { i -> java.io.FileOutputStream(to.fileDescriptor).use { o -> i.copyTo(o, 1 shl 20) } }; if (n == 0L || n != from.length()) throw IOException("the copy is not complete") }
        /** "Film_20261230_175712_FujiPro400H.jpg". If there is one already, the gallery adds a number by itself. */
        fun fileName(p: Photo, end: String) = "Film_${p.id}_${Films[p.look.film].name.filter { it.isLetterOrDigit() }}${if (p.look.scanned) "Scan" else ""}$end"
        /** A folder name every file system accepts. */
        fun album(s: String) = s.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").trim().trim('.').take(60).trim().ifEmpty { "Kamcig Film" }
        private val EXIF = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")
        fun when0(exif: String): Long = runCatching { LocalDateTime.parse(exif.take(19), EXIF).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrDefault(System.currentTimeMillis())
        /** "1/120 s · ISO 320 · 5.4 mm · f/1.8" */
        fun describe(i: Info) = listOfNotNull(shutter(i.time.toDouble()).takeIf { i.time > 0 }, "ISO ${i.iso}".takeIf { i.iso > 0 }, "%.1f mm".format(i.focal).takeIf { i.focal > 0 }, "f/%.1f".format(i.aperture).takeIf { i.aperture > 0 }).joinToString(" · ")
        fun shutter(s: Double) = when { s >= 10 -> "%.0f s".format(s); s >= .3 -> "%.1f s".format(s).replace(".0 s", " s"); s > 0 -> "1/%.0f".format(1 / s); else -> "–" }
    }
}
