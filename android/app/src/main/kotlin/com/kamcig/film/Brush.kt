package com.kamcig.film

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Areas you painted for the filter: 127 = always works here, -127 = never, 0 = the app decides. 256 cells along the long side of the whole photo, as it lies in the file. */
class Brush(val width: Int, val height: Int, val cells: ByteArray = ByteArray(width * height)) {
    /** A soft line from one point to another (0..1 over the whole photo); [radius] is a part of the photo's width. Returns a new state, so that undo can go back. */
    fun stroke(x0: Float, y0: Float, x1: Float, y1: Float, radius: Float, add: Boolean): Brush {
        val out = cells.copyOf(); val r = max(radius * width, 1f); val n = max(1, ceil(hypot((x1 - x0) * width, (y1 - y0) * height) / (r / 3)).toInt())
        for (i in 0..n) { val cx = (x0 + (x1 - x0) * i / n) * width; val cy = (y0 + (y1 - y0) * i / n) * height
            for (y in max(0, floor(cy - r).toInt())..min(height - 1, ceil(cy + r).toInt())) for (x in max(0, floor(cx - r).toInt())..min(width - 1, ceil(cx + r).toInt())) {
                val k = ((1 - hypot(x + .5f - cx, y + .5f - cy) / r) * 1.6f).coerceIn(0f, 1f); if (k <= 0f) continue; val at = y * width + x; val v = out[at].toInt(); val to = ((if (add) 127 else -127) * k).roundToInt(); out[at] = (if (add) max(v, if (v < 0) (v + (127 - v) * k).roundToInt() else to) else min(v, if (v > 0) (v - (127 + v) * k).roundToInt() else to)).toByte() } }
        return Brush(width, height, out)
    }
    val empty get() = cells.all { it.toInt() == 0 }

    companion object {
        fun of(width: Int, height: Int) = if (width >= height) Brush(256, max(1, 256 * height / width)) else Brush(max(1, 256 * width / height), 256)
        // The states of the photo that is being edited; every look names the one it belongs to. Only the last one is stored, next to the original.
        private val states = ConcurrentHashMap<String, Brush>()
        private fun file(photo: File) = File(photo.path.removeSuffix(".dng") + ".mask")
        fun keep(photo: File, state: Int, b: Brush) { states["${photo.path}#$state"] = b }
        fun drop(photo: File, state: Int) { states.remove("${photo.path}#$state") }
        fun find(photo: File, state: Int): Brush? = if (state == 0) null else states["${photo.path}#$state"] ?: read(photo, state)
        fun store(photo: File, state: Int) { val b = states["${photo.path}#$state"] ?: return; val to = file(photo); val part = File(to.path + ".part")
            DataOutputStream(part.outputStream().buffered()).use { o -> o.writeInt(MAGIC); o.writeInt(state); o.writeShort(b.width); o.writeShort(b.height); DeflaterOutputStream(o).use { it.write(b.cells) } }; replace(part, to) }
        /** After editing: the stored state is enough. */
        fun close(photo: File) { states.keys.removeAll { it.startsWith("${photo.path}#") } }
        private fun read(photo: File, state: Int): Brush? = runCatching { DataInputStream(file(photo).inputStream().buffered()).use { i -> if (i.readInt() != MAGIC || i.readInt() != state) return null; val w = i.readUnsignedShort(); val h = i.readUnsignedShort(); if (w !in 1..256 || h !in 1..256) return null; val a = ByteArray(w * h); DataInputStream(InflaterInputStream(i)).readFully(a); Brush(w, h, a) } }.getOrNull()
        private const val MAGIC = 0x4b425231
    }
}
