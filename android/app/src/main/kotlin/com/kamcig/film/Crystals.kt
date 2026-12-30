package com.kamcig.film

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * The light-sensitive part of a film. [size]: width of its large crystals in micrometres; [dense]: crystals per square micrometre of one layer. Real layers are three thin ones on top of
 * each other, with large, medium and small crystals: 2.6, 1.3 and 0.6 um in a film of ISO 450, 4.0, 2.3 and 0.7 um at ISO 750 (Kodak, EP 0969318).
 */
class Emulsion(val size: Float, val dense: Float, val layers: Int) {
    companion object {
        const val THICK = 5.5f; const val STEP = 6.6f                        // height of the three layers of one colour together, and from there to the next, in micrometres (same patent)
        /** Width of the three kinds, as parts of the largest, and how often each covers its layer. The smallest would cover it 2.5 times; most of them are left out, or nobody could look through. */
        val WIDE = floatArrayOf(1f, .5f, .24f); private val COVER = floatArrayOf(1.3f, 1.3f, .5f); const val SPREAD = .2f; const val LUCK = .25f
        private val many = FloatArray(3) { COVER[it] / (WIDE[it] * WIDE[it]) }; val SHARE = FloatArray(3) { many[it] / many.sum() }
        /** Flat crystals all have about the same thickness, so the light one catches grows with its area: four times the speed, twice the width. */
        fun of(f: Film): Emulsion { val r = Cabinet.recipe(f.id); val d = r?.of(0, At.CRYSTAL) ?: (3.25f * sqrt((Regex("\\d+").find(f.name)?.value?.toFloat() ?: 400f) / 600)); return Emulsion(d, many.sum() / (PI.toFloat() / 4 * d * d * exp(2 * SPREAD * SPREAD)), r?.layers?.coerceAtMost(3) ?: 3) }
    }
}

/**
 * The crystals of one square of film, [Cell.SIDE] micrometres wide. A square always holds the same crystals, however often you come back to it.
 * [at]: x, y, z of every crystal. [corner]: its six corners relative to that, 18 numbers. [rank]: its sensitivity from 0 (first to develop) to 1. [layer]: 0 = red, 1 = green, 2 = blue.
 */
class Cell(val count: Int, val at: FloatArray, val corner: FloatArray, val radius: FloatArray, val rank: FloatArray, val layer: ByteArray) {
    companion object {
        const val SIDE = 8f
        fun of(ix: Int, iy: Int, e: Emulsion, seed: Int): Cell {
            val r = Random((ix * 73856093) xor (iy * 19349663) xor (seed * 83492791)); fun normal() = (sqrt(-2 * ln(1 - r.nextDouble())) * cos(2 * PI * r.nextDouble())).toFloat()
            val mean = e.dense * SIDE * SIDE; val n = IntArray(e.layers) { (mean + sqrt(mean) * normal() + .5f).toInt().coerceAtLeast(0) }; val all = n.sum(); val at = FloatArray(3 * all); val corner = FloatArray(18 * all); val radius = FloatArray(all); val rank = FloatArray(all); val layer = ByteArray(all); var i = 0
            for (l in 0 until e.layers) repeat(n[l]) {
                val which = r.nextFloat(); val kind = if (which < Emulsion.SHARE[0]) 0 else if (which < Emulsion.SHARE[0] + Emulsion.SHARE[1]) 1 else 2; val wide = ln(Emulsion.WIDE[kind]) + Emulsion.SPREAD * normal(); val big = e.size / 2 * exp(wide); at[3 * i] = (ix + r.nextFloat()) * SIDE; at[3 * i + 1] = (iy + r.nextFloat()) * SIDE; at[3 * i + 2] = l * Emulsion.STEP + r.nextFloat() * Emulsion.THICK; radius[i] = big; layer[i] = l.toByte()
                rank[i] = late(wide + Emulsion.LUCK * normal())                  // large crystals catch more light, but chance has its say too; evenly spread from 0 to 1
                // a flat hexagon, lying almost level, with every second corner cut off by a different amount
                val lean = .17f * normal(); val way = r.nextFloat() * 2 * PI.toFloat(); val spin = r.nextFloat() * 2 * PI.toFloat(); val cut = .72f + .28f * r.nextFloat(); val nx = sin(lean) * cos(way); val ny = sin(lean) * sin(way)
                for (k in 0 until 6) { val a = spin + k * PI.toFloat() / 3; val q = big * if (k and 1 == 0) 1f else cut; val x = q * cos(a); val y = q * sin(a); corner[18 * i + 3 * k] = x; corner[18 * i + 3 * k + 1] = y; corner[18 * i + 3 * k + 2] = -(nx * x + ny * y) }
                i++ }
            return Cell(all, at, corner, radius, rank, layer)
        }
        /** Share of all crystals that are more sensitive than one with this much width and luck. */
        private fun late(x: Float): Float { val s = sqrt(Emulsion.SPREAD * Emulsion.SPREAD + Emulsion.LUCK * Emulsion.LUCK); var p = 0f; for (k in 0..2) p += Emulsion.SHARE[k] * below((ln(Emulsion.WIDE[k]) - x) / s); return p }
        /** Share of a normal distribution below [x] (error under 0.0001). */
        fun below(x: Float): Float { val t = 1 / (1 + .2316419 * abs(x)); val d = .3989423 * exp(-x * x / 2.0) * t * (.3193815 + t * (-.3565638 + t * (1.781478 + t * (-1.821256 + t * 1.330274)))); return (if (x > 0) 1 - d else d).toFloat() }
    }
}

/** How much develops around a point of the photo, read by Engine.probe: 64 x 64 pixels, three layers, and the pixel the first one stands for. */
class Probe(private val v: FloatArray, val left: Int, val top: Int) {
    constructor(all: FloatArray) : this(all, all[all.size - 2].toInt(), all[all.size - 1].toInt())
    /** Share of the crystals of [layer] that develops at a place given in pixels of the photo. Between pixels it changes gradually. */
    fun share(x: Float, y: Float, layer: Int): Float {
        val u = (x - .5f - left).coerceIn(0f, 62.999f); val w = (y - .5f - top).coerceIn(0f, 62.999f); val i = floor(u).toInt(); val j = floor(w).toInt(); val a = u - i; val b = w - j; fun p(dx: Int, dy: Int) = v[((j + dy) * 64 + i + dx) * 3 + layer]
        return (p(0, 0) * (1 - a) + p(1, 0) * a) * (1 - b) + (p(0, 1) * (1 - a) + p(1, 1) * a) * b
    }
    /** Whether a place is far enough inside to be trusted; otherwise it is time to read again. */
    fun covers(x: Float, y: Float, margin: Float) = x - left > margin && y - top > margin && left + 64 - x > margin && top + 64 - y > margin
}

enum class Seen { CRYSTALS, CLOUDS }
enum class Side { TOP, SPACE, EDGE }

/** Everything about the current view through the microscope. Lengths in micrometres on the film. [wide]: how much film fits across the picture. */
data class Sight(val x: Float, val y: Float, val wide: Float, val seen: Seen = Seen.CRYSTALS, val side: Side = Side.TOP, val yaw: Float = .6f, val pitch: Float = 1.05f, val layer: Int = -1, val negative: Boolean = false, val unexposed: Boolean = true)

/** Turns crystals into triangles for the screen. Kept apart from the screen itself so that it can be tested without one. */
class Bench(private val e: Emulsion, private val seed: Int, private val pixel: Float) {
    private val cells = object : LinkedHashMap<Long, Cell>(64, .75f, true) { override fun removeEldestEntry(old: MutableMap.MutableEntry<Long, Cell>) = size > 160 }
    var points = FloatArray(0); private set; var places = FloatArray(0); private set; var colours = IntArray(0); private set; var order = ShortArray(0); private set
    /** Crystals drawn, and how many crystals there are in the view and have developed. */
    var drawn = 0; private set; var total = 0; private set; var developed = 0; private set
    /** The widest view in which single crystals still make sense. */
    val widest = sqrt(MOST / (e.dense * e.layers)) * .7f
    val grey = e.layers == 1
    /** Strength of one dye cloud: where every crystal of a layer has developed, its clouds together just reach full light, or in the negative dark dye. */
    private val faint = FloatArray(3) { .85f / (e.dense * AREA * cloud(it) * cloud(it)) }; private val weak = FloatArray(3) { (1.25f / (e.dense * AREA * cloud(it) * cloud(it))).coerceAtMost(.6f) }

    /** Fills [points] (6 corners per crystal, or 4 for dye clouds, x and y in screen pixels from the middle) and [colours] for a picture of [w] x [h] pixels, farthest first. */
    fun set(s: Sight, probe: Probe?, w: Float, h: Float) {
        val scale = w / s.wide; val half = if (s.side == Side.TOP) floatArrayOf(s.wide / 2, s.wide / 2 * h / w) else if (s.side == Side.EDGE) floatArrayOf(s.wide / 2 + e.size, 2f) else floatArrayOf(s.wide * .36f, s.wide * .36f); val edge = e.size * 2; val over = if (s.side == Side.TOP) edge else 0f
        val pitch = when (s.side) { Side.TOP -> 0f; Side.SPACE -> s.pitch; Side.EDGE -> PI.toFloat() / 2 }; val yaw = if (s.side == Side.SPACE) s.yaw else 0f; val cy = cos(yaw); val sy = sin(yaw); val cp = cos(pitch); val sp = sin(pitch); val middle = (e.layers * Emulsion.STEP - 1) / 2; val far = s.wide * 3.5f
        val x0 = floor((s.x - half[0] - edge) / Cell.SIDE).toInt(); val x1 = floor((s.x + half[0] + edge) / Cell.SIDE).toInt(); val y0 = floor((s.y - half[1] - edge) / Cell.SIDE).toInt(); val y1 = floor((s.y + half[1] + edge) / Cell.SIDE).toInt()
        val near = ArrayList<Cell>(); for (iy in y0..y1) for (ix in x0..x1) near += cells.getOrPut(ix.toLong() shl 32 or (iy.toLong() and 0xffffffffL)) { Cell.of(ix, iy, e, seed) }
        var keys = LongArray(1024); var n = 0; total = 0; developed = 0
        near.forEachIndexed { c, cell -> for (i in 0 until cell.count) {
            val dx = cell.at[3 * i] - s.x; val dy = cell.at[3 * i + 1] - s.y; if (abs(dx) > half[0] + over || abs(dy) > half[1] + over) continue
            val l = cell.layer[i].toInt(); if (s.layer >= 0 && e.layers > 1 && l != s.layer) continue
            val on = probe != null && cell.rank[i] < probe.share(cell.at[3 * i] / pixel, cell.at[3 * i + 1] / pixel, l); total++; if (on) developed++; if (!on && (s.seen == Seen.CLOUDS || !s.unexposed)) continue
            val depth = (dx * sy + dy * cy) * sp + (cell.at[3 * i + 2] - middle) * cp; if (n == keys.size) keys = keys.copyOf(2 * n)
            keys[n++] = ((depth + 4096f) * 1024).toLong() shl 36 or ((if (on) 1L else 0L) shl 35) or (c.toLong() shl 20) or i.toLong()
        } }
        keys.sort(0, n); val m = if (s.seen == Seen.CLOUDS) 4 else 6; val t = if (m == 4) 6 else 12; drawn = minOf(n, 65535 / m); val skip = n - drawn
        if (points.size < drawn * m * 2) { points = FloatArray(drawn * m * 2); places = FloatArray(drawn * m * 2); colours = IntArray(drawn * m); order = ShortArray(drawn * 12) }
        for (d in 0 until drawn) {
            val key = keys[skip + d]; val cell = near[(key shr 20 and 0x7fff).toInt()]; val i = (key and 0xfffff).toInt(); val on = key shr 35 and 1L == 1L; val l = cell.layer[i].toInt(); val px = cell.at[3 * i] - s.x; val py = cell.at[3 * i + 1] - s.y; val pz = cell.at[3 * i + 2] - middle
            if (m == 4) {
                val a = px * cy - py * sy; val b = (px * sy + py * cy) * cp - pz * sp; val z = (px * sy + py * cy) * sp + pz * cp; val f = scale / (if (s.side == Side.SPACE) 1 - z / far else 1f); val r = cloud(l) * (.7f + .3f * cell.radius[i] / (e.size / 2)); val colour = dye(l, s.negative, e.layers, if (s.negative) weak[l] else faint[l])
                for (k in 0 until 4) { val u = if (k == 0 || k == 3) -1f else 1f; val v = if (k < 2) -1f else 1f; val o = d * 4 + k; points[2 * o] = (a + u * r) * f; points[2 * o + 1] = (b + v * r) * f; places[2 * o] = (u + 1) / 2 * SPOT; places[2 * o + 1] = (v + 1) / 2 * SPOT; colours[o] = colour }
                for (k in 0 until 6) order[d * 6 + k] = (d * 4 + FAN[k]).toShort()
            } else {
                val c0 = cell.corner; val o0 = 18 * i; val colour = plate(l, on, s.negative, e.layers, if (s.side == Side.TOP) .72f else 1f, c0[o0 + 2] / cell.radius[i], c0[o0 + 5] / cell.radius[i])
                for (k in 0 until 6) { val qx = px + c0[o0 + 3 * k]; val qy = py + c0[o0 + 3 * k + 1]; val qz = pz + c0[o0 + 3 * k + 2]; val y2 = qx * sy + qy * cy; val z = y2 * sp + qz * cp; val f = scale / (if (s.side == Side.SPACE) 1 - z / far else 1f); val o = d * 6 + k; points[2 * o] = (qx * cy - qy * sy) * f; points[2 * o + 1] = (y2 * cp - qz * sp) * f; colours[o] = colour }
                for (k in 0 until 12) order[d * 12 + k] = (d * 6 + FAN[k]).toShort()
            }
        }
        indices = drawn * t
    }
    var indices = 0; private set

    companion object {
        /** Most crystals to handle at once; a smooth picture on both phones allows about this many. */
        const val MOST = 9000f
        /** Width of the soft spot that dye clouds are drawn with, in pixels. */
        const val SPOT = 64
        private val FAN = intArrayOf(0, 1, 2, 0, 2, 3, 0, 3, 4, 0, 4, 5)
        private fun argb(a: Float, r: Float, g: Float, b: Float) = ((a * 255 + .5f).toInt().coerceIn(0, 255) shl 24) or ((r * 255 + .5f).toInt().coerceIn(0, 255) shl 16) or ((g * 255 + .5f).toInt().coerceIn(0, 255) shl 8) or (b * 255 + .5f).toInt().coerceIn(0, 255)
        /** Light each layer records, or the dye it leaves in the negative. */
        private fun dye(l: Int, negative: Boolean, layers: Int, a: Float) = if (layers == 1) (if (negative) argb(a, .05f, .05f, .05f) else argb(a, 1f, 1f, 1f)) else if (negative) when (l) { 0 -> argb(a, .05f, .62f, .74f); 1 -> argb(a, .82f, .12f, .5f); else -> argb(a, .98f, .84f, .08f) } else when (l) { 0 -> argb(a, 1f, .10f, .06f); 1 -> argb(a, .08f, 1f, .12f); else -> argb(a, .06f, .14f, 1f) }
        /** Reach of a dye cloud: 3 micrometres across, 5 in the blue layer, plus its soft edge. */
        private fun cloud(l: Int) = if (l == 2) 3.4f else 2.2f
        /** Area of the soft spot in units of its radius squared, weighted with its strength. */
        private const val AREA = 1.02f
        /** A crystal catches the light differently as it leans. */
        private fun plate(l: Int, on: Boolean, negative: Boolean, layers: Int, see: Float, a: Float, b: Float): Int { val shine = (.86f + 1.1f * (a + .6f * b)).coerceIn(.55f, 1.25f)
            return if (negative) { if (on) argb(.9f * see, .17f * shine, .16f * shine, .18f * shine) else argb(.34f, .80f * shine, .72f * shine, .50f * shine) }
            else if (!on) argb(.16f, .62f * shine, .62f * shine, .60f * shine) else if (layers == 1) argb(.88f * see, .92f * shine, .92f * shine, .90f * shine) else when (l) { 0 -> argb(.86f * see, 1f * shine, .36f * shine, .28f * shine); 1 -> argb(.86f * see, .36f * shine, .84f * shine, .44f * shine); else -> argb(.86f * see, .34f * shine, .52f * shine, 1f * shine) } }
        /** A round length for the scale bar that takes at most [share] of a view [wide] micrometres across. */
        fun bar(wide: Float, share: Float = .3f): Float { var best = .5f; for (p in listOf(1f, 10f, 100f, 1000f)) for (k in listOf(1f, 2f, 5f)) if (k * p <= wide * share) best = k * p; return best }
        /** A step on the film as seen on the screen when the photo is turned clockwise by [turn] degrees. */
        fun turned(dx: Float, dy: Float, turn: Int): Pair<Float, Float> = when (turn) { 90 -> -dy to dx; 180 -> -dx to -dy; 270 -> dy to -dx; else -> dx to dy }
    }
}
