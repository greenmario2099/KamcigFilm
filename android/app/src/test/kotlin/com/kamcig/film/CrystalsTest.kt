package com.kamcig.film

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** The microscope must show what the engine calculated, not just something pretty. */
class CrystalsTest {
    init { Cabinet.open(kotlin.io.path.createTempDirectory("films").toFile(), java.io.File("../../engine/assets/library.bin").readBytes()) { "" } }
    private val film = Films["night500"]; private val e = Emulsion.of(film)
    private fun probe(f: (Int, Int, Int) -> Float) = Probe(FloatArray(64 * 64 * 3 + 2).also { a -> for (y in 0 until 64) for (x in 0 until 64) for (l in 0 until 3) a[(y * 64 + x) * 3 + l] = f(x, y, l); a[a.size - 2] = 1000f; a[a.size - 1] = 2000f })

    @Test fun aPlaceAlwaysHoldsTheSameCrystals() { val a = Cell.of(12, -7, e, 5); val b = Cell.of(12, -7, e, 5); assertArrayEquals(a.at, b.at, 0f); assertArrayEquals(a.rank, b.rank, 0f); assertTrue(!a.at.contentEquals(Cell.of(13, -7, e, 5).at)); assertTrue((0 until a.count).all { a.at[3 * it] in 96f..104f && a.at[3 * it + 1] in -56f..-48f }) }
    @Test fun sizesAndNumbersFitTheFilm() {
        val cells = List(60) { Cell.of(it, 3, e, 1) }; val all = cells.sumOf { it.count }; assertEquals(1.0, all / (60 * 64.0 * e.dense * 3), .03); val r = cells.flatMap { it.radius.toList() }.sorted(); assertTrue("three kinds of crystals", r[r.size / 5] < .16f * e.size && r[r.size * 95 / 100] > .4f * e.size); assertTrue(e.size in 2.9f..3.1f)
        assertTrue(Emulsion.of(Films["day50"]).size < 1f && Emulsion.of(Films["portra800"]).size > 3.6f); assertEquals(1, Emulsion.of(Films["mono400"]).layers); assertEquals(.5f, Cell.below(0f), 1e-4f); assertEquals(.8413f, Cell.below(1f), 1e-3f); assertEquals(.0228f, Cell.below(-2f), 1e-3f)
    }
    /** The share of developed crystals equals what the engine says, and the large ones go first. */
    @Test fun asManyDevelopAsTheEngineSays() {
        for (p in listOf(.05f, .3f, .7f)) { var on = 0; var n = 0; var big = 0.0; var small = 0.0; for (k in 0 until 80) { val c = Cell.of(k, 1, e, 9); for (i in 0 until c.count) { n++; if (c.rank[i] < p) { on++; big += c.radius[i] } else small += c.radius[i] } }; assertEquals(p.toDouble(), on.toDouble() / n, .012); assertTrue(big / on > 1.15 * small / (n - on)) }
        val b = Bench(e, 1, 8.8f); val s = Sight(1032 * 8.8f, 2032 * 8.8f, 30f); b.set(s, probe { _, _, l -> .2f + .3f * l }, 1000f, 1400f); assertEquals(.5, b.developed.toDouble() / b.total, .03); for (l in 0..2) { b.set(s.copy(layer = l), probe { _, _, k -> .2f + .3f * k }, 1000f, 1400f); assertEquals(.2 + .3 * l, b.developed.toDouble() / b.total, .04) }
        b.set(s, null, 1000f, 1400f); assertEquals(0, b.developed)
    }
    @Test fun theProbeIsReadAtTheRightPlace() { val p = probe { x, y, _ -> x / 100f + y / 1000f }; assertEquals(.10f + .020f, p.share(1010.5f, 2020.5f, 0), 1e-5f); assertEquals(.105f + .020f, p.share(1011f, 2020.5f, 2), 1e-5f); assertTrue(p.covers(1032f, 2032f, 20f) && !p.covers(1010f, 2032f, 20f)) }
    /** Every view stays within what the graphics chip can address, with whole triangles inside the picture. */
    @Test fun viewsAreComplete() {
        val b = Bench(e, 1, 8.8f); val p = probe { _, _, _ -> .5f }
        for (side in Side.entries) for (seen in Seen.entries) for (wide in listOf(4f, 15f, b.widest)) { b.set(Sight(9000f, 18000f, wide, seen, side), p, 1080f, 1500f); val m = if (seen == Seen.CLOUDS) 4 else 6; assertTrue("$side $seen $wide ${b.drawn}", b.drawn > 0 && b.drawn * m <= 65535 && b.total < 14000)
            assertTrue((0 until b.indices).all { (b.order[it].toInt() and 0xffff) < b.drawn * m }); val x = (0 until b.drawn * m).map { abs(b.points[2 * it]) }; assertTrue("$side $seen $wide ${x.max()}", x.max() < (wide / 2 + 9f) * 1.5f * 1080 / wide) }
        assertEquals(10f, Bench.bar(40f), 0f); assertEquals(2f, Bench.bar(8f), 0f)
        // turning the view a quarter must move a point on the right to the bottom, as turning the photo does
        Bench.turned(1f, 0f, 90).let { (x, y) -> assertEquals(0f, x, 1e-6f); assertEquals(1f, y, 1e-6f) }
    }
}
