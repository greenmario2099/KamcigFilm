package com.kamcig.film

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class Stage { READY, WAITING, DEVELOPING, SAVED, FAILED }

/** A finished picture in the gallery and the look it was made with. */
data class Print(val uri: String, val look: Look)

/**
 * A photo: an untouched original plus the look you chose. [prints]: the finished pictures in the gallery, one for every look it was saved with, the newest last.
 * [meter]: the exposure our camera found when it took the photo (stops), so that it comes out as the viewfinder showed it; null = measured from the file.
 */
data class Photo(val id: String, val name: String, val taken: Long, val look: Look, val stage: Stage = Stage.READY, val prints: List<Print> = emptyList(), val problem: String? = null, val info: String = "", val version: Int = 0, val meter: Float? = null) {
    /** The picture that shows the look of now, or else the newest one. */
    val saved get() = (prints.lastOrNull { it.look == look } ?: prints.lastOrNull())?.uri
    /** Saved before, but not with the look of now. */
    val edited get() = prints.isNotEmpty() && prints.none { it.look == look }
    /** The picture that saving puts a new one in the place of: only one with the very same look, unless the user says [over]. Up to 0.6.1 it was always the last one, whatever its look. */
    fun replaced(over: Boolean = false) = prints.lastOrNull { it.look == look } ?: if (over) prints.lastOrNull() else null
    fun printed(uri: String, look: Look) = copy(stage = Stage.SAVED, problem = null, prints = prints.filter { it.uri != uri && it.look != look } + Print(uri, look))
    fun json(): String = JSONObject().put("name", name).put("taken", taken).put("look", look.json()).put("stage", stage.name).put("prints", JSONArray(prints.map { JSONObject().put("uri", it.uri).put("look", it.look.json()) })).put("problem", problem).put("info", info).put("version", version).put("meter", meter?.toDouble()).toString()
    companion object {
        /** [old]: entries up to 0.6.1 know a single picture. */
        private fun prints(j: JSONObject, old: String?): List<Print> { val all = j.optJSONArray("prints") ?: return listOfNotNull(old?.let { Print(it, Look.of(j.optJSONObject("savedLook") ?: JSONObject(), print = true)) }); return (0 until all.length()).mapNotNull { all.optJSONObject(it) }.map { Print(it.optString("uri"), Look.of(it.optJSONObject("look") ?: JSONObject(), print = true)) }.filter { it.uri.isNotEmpty() } }
        fun of(id: String, text: String): Photo { val j = JSONObject(text); fun s(k: String) = if (j.isNull(k)) null else j.optString(k).ifEmpty { null }
            return Photo(id, j.optString("name", id), j.optLong("taken"), Look.of(j.optJSONObject("look") ?: JSONObject()), Stage.entries.firstOrNull { it.name == s("stage") } ?: Stage.READY, prints(j, s("saved")), s("problem"), s("info").orEmpty(), j.optInt("version"), j.optDouble("meter").toFloat().takeIf { it.isFinite() }) }
    }
}

/** Puts a finished file in the place of another in one step: whatever happens, either the old or the new one is there. */
fun replace(part: File, to: File) { Files.move(part.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE) }

/**
 * All photos in the app's private folder: one DNG and one small text file each, so nothing can get out of step and a damaged entry never takes others with it.
 * Text files are replaced in one step, which survives a crash or an empty battery at any moment.
 */
class Library(private val context: Context) {
    private val folder = File(context.filesDir, "photos").apply { mkdirs() }
    private val thumbs = File(context.cacheDir, "thumbs").apply { mkdirs() }
    var photos by mutableStateOf(listOf<Photo>()); private set

    /** The untouched photo. Next to it may lie what you painted (.mask, see [Brush]) and its measured polarisation (.pol). */
    fun original(id: String) = File(folder, "$id.dng")
    /** Polarisation measured with a real polariser, if the photo has any. The engine finds it by itself next to the original. */
    fun measurement(id: String) = File(folder, "$id.pol")
    fun thumb(p: Photo) = File(thumbs, "${p.id}_${p.version}.jpg")
    operator fun get(id: String) = photos.firstOrNull { it.id == id }

    /** Reads everything at app start. Work that was interrupted goes back into the queue. */
    @Synchronized fun read() {
        folder.listFiles { f -> f.name.endsWith(".part") }?.forEach { it.delete() }
        photos = folder.listFiles { f -> f.extension == "json" }.orEmpty().mapNotNull { f -> val id = f.nameWithoutExtension; if (!original(id).exists()) null else runCatching { Photo.of(id, f.readText()) }.getOrElse { Photo(id, id, f.lastModified(), Films.all.first().look) } }
            .map { if (it.stage == Stage.DEVELOPING) it.copy(stage = Stage.WAITING) else it }.sortedByDescending { it.taken }
    }

    @Synchronized fun change(id: String, how: (Photo) -> Photo) { val old = get(id) ?: return; val new = how(old); if (new == old) return; write(new); photos = photos.map { if (it.id == id) new else it } }
    private fun write(p: Photo) { val part = File(folder, "${p.id}.json.part"); part.writeText(p.json()); replace(part, File(folder, "${p.id}.json")) }

    /** Takes over a finished original. [part] must already lie in this folder, see [draft]. */
    @Synchronized fun add(part: File, name: String, taken: Long, look: Look, info: String, meter: Float? = null, polarisation: File? = null): Photo {
        var id = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss").format(LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(taken), ZoneId.systemDefault())); if (original(id).exists()) id += "_" + System.nanoTime().toString(36).takeLast(5)
        try { polarisation?.let { replace(it, measurement(id)) }; replace(part, original(id)) } catch (e: IOException) { measurement(id).delete(); throw IOException("the original could not be stored", e) }; return Photo(id, name, taken, look, info = info, meter = meter).also { write(it); photos = (photos + it).sortedByDescending { p -> p.taken } }
    }
    fun draft() = File(folder, "${System.nanoTime()}.dng.part")

    @Synchronized fun remove(ids: Collection<String>) { ids.forEach { id -> get(id)?.let { thumb(it).delete() }; listOf("json", "mask", "pol").forEach { File(folder, "$id.$it").delete() }; original(id).delete() }; photos = photos.filter { it.id !in ids } }

    fun fileName(uri: Uri) = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: uri.lastPathSegment ?: "Photo"
    val used get() = folder.listFiles().orEmpty().sumOf { it.length() }
    val free get() = folder.usableSpace
}
