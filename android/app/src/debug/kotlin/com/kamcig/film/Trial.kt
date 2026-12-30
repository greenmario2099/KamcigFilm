package com.kamcig.film

import android.app.Activity
import android.hardware.camera2.CaptureResult as RS
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import android.widget.TextView
import com.kamcig.film.camera.CameraBox
import com.kamcig.film.camera.Controls
import com.kamcig.film.camera.Lens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Takes real photos with given shutter times and prints what the sensor itself reports, how long it really took and how bright the RAW file is.
 * Extras: lenses "1×,3×", times in seconds "0.5,10", iso or isos "50,800", frames (1 = never merge, 0 = as the app decides, or 4, 8, 16), auto=true for automatic exposure.
 * With dump=true the single frames of night photos are written to the cache as night_0.raw and so on. With keep=true the originals stay for a closer look, otherwise they are removed again; remove "id,id" only removes such photos.
 */
class Trial : Activity() {
    private val app get() = application as KamcigApp
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); val text = TextView(this).apply { setPadding(60, 160, 60, 60); this.text = "Testing shutter times. This closes by itself." }; setContentView(text)
        val names = intent.getStringExtra("lenses")?.split(",") ?: listOf("1×"); val times = (intent.getStringExtra("times") ?: "0.1,0.5,1").split(",").map { (it.toDouble() * 1e9).toLong() }; val isos = intent.getStringExtra("isos")?.split(",")?.map { it.toInt() } ?: listOf(intent.getIntExtra("iso", 50)); val frames = intent.getIntExtra("frames", 1); val byItself = intent.getBooleanExtra("auto", false)
        intent.getStringExtra("remove")?.let { ids -> app.scope.launch { app.library.remove(ids.split(",")); Log.i("Trial", "done, removed ${ids.split(",").size} photos"); finish() }; return }
        val box = CameraBox(app); if (intent.getBooleanExtra("dump", false)) box.spy = { k, b, row -> java.io.FileOutputStream(java.io.File(cacheDir, "night_$k.raw")).channel.use { it.write(b.duplicate().apply { rewind() }) }; Log.i("Trial", "frame $k, $row bytes a row") }; val keep = intent.getBooleanExtra("keep", false)
        app.scope.launch {
            val auto = app.settings.autoDevelop; val many = app.settings.frames; val mine = mutableListOf<String>(); app.settings.autoDevelop = false; app.settings.frames = frames
            fun say(s: String) { Log.i("Trial", s); text.text = "Testing shutter times. This closes by itself.\n\n$s" }
            try {
                for (n in names) { val l = box.lenses.first { Lens.label(it, box.lenses) == n }; box.start(l); var k = 0; while ((box.lens !== l || box.report == null) && k++ < 80) delay(50); delay(1200)
                    for (iso in isos) for (t in times) {
                        val seen = mutableListOf<Triple<Long, Long, Long>>(); val start = SystemClock.elapsedRealtimeNanos(); box.trace = { r -> synchronized(seen) { seen += Triple(SystemClock.elapsedRealtimeNanos() - start, r[RS.SENSOR_EXPOSURE_TIME] ?: 0L, r[RS.SENSOR_TIMESTAMP] ?: 0L) } }
                        box.set(if (byItself) Controls() else Controls(iso = iso, time = t)); delay(if (byItself) 1500 else 500); val before = app.library.photos.map { it.id }.toSet(); val go = SystemClock.elapsedRealtimeNanos(); var caught = 0L
                        val result = runCatching { box.shoot(merge = frames != 1) { caught = SystemClock.elapsedRealtimeNanos() - go } }; val from = SystemClock.elapsedRealtimeNanos(); val old = box.picture; while (box.picture === old && SystemClock.elapsedRealtimeNanos() - from < 200_000_000_000L) delay(10); val back = SystemClock.elapsedRealtimeNanos() - from
                        k = 0; while (box.saving > 0 && k++ < 400) delay(20); val saved = SystemClock.elapsedRealtimeNanos() - go; val new = app.library.photos.filter { it.id !in before }; mine += new.map { it.id }; val long = synchronized(seen) { seen.filter { it.second > 170_000_000L || it.second > t * .9 } }
                        say("lens $n asked ${if (byItself) "nothing" else "${t / 1e9} s, ISO $iso"}: ${result.exceptionOrNull()?.message ?: "caught after ${"%.2f".format(caught / 1e9)} s"}, viewfinder back after ${"%.2f".format(back / 1e9)} s, original saved after ${"%.2f".format(saved / 1e9)} s as ${new.map { it.id }}, frames with a long time ${long.size}: ${long.take(4).map { "%.3f s at %.2f".format(it.second / 1e9, it.first / 1e9) }}, file: ${new.firstOrNull()?.let { it.info + ", " + level(it.id) } ?: "none"}")
                    } }
            } catch (e: Throwable) { Log.w("Trial", "stopped", e) } finally { box.trace = null; box.end(); app.settings.autoDevelop = auto; app.settings.frames = many; if (!keep) app.library.remove(mine); Log.i("Trial", if (keep) "done, removed nothing: $mine" else "done, removed ${mine.size} test photos"); finish() }
        }
    }
    /** Average of the four colour positions above black, from every 37th pixel; Android writes these files uncompressed and in one piece. */
    private fun level(id: String): String = RandomAccessFile(app.library.original(id), "r").use { f ->
        val head = ByteArray(8); f.readFully(head); val b = ByteBuffer.wrap(ByteArray(f.length().toInt()).also { f.seek(0); f.readFully(it) }).order(if (head[0] == 'I'.code.toByte()) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN); val d = b.getInt(4); val n = b.getShort(d).toInt(); var w = 0; var h = 0; var o = 0
        for (i in 0 until n) { val e = d + 2 + 12 * i; val type = b.getShort(e + 2).toInt(); val v = if (type == 3) b.getShort(e + 8).toInt() and 0xffff else b.getInt(e + 8); when (b.getShort(e).toInt() and 0xffff) { 256 -> w = v; 257 -> h = v; 273 -> o = if (b.getInt(e + 4) == 1) v else b.getInt(v) } }
        var sum = 0.0; var c = 0; var full = 0; var i = 0; while (i < w * h) { val v = b.getShort(o + 2 * i).toInt() and 0xffff; sum += v; if (v >= 1020) full++; c++; i += 37 }; "RAW average ${"%.1f".format(sum / c)} (black 64, white 1023), ${"%.1f".format(100.0 * full / c)} % burnt out"
    }
}
