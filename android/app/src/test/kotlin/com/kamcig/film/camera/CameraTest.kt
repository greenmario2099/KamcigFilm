package com.kamcig.film.camera

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.log2

/** The parts of the camera that need no camera. */
class CameraTest {
    private class Frame(val number: Int) : AutoCloseable { val closed = AtomicInteger(0); override fun close() { closed.incrementAndGet() } }

    @Test fun frameGoesToWhoeverWaits() = runBlocking {
        val h = Handover<Frame> { it() }; val early = Frame(1); assertFalse("nobody waits yet", h.offer(early)); var begun = false
        val got = async(start = CoroutineStart.UNDISPATCHED) { h.next(1000, "late", { begun = true }) { it.number == 3 } }; assertTrue(begun)
        assertFalse("does not fit", h.offer(Frame(2))); val right = Frame(3); assertTrue(h.offer(right)); assertFalse("only one is wanted", h.offer(Frame(3))); assertTrue(got.await() === right); assertEquals(0, right.closed.get())
    }
    @Test fun lostPatienceIsSaid() = runBlocking {
        val h = Handover<Frame> { it() }; val said = runCatching { h.next(30, "No picture came") { true } }.exceptionOrNull(); assertTrue("$said", said is IllegalStateException && said.message == "No picture came"); assertFalse(h.offer(Frame(1)))
    }
    /** The frame is there, but the one who wanted it is stopped before it gets hold of it. */
    @Test fun frameNobodyFetchesIsClosed() = runBlocking {
        val h = Handover<Frame> { it() }; var reached = false; val job = launch(start = CoroutineStart.UNDISPATCHED) { h.next(1000, "late") { true }.close(); reached = true }
        val f = Frame(1); assertTrue(h.offer(f)); job.cancel(); job.join(); assertFalse(reached); assertEquals(1, f.closed.get())
    }
    @Test fun closingTheCameraEndsTheWaiting() = runBlocking {
        val h = Handover<Frame> { it() }; var end: Throwable? = null; val job = launch(start = CoroutineStart.UNDISPATCHED) { try { h.next(5000, "late") { true } } catch (e: Throwable) { end = e } }; h.drop(); job.join(); assertTrue("$end", end is CancellationException); assertFalse(h.offer(Frame(1)))
    }
    /** Thousands of frames, people who come and go at random: every frame is closed exactly once. */
    @Test fun everyFrameIsGivenBackOnce() { val camera = Executors.newSingleThreadExecutor()
        try { runBlocking { val h = Handover<Frame> { camera.execute(it) }; val all = ArrayList<Frame>(); var on = true; val dice = java.util.Random(7); val fetched = AtomicInteger(0)
            val source = launch(Dispatchers.Default) { var n = 0; while (on) { val f = Frame(n++); all += f; camera.execute { if (!h.offer(f)) f.close() }; if (n % 50 == 0) delay(1) else yield() } }
            repeat(1500) { i -> val job = launch(Dispatchers.Default) { runCatching { h.next(if (i % 3 == 0) 1 else 1000, "late") { it.number % 2 == 0 } }.onSuccess { fetched.incrementAndGet(); it.close() } }; if (i % 3 == 1) { if (dice.nextBoolean()) yield(); job.cancel() }; job.join() }
            on = false; source.join(); camera.submit {}.get(); assertTrue("${fetched.get()} of 1500", fetched.get() > 400); val wrong = all.filter { it.closed.get() != 1 }; assertEquals("of ${all.size} frames", 0, wrong.size)
        } } finally { camera.shutdown() }
    }

    @Test fun measuringIsHalfAStopDarker() { val iso = 50..3200; val time = 100_000L..100_000_000L; fun light(e: Exposure) = log2(e.time.toDouble() * e.iso)
        val lamp = Exposure(20_000_000, 400); CameraBox.darker(lamp, Controls(), iso, time).let { assertEquals("a time that fits the lamps stays", lamp.time.toDouble(), it.time.toDouble(), lamp.time * .005); assertEquals(-.5, light(it) - light(lamp), .01) }
        val sun = Exposure(500_000, 50); CameraBox.darker(sun, Controls(), iso, time).let { assertEquals(50, it.iso); assertEquals(-.5, light(it) - light(sun), .01) }
        CameraBox.darker(lamp, Controls(iso = 400), iso, time).let { assertEquals("ISO by hand stays", 400, it.iso); assertEquals(-.5, light(it) - light(lamp), .01) }
        CameraBox.darker(lamp, Controls(time = lamp.time), iso, time).let { assertEquals("time by hand stays", lamp.time, it.time); assertEquals(-.5, light(it) - light(lamp), .01) }
        assertEquals("both by hand: nothing changes", lamp, CameraBox.darker(lamp, Controls(iso = 400, time = lamp.time), iso, time))
    }
    /** The S23 Ultra's and the S22's main lens in the same light. */
    @Test fun nightPhotosGetTheFramesTheyNeed() { val s23 = 100_000_000L to 25f; val s22 = 100_000_000L to 15.4f; fun plan(iso: Int, ms: Double, lift: Float = 0f, c: Controls = Controls(), choice: Int = 0, on: Pair<Long, Float> = s23, top: Int = 3200) = CameraBox.plan(Exposure((ms * 1e6).toLong(), iso), lift, c, choice, on.first, 50..top, on.second)
        plan(50, 1.0).let { assertEquals("daylight: one frame", 1, it.frames); assertEquals(1_000_000L, it.one.time); assertEquals(0f, it.darker) }
        val room = plan(1544, 33.3); assertEquals("a room in the evening", 12, room.frames); assertTrue("hardly longer than the viewfinder's: ${room.one.time / 1e6} ms", room.one.time in 33_000_000L..40_000_000L); assertEquals("as bright as before", 1544 * 33.3, room.one.iso * room.one.time / 1e6, 40.0); assertEquals(0f, room.darker, .02f)
        val lamp = plan(500, 33.3); assertTrue("less light missing, fewer frames: ${lamp.frames}", lamp.frames in 4..7); assertEquals("and none shorter than needed", 30.0, lamp.one.time / 1e6, .1); assertEquals("a slow viewfinder changes nothing", lamp.frames, plan(166, 100.0).frames); assertEquals(30.0, plan(166, 100.0).one.time / 1e6, .1)
        val night = plan(3200, 66.0, 1.6f); assertEquals(12, night.frames); assertEquals("as long as a hand holds still", 100_000_000L, night.one.time); assertTrue(night.one.iso in 2000..2200)
        val small = plan(1544, 33.3, on = s22, top = 640); assertTrue("${small.frames}", small.frames in 10..12); assertTrue("the S22 catches less light: ${small.one.time / 1e6} against ${room.one.time / 1e6} ms", small.one.time > room.one.time * 1.5); assertTrue("and only multiplies beyond ISO 640", small.one.iso <= 640); assertEquals("made up for in brightness", log2(1544 * 33.3e6 / (small.one.iso * small.one.time.toDouble())).toFloat(), small.darker, .02f)
        val dark = plan(3200, 66.0, on = s22, top = 640); assertEquals(640, dark.one.iso); assertEquals(log2(3200 * .066 / (640 * .1)).toFloat(), dark.darker, .01f)
        assertEquals("one frame if asked for", 1, plan(3200, 66.0, choice = 1).frames); assertEquals(16, plan(100, 5.0, choice = 16).frames); assertEquals("a long exposure stays one", 1, plan(800, 500.0, c = Controls(time = 500_000_000L, iso = 800), choice = 8).frames); assertEquals("so does 1/10 s by hand", 1, plan(1600, 66.0, c = Controls(time = 100_000_000L)).frames)
        assertEquals("one frame suffices", 1, plan(400, 33.3).frames); assertEquals("a dim lamp by hand", 1, plan(300, 2.0, c = Controls(time = 2_000_000L)).frames); plan(100, 1.0, choice = 4).let { assertEquals(4, it.frames); assertTrue("ISO never below the lowest: ${it.one}", it.one.iso >= 50); assertEquals(0f, it.darker, .02f) }
        plan(1600, 20.0, c = Controls(time = 20_000_000L, iso = 1600)).let { assertTrue(it.frames > 1); assertEquals("values set by hand stay", 1600, it.one.iso); assertEquals(20_000_000L, it.one.time) }
    }
    /** A night photo of AaronFilm was a stop lighter than ours: one frame was lifted by 3 stops at most. More frames may go further, but never get noisier than that one. */
    @Test fun moreFramesMayGetBrighter() { assertEquals(4.2f, CameraBox.deepest(1), .01f); assertEquals(5.2f, CameraBox.deepest(4), .01f); assertEquals(6f, CameraBox.deepest(12), .02f) }
    /** A lamp flashes 100 times a second, or 120 in some countries. Frames of 37 ms would each catch a different share of it, and merging would leave most of them out. */
    @Test fun everyFrameGetsWholeFlashes() { for (flash in longArrayOf(10_000_000L, 8_333_333L)) for (still in longArrayOf(33_333_333L, 60_000_000L, 100_000_000L)) for (iso in intArrayOf(450, 800, 1600, 3200)) for (lift in floatArrayOf(0f, 1f, 3f)) { val p = CameraBox.plan(Exposure(33_333_333L, iso), lift, Controls(), 0, still, 50..3200, 25f, flash)
            if (p.frames > 1) { val n = p.one.time.toDouble() / flash; assertEquals("ISO $iso, lift $lift: ${p.one.time / 1e6} ms", Math.round(n).toDouble(), n, 1e-6); assertTrue(p.one.time in 25_000_000L..still); assertEquals("as bright as before", log2(33_333_333.0 * iso / (p.one.time.toDouble() * p.one.iso)).toFloat(), p.darker, .01f) } }
        assertEquals("shorter than one flash: nothing to gain", 5_000_000L, CameraBox.flashes(5e6, 1e8, 10_000_000L)); assertEquals(40_000_000L, CameraBox.flashes(37.4e6, 1e8, 10_000_000L)); assertEquals("a long lens: rather shorter than shaken", 30_000_000L, CameraBox.flashes(33e6, 33.4e6, 10_000_000L)) }
    /** Phones offer RAW pictures of 12, 50 or even 200 MP. */
    @Test fun theLargestUsableRawIsTaken() { assertEquals(1, Lens.fitting(listOf(200_000_000, 12_000_000, 50_000_000, 3_000_000))); assertEquals(0, Lens.fitting(listOf(12_500_000))); assertEquals(1, Lens.fitting(listOf(200_000_000, 48_000_000))) }
    /** Preview pictures take a little longer than the time between two frames. The newest waits, older ones are given back, each exactly once. */
    @Test fun theNewestFrameWaits() {
        val back = ArrayList<Int>(); val n = Newest<Int> { back += it }; assertTrue(n.idle); assertTrue(n.offer(1)); assertFalse(n.offer(2)); assertFalse(n.offer(3)); assertEquals(listOf(2), back); assertEquals(3, n.next()); assertFalse(n.idle)
        assertFalse(n.offer(4)); assertEquals(4, n.next()); assertNull(n.next()); assertTrue(n.idle); assertTrue(n.offer(5)); assertFalse(n.offer(6)); n.clear(); assertEquals("the camera closes", listOf(2, 6), back); assertNull(n.next()); assertTrue(n.idle)
        var shown = 0; var free = 0; for (t in 0 until 3000 step 100) { if (n.offer(t)) free = t + 115 else if (t >= free) { shown++; free += 115; assertEquals(t, n.next()) } }; assertTrue("work of 1.15 frames keeps most of the pace: $shown of 30", shown >= 24) }
    /** Pressing the shutter shakes the phone, so the first frame is often the least sharp. Nothing may be lost, however few frames come or whenever it ends. */
    @Test fun theSharpestOfTheFirstFramesLeads() = runBlocking {
        suspend fun run(all: List<Int>, sharp: (Int) -> Float, stopAt: Int = -1): Pair<List<Int>, List<Int>> { val q = Channel<Int>(20); all.forEach { q.send(it) }; q.close(); val used = ArrayList<Int>(); val dropped = ArrayList<Int>()
            runCatching { assertEquals(all.size, CameraBox.sharpestFirst(q, 3, sharp, { dropped += it }) { if (it == stopAt) { dropped += it; throw IllegalStateException() }; used += it }) }; return used to dropped }
        assertEquals(listOf(3, 1, 2, 4, 5) to emptyList<Int>(), run((1..5).toList(), { if (it == 3) 9f else it.toFloat() })); assertEquals("a sharper one later comes too late", listOf(1, 2, 3, 4), run((1..4).toList(), { if (it == 4) 99f else -it.toFloat() }).first)
        assertEquals(listOf(2, 1), run(listOf(1, 2), { it.toFloat() }).first); assertEquals(listOf(7), run(listOf(7), { 1f }).first); assertEquals(emptyList<Int>(), run(emptyList(), { 1f }).first)
        val (used, dropped) = run((1..3).toList(), { -it.toFloat() }, stopAt = 2); assertEquals(listOf(1), used); assertEquals("what was waiting is given back", listOf(2, 3), dropped) }
    /** In the dark the S23 Ultra stated ISO 31364 for frames of ISO 6475. A night photo of 1/10 s at ISO 3200 then was 0.7 stops brighter than the viewfinder's frame, but passed for 1.6 darker. */
    @Test fun brightnessIsMeasuredNotBelieved() { assertEquals(6400, Lens.real(31364, 3200, 3200, false)); assertEquals(2500, Lens.real(2500, 3200, 3200, false)); assertEquals("its tele lenses end at 400", 400, Lens.real(3200, 3200, 400, false)); assertEquals(200, Lens.real(200, 3200, 400, false)); assertEquals("the S22 is honest", 3200, Lens.real(3200, 3200, 640, true))
        val p = CameraBox.plan(Exposure(29_994_234L, Lens.real(31364, 3200, 3200, false)), 3f, Controls(), 0, 100_000_000L, 50..3200, 24.9f); assertEquals(12, p.frames); assertEquals(1920.0, p.one.iso.toDouble(), 5.0); assertEquals("as bright as the viewfinder", 0f, p.darker, .01f)
        assertEquals("measured on that phone", -.75f, CameraBox.compare(10.27f, 17.25f, 1.6f), .01f); assertEquals("nothing to measure in pitch darkness", 1.6f, CameraBox.compare(.6f, 1.1f, 1.6f), 0f); assertEquals(4f, CameraBox.compare(100f, 2.5f, 0f), 0f) }
    @Test fun finerStepsFitIntoTheFile() { assertEquals("10 bits, the S23 Ultra", 16, CameraBox.finest(1023f)); assertEquals("12 bits", 16, CameraBox.finest(4095f)); assertEquals("12 bits without values below black", 15, CameraBox.finest(4095f + 64)); assertEquals(4, CameraBox.finest(16383f)); assertEquals(1, CameraBox.finest(65535f)) }
    /** Switching lenses closes the camera and takes back its pictures. One that arrived late once ended the app on the S22: "Image is already closed". */
    @Test fun picturesOfAClosedCameraAreDropped() {
        class Pic(val t: Long) : AutoCloseable { var shut = 0; var gone = false; override fun close() { shut++ } }
        val got = ArrayList<Pair<Long, String>>(); val p = Pairing<Pic, String>({ if (it.gone) null else it.t }) { i, r -> got += i.t to r; i.close() }
        val late = Pic(1); p.picture(late); late.gone = true; val next = Pic(2); p.picture(next); p.record(2, "b"); assertEquals(listOf(2L to "b"), got); assertEquals("given back", 1, late.shut); assertEquals(1, next.shut)
        p.record(3, "c"); p.picture(Pic(3)); assertEquals("the record came first", 3L to "c", got.last())
        val all = (10L..20L).map { Pic(it) }; all.forEach { p.picture(it) }; assertEquals("without records only the newest four wait", 7, all.count { it.shut == 1 }); p.clear(); assertTrue(all.all { it.shut == 1 }); p.record(20, "x"); p.picture(Pic(21)); p.record(21, "y"); assertEquals(21L to "y", got.last())
    }
    @Test fun viewfinderStaysSmooth() { fun of(vararg r: IntRange) = Lens.pace(r.toList())
        assertEquals(15..30, of(15..15, 24..24, 10..30, 15..30, 30..30, 60..60)); assertEquals("better slow than dark", 10..30, of(30..30, 10..30, 7..30)); assertEquals(30..30, of(30..30, 60..60)); assertEquals(null, of(5..10, 60..60)) }
    @Test fun longLensesGetShorterTimes() { assertEquals(103, Lens.steady(23.2f, true) / 1_000_000); assertEquals(34, Lens.steady(70f, true) / 1_000_000); assertEquals(85, Lens.steady(14f, false) / 1_000_000) }
    @Test fun hintsFitTheSituation() { assertEquals("Turn the filter slowly", CameraBox.hint(0f, 1, 500)); assertTrue(CameraBox.hint(0f, 1, 3000).startsWith("Nothing changes")); assertTrue(CameraBox.hint(0f, 9, 8000).startsWith("No effect")); assertEquals("Turn the filter slowly", CameraBox.hint(.4f, 9, 8000)); assertEquals("Almost there", CameraBox.hint(.8f, 12, 9000)) }
}
