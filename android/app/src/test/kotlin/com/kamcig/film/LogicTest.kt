package com.kamcig.film

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.kamcig.film.camera.Scales
import com.kamcig.film.camera.View
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Tests that need no phone. */
class LogicTest {
    private val stocks = File("../../engine/assets/stocks")

    /** Every film in the picker exists, and the app's idea of its settings equals what is inside the film file. */
    @Test fun filmsMatchTheirFiles() {
        assertEquals(Films.all.map { it.id }.toSet(), stocks.listFiles()!!.map { it.nameWithoutExtension }.toSet())
        for (f in Films.all) { val b = ByteBuffer.wrap(File(stocks, "${f.id}.film").readBytes()).order(ByteOrder.LITTLE_ENDIAN); assertEquals(6, b.getInt(4)); assertEquals(f.id, f.light, b.getInt(24)); assertEquals(f.name, String(b.array(), 28, 40).trimEnd('\u0000'))
            val at = 68 + 4 * (9 + 9 + 3 + 3 + 3 + 4 + 9 + 3 + 4); val v = { i: Int -> b.getFloat(at + 4 * i) }; val l = f.look
            assertEquals(f.id, listOf(l.kelvin, l.mood, l.grain, l.punch, if (l.auto) 1f else 0f, if (l.rebuild) 1f else 0f), (3..8).map(v)); assertEquals(f.id, l.film) }
    }
    @Test fun looksSurviveStorage() { val l = Look("gold200", .3f, -.5f, 4300f, .4f, 1.7f, .2f, 2f, .5f, false, true, Format.SQUARE, 2, Filter.SCREEN, 35f, 1.4f, .8f, -.2f, .1f, Where.WATER, 7); assertEquals(l, Look.of(JSONObject(l.json().toString()))); assertEquals(Films.all.first().look, Look.of(JSONObject("{\"film\":\"gone\",\"grain\":\"x\"}")).copy(film = "twilight640")) }
    @Test fun photosSurviveStorage() { val p = Photo("a", "x.dng", 5, Films["mono400"].look, Stage.FAILED, listOf(Print("content://1", Films["day50"].look)), "no space", "ISO 50", 3, 1.25f); assertEquals(p, Photo.of("a", p.json())); assertTrue(p.edited); val q = Photo("b", "y", 1, Films["day50"].look); assertEquals(q, Photo.of("b", q.json())); assertTrue(!q.edited) }
    @Test fun anotherFilmKeepsYourChoices() { val l = Films["twilight640"].look.copy(exposure = .7f, scan = .1f, format = Format.WIDE, grain = 2f, pull = 1, filter = Filter.CASE, turn = 40f, where = Where.SHINE, brush = 3).on(Films["portra400"]); assertEquals(Films["portra400"].look.copy(exposure = .7f, scan = .1f, format = Format.WIDE, pull = 1, filter = Filter.CASE, turn = 40f, where = Where.SHINE, brush = 3), l) }
    @Test fun pulledFilmGetsMoreLightAndADarkerPrint() { val a = Films["portra400"].look.copy(exposure = .5f, scan = .25f, pull = 2).array(); assertEquals(2.5f, a[0], 1e-6f); assertEquals(-1.75f, a[1], 1e-6f); assertEquals(20, a.size); assertEquals(listOf(1f, 0f), a.slice(listOf(8, 12))); val m = Films["portra400"].look.array(meter = 1.3f); assertEquals(listOf(2f, 1.3f), m.slice(listOf(8, 12))); assertEquals(0f, Films["twilight640"].look.array(meter = 1.3f)[8], 0f) }
    /** The app names filters by their place in the list, so it must be the engine's list. */
    @Test fun filtersMatchTheEngine() { val list = Regex("enum \\{ F_NONE,([^}]*)F_COUNT").find(File("../../engine/host/polar.h").readText())!!.groupValues[1].split(',').map { it.trim().removePrefix("F_") }.filter { it.isNotEmpty() }
        assertEquals(list, Filter.entries.drop(1).map { it.name }); val a = Films["day50"].look.behind(Filter.BLUE_LIME).copy(turn = 90f, where = Where.WATER).array(); assertEquals(listOf(9f, 90f, .3f, 1f, 0f, 0f, 1f), a.drop(13)); assertTrue(Filter.SLEEVE.plastic && !Filter.POLARISER.plastic && !Filter.RED_GREEN.plastic) }
    /** A clip ends where it began, and its steps are small. */
    @Test fun clipsRunInALoop() { for (f in Filter.entries.drop(1)) { val l = Films["day250"].look.behind(f).copy(turn = 20f, moveX = .1f); val a = Clip.at(l, 0f); val b = Clip.at(l, 1f); assertEquals(l, a); assertEquals(0f, (b.turn - a.turn) % 180, 1e-3f); assertEquals(a.body, b.body, 1e-4f); assertEquals(a.moveX, b.moveX, 1e-4f); assertEquals(a.moveY, b.moveY, 1e-4f)
        val s = (0..Clip.FRAMES).map { Clip.at(l, it / Clip.FRAMES.toFloat()) }; assertTrue(s.zipWithNext().all { (p, q) -> kotlin.math.abs(p.turn - q.turn) < 2 && kotlin.math.abs(p.body - q.body) < .03f && kotlin.math.abs(p.moveX - q.moveX) < .01f }); assertTrue(s.any { it != l }) } }
    @Test fun anotherFilterStartsAfresh() { val l = Films["gold200"].look.copy(where = Where.WATER, brush = 4).behind(Filter.CASE).copy(turn = 30f, body = 2f, moveX = .3f); assertEquals(l, l.behind(Filter.CASE)); val m = l.behind(Filter.RED_BLUE); assertEquals(listOf(0f, .3f, 0f), listOf(m.turn, m.body, m.moveX)); assertEquals(Where.WATER to 4, m.where to m.brush); assertEquals(0, l.bare.brush) }
    @Test fun paintingWorksAndSurvives() {
        val photo = File.createTempFile("photo", ".dng"); val mask = File(photo.path.removeSuffix(".dng") + ".mask"); try {
            val b = Brush.of(4080, 3060); assertEquals(256 to 192, b.width to b.height); assertEquals(192 to 256, Brush.of(3060, 4080).let { it.width to it.height }); fun Brush.at(x: Float, y: Float) = cells[(y * height).toInt() * width + (x * width).toInt()].toInt()
            val c = b.stroke(.2f, .5f, .8f, .5f, .05f, true); assertTrue(b.empty && !c.empty); for (x in listOf(.21f, .4f, .5f, .79f)) assertEquals(127, c.at(x, .5f)); assertEquals(0, c.at(.5f, .7f)); assertTrue(c.at(.5f, .555f) in 1..126)
            val d = c.stroke(.5f, .5f, .5f, .5f, .05f, false); assertEquals(-127, d.at(.5f, .5f)); assertEquals(127, d.at(.3f, .5f)); d.stroke(0f, 0f, 1f, 1f, .1f, true).stroke(-1f, 2f, 3f, -2f, .02f, false)
            Brush.keep(photo, 5, d); Brush.store(photo, 5); Brush.close(photo); assertTrue(Brush.find(photo, 5)!!.cells.contentEquals(d.cells)); assertEquals(null, Brush.find(photo, 4)); assertEquals(null, Brush.find(photo, 0)); mask.writeBytes(ByteArray(30) { 7 }); assertEquals(null, Brush.find(photo, 5))
        } finally { photo.delete(); mask.delete() } }
    /** Phones with an older graphics driver need every shader in an older form, and three of them with small blocks. The self-check needs its answers. */
    @Test fun everyShaderExistsForEveryDriver() { val a = File("../../engine/assets"); val new = File(a, "spv").list()!!.toSet(); assertEquals(new, File(a, "spv11").list()!!.toSet()); assertTrue(new.containsAll(listOf("green16.spv", "redblue16.spv", "print16.spv", "repair.spv".takeIf { it in new } ?: "raw.spv", "filter.spv")))
        for (d in listOf("spv" to 0x00010500, "spv11" to 0x00010300)) for (f in File(a, d.first).listFiles()!!) { val b = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN); assertEquals(f.name, 0x07230203, b.getInt(0)); assertEquals(f.path, d.second, b.getInt(4)) }; assertEquals(3L * 24 * 18 * 3, File(a, "check.bin").length()) }
    /** Up to 0.6.1 saving a photo with a second film replaced the picture made with the first. */
    @Test fun everyLookGetsItsOwnPicture() {
        val a = Films["portra400"].look; val b = Films["mono400"].look; var p = Photo("20261230_175712", "Film", 1L, a); assertNull("nothing to replace at first", p.replaced()); assertFalse(p.edited); assertNull(p.saved)
        p = p.printed("content://1", a); assertEquals("content://1", p.saved); assertFalse(p.edited); assertEquals("the same look again renews its picture", "content://1", p.replaced()?.uri)
        p = p.copy(look = b); assertTrue(p.edited); assertNull("another film never replaces the picture before", p.replaced()); assertEquals("only when asked to", "content://1", p.replaced(over = true)?.uri)
        p = p.printed("content://2", b); assertEquals(listOf("content://1", "content://2"), p.prints.map { it.uri }); assertEquals("content://2", p.saved)
        p = p.copy(look = b.copy(exposure = .5f)); assertNull("nor does a small change", p.replaced()); p = p.copy(look = a); assertEquals("back at the first look, its picture is the one to share", "content://1", p.saved); assertFalse(p.edited)
        val again = Photo.of(p.id, p.json()); assertEquals(p, again); assertEquals(2, again.prints.size)
        p = p.copy(look = b.copy(exposure = 1f)).printed("content://2", b.copy(exposure = 1f)); assertEquals("replaced on request", listOf("content://1", "content://2"), p.prints.map { it.uri }); assertEquals(1f, p.prints.last().look.exposure)
        assertEquals("Film_20261230_175712_Portra400.jpg", Darkroom.fileName(p.copy(look = a), ".jpg")); assertEquals("Film_20261230_175712_Mono400_HDR.tif", Darkroom.fileName(p, "_HDR.tif"))
    }
    /** Entries written by 0.6.1 and before know one picture. */
    @Test fun olderEntriesKeepTheirPicture() {
        val a = Films["gold200"].look; val old = org.json.JSONObject().put("name", "Film").put("taken", 5L).put("look", a.copy(exposure = 1f).json()).put("stage", "SAVED").put("saved", "content://9").put("savedLook", a.json()).toString()
        val p = Photo.of("x", old); assertEquals(listOf(Print("content://9", a)), p.prints); assertTrue(p.edited); assertNull("the old picture stays", p.replaced()); assertEquals("content://9", p.saved)
    }
    @Test fun theGraphicsCheckIsExplained() {
        assertEquals("Graphics check passed (way 32).", Report.explain("32 right 32:0.00")); assertEquals("Graphics check passed (way 132).", Report.explain("132 right 32:159.44 16:159.44 132:0.07")); assertEquals(Engine.TROUBLE, Report.explain("132 wrong 32:9.00")); assertTrue(Report.explain(null).contains("first picture"))
    }
    @Test fun albumNamesAreSafe() { assertEquals("a b", Darkroom.album(" a/b. ")); assertEquals("Kamcig Film", Darkroom.album(" / ")); assertEquals("Fjäll 2026", Darkroom.album("Fjäll 2026")) }

    @Test fun scales() {
        val iso = Scales.iso(50..3200); assertEquals(listOf(50, 64, 80, 100, 125), iso.take(5)); assertEquals(3200, iso.last()); assertEquals(iso.sorted().distinct(), iso); assertTrue(iso.zipWithNext().all { (a, b) -> b.toDouble() / a in 1.2..1.35 })
        val t = Scales.time(80_000L..51_000_000_000L); assertEquals(t.sorted().distinct(), t); assertEquals("1/12000", Darkroom.shutter(t.first() / 1e9)); assertEquals("50 s", Darkroom.shutter(t.last() / 1e9)); assertTrue(t.zipWithNext().all { (a, b) -> b.toDouble() / a in 1.1..1.7 })
        val f = Scales.focus(10f); assertEquals(10f, f.first()); assertEquals(0f, f.last()); assertEquals("10 cm", Scales.metres(10f)); assertEquals("∞", Scales.metres(0f)); assertEquals("2.0 m", Scales.metres(.5f))
        assertEquals("1/125", Darkroom.shutter(1 / 125.0)); assertEquals("0.5 s", Darkroom.shutter(.5)); assertEquals("2 s", Darkroom.shutter(2.0)); assertEquals("30 s", Darkroom.shutter(30.0))
    }

    /** A tap must reach the sensor point it was meant for, in every orientation, crop and mirror, and be drawn where the finger was. */
    @Test fun tapsLandWhereTheyShould() {
        val room = Size(1080f, 1440f); val whole = Size(4080f, 3060f)
        for (turn in listOf(0, 90, 180, 270)) for (mirror in listOf(false, true)) for (f in Format.entries) { val v = View(whole, View.window(4080, 3060, f, null), turn, mirror, room)
            for (x in listOf(.1f, .5f, .83f)) for (y in listOf(.2f, .5f, .9f)) { val o = Offset(v.left + x * v.width * v.fit, v.top + y * v.height * v.fit); val back = v.screen(v.sensor(o)); assertTrue("$turn $mirror $f", (back - o).getDistance() < .5f) }; assertTrue((v.sensor(Offset(540f, 720f)) - Offset(.5f, .5f)).getDistance() < .002f) }
        // upright phone, back lens: the sensor lies on its side, its left edge is the top of the picture
        val v = View(whole, View.window(4080, 3060, Format.FULL, null), 90, false, room); val top = v.sensor(Offset(540f, 0f)); assertTrue(top.x < .01f && kotlin.math.abs(top.y - .5f) < .01f); val right = v.sensor(Offset(1080f, 720f)); assertTrue(right.y < .01f)
    }
    @Test fun windowsFitTheEngine() { for ((w, h) in listOf(4080 to 3060, 4000 to 3000, 3648 to 2736, 4032 to 3024)) for (f in Format.entries) { val r = View.window(w, h, f, null); assertTrue(r[2] % 16 == 0 && r[3] % 16 == 0 && r[0] % 2 == 0 && r[1] % 2 == 0 && r[0] >= 0 && r[1] >= 0 && r[0] + r[2] <= w && r[1] + r[3] <= h); if (f.ratio > 0) assertEquals(f.ratio, r[2].toFloat() / r[3], .03f)
        for (o in listOf(Offset(0f, 0f), Offset(1f, 1f), Offset(.4f, .7f))) { val l = View.window(w, h, f, o); assertTrue(l[0] >= 0 && l[1] >= 0 && l[0] + l[2] <= w && l[1] + l[3] <= h && l[0] % 2 == 0) } } }
}
