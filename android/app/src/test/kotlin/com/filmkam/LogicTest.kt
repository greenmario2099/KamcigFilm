package com.filmkam

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.filmkam.camera.Scales
import com.filmkam.camera.View
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
        assertEquals(Films.stored.map { it.id }.toSet(), stocks.listFiles()!!.map { it.nameWithoutExtension }.toSet())
        for (f in Films.stored) { val b = ByteBuffer.wrap(File(stocks, "${f.id}.film").readBytes()).order(ByteOrder.LITTLE_ENDIAN); val made = Films.rebuilt(f.id); assertEquals(f.id, if (made) 7 else 6, b.getInt(4)); assertEquals(f.id, f.light, b.getInt(24)); assertEquals(f.name, String(b.array(), if (made) 32 else 28, 40).trimEnd('\u0000'))
            val at = if (made) 72 else 68 + 4 * (9 + 9 + 3 + 3 + 3 + 4 + 9 + 3 + 4); val v = { i: Int -> b.getFloat(at + 4 * i) }; val l = f.look
            assertEquals(f.id, listOf(l.kelvin, l.mood, l.grain, l.punch, if (l.auto) 1f else 0f, if (l.rebuild) 1f else 0f), (3..8).map(v)); assertEquals(f.id, l.film) }
    }
    private val library = File(stocks, "../library.bin")
    private fun cabinet(): File { val dir = kotlin.io.path.createTempDirectory("films").toFile(); Cabinet.open(dir, library.readBytes()) { "" }; return dir }
    /** Every rebuilt film has a recipe that brings the same settings along as the app's list. */
    @Test fun builtInFilmsHaveRecipes() { cabinet(); for (f in Films.stored) { val r = Cabinet.recipe(f.id); assertEquals(f.id, Films.rebuilt(f.id), r != null); if (r != null) { assertEquals(f.look, Cabinet.look(f.id, r)); assertEquals(f.light, r[At.LIGHT].toInt()) } }; assertEquals(4, Cabinet.recipe("fuji400h")!!.layers); assertEquals(1, Cabinet.recipe("mono400")!!.layers) }
    @Test fun layersComeAndGo() {
        cabinet(); val r = Cabinet.recipe("night500")!!; val more = r.plus(1); assertEquals(4, more.layers); assertEquals("both halves together form as much dye as before", r.of(1, At.DYE_AMOUNT), more.of(1, At.DYE_AMOUNT) + more.of(3, At.DYE_AMOUNT), 1e-6f)
        for (j in 0..2) if (j != 1) { assertEquals(r.holds(1, j), more.holds(1, j) + more.holds(3, j), 1e-6f); assertEquals(r.holds(j, 1), more.holds(j, 3), 0f) }
        assertEquals("taking a layer out moves the others up", r.of(2, At.SENS), r.minus(1).of(1, At.SENS), 0f); assertEquals(r.holds(2, 0), r.minus(1).holds(1, 0), 0f); assertEquals(2, r.minus(1).layers); var q = r; repeat(9) { q = q.plus(0) }; assertEquals(At.MOST, q.layers); repeat(9) { q = q.minus(0) }; assertEquals(1, q.layers)
    }
    /** Twilight, Redscale and Night 500T bring filters with fixed values. Turning the brightness notes what those were made for; other films need no note. */
    @Test fun fixedFiltersFollowTheBrightness() { cabinet(); val k = com.filmkam.ui.printKnobs.first { it.name == "Brightness" }; for ((id, noted) in listOf("twilight640" to true, "redscale" to true, "night500" to true, "cine500" to false, "angels500" to false)) { val r = Cabinet.recipe(id)!!; assertEquals(id, noted, r[At.LAMP_SET] == 1f)
        val q = k.put(k.put(r, 20), 30); assertEquals(id, if (noted) r[At.MID0] else 0f, q[At.LAMP_MID], 0f); assertTrue(q[At.MID0] != r[At.MID0]) } }
    /** Every notch of every wheel gives what it says, and a film opened in the creator stays as it is until something is turned. */
    @Test fun wheelsSayWhatTheyDo() { cabinet(); val p = Cabinet.parts
        for (f in Films.standard) { val r = Cabinet.recipe(f.id)!!
            for (x in com.filmkam.ui.filmPicks + com.filmkam.ui.printPicks(p) + (0 until r.layers).flatMap { com.filmkam.ui.layerPicks(r, it, p, r) }) { assertTrue("${f.id} ${x.name}", x.options.size == x.options.toSet().size); for (i in x.options.indices) assertEquals("${f.id} ${x.name} ${x.options[i]}", i, x.at(x.put(r, i))) }
            for (k in 0 until r.layers) { val shown = com.filmkam.ui.layerSections(r, k, p, r).flatMap { it.knobs }.map { it.name }; assertEquals("no setting may get lost between the headings", com.filmkam.ui.layerKnobs(r, k).map { it.name }, shown) } } }
    @Test fun hiddenFilmsLeaveThePickers() { cabinet(); val aside = Films.aside.map { it.id }.toSet(); fun ids(h: Set<String>, now: String) = Films.choice(h, now).map { it.id }
        assertEquals(Films.standard.map { it.id } + "plain", ids(aside, "night500")); assertTrue("night500" !in ids(aside + "night500", "day250")); assertTrue("the film in use stays", "night500" in ids(aside + "night500", "night500@7")); assertEquals(listOf("day50", "plain"), ids((Films.standard + Films.aside).map { it.id }.toSet(), "day50")); assertTrue("portra400" in ids(emptySet(), "day50"))
        val own = Cabinet.save("Mine", Cabinet.recipe("day50")!!); val order = listOf("day50", "gone", own.id, "redscale"); assertEquals(listOf("day50", own.id, "redscale", "twilight640"), Films.choice(aside, "day50", order).map { it.id }.take(4)); assertEquals("plain", Films.choice(aside, "day50", order).last().id) }
    /** What one phone sends, another opens unchanged, even when a messenger breaks lines or adds words. */
    @Test fun filmsTravelAsText() { cabinet(); val p = Cabinet.parts
        for (f in Films.standard) { val r = Cabinet.recipe(f.id)!!; assertEquals("the limits leave ${f.id} alone", r, Parcel.safe(r)); val t = Parcel.wrap("Neon ü \"1\"", r, p); assertTrue("${t.length} characters", t.length < 4000); assertEquals("Neon ü \"1\"" to r, Parcel.open("Look at this! " + t.chunked(70).joinToString("\n") + " See you.", p)) } }
    @Test fun filmsSharedUnderTheOldNameStillOpen() { cabinet(); val p = Cabinet.parts; val r = Cabinet.recipe("day50")!!; val old = Parcel.wrap("A", r, p).replace("FILMKAM1:", "KAMCIG1:"); assertTrue(Parcel.holds(old)); assertEquals("A" to r, Parcel.open(old, p)) }
    @Test fun badParcelsAreRefusedWithWords() { cabinet(); val p = Cabinet.parts; val r = Cabinet.recipe("day250")!!; val t = Parcel.wrap("A", r, p); fun why(s: String) = runCatching { Parcel.open(s, p) }.exceptionOrNull()?.message.orEmpty()
        assertTrue(why("hello."), "no film" in why("hello.")); assertTrue("end" in why(t.dropLast(20).replace(".", ""). let { "FILMKAM1:" + it.substringAfter("FILMKAM1:") })); assertTrue("damaged" in why("FILMKAM1:" + t.substringAfter("FILMKAM1:").drop(30))); assertTrue("newer" in why(Parcel.wrap("A", r, Parts(p.sens.map { "$it+" }, p.dye, p.base, p.curve, p.grain, p.paper, p.films))))
        val wild = Parcel.open(Parcel.wrap("\u0007 " + "x".repeat(90), r.with(0, At.CRYSTAL, 1e30f).with(1, At.TAIL, -5f).with(At.MID0, 0f), p), p); assertEquals(30, wild.first.length); assertEquals(50f, wild.second.of(0, At.CRYSTAL), 0f); assertEquals(.1f, wild.second.of(1, At.TAIL), 0f); assertEquals(.01f, wild.second[At.MID0], 0f) }
    @Test fun scanIsASwitchOfTheLook() { cabinet(); val p = Cabinet.parts; val c = Films["fuji200"].look.copy(exposure = 1f); val s = c.asScan(true); assertTrue(s.scanned); assertEquals(.1f, s.mood, 0f); assertEquals(1f, s.exposure, 0f); assertEquals("and back", c, s.asScan(false)); assertEquals(s, Look.of(JSONObject(s.json().toString())))
        assertEquals(setOf("twilight640", "redscale", "velvia100", "provia100"), Films.standard.map { it.id }.filterNot(Cabinet::scannable).toSet()); assertFalse(Cabinet.scannable("portra400")); assertFalse("stays on paper", Films["twilight640"].look.asScan(true).scanned); assertFalse(s.on(Films["velvia100"]).scanned); assertTrue("another film keeps the choice", s.on(Films["day250"]).scanned); assertEquals(0f, s.on(Films["day250"]).punch, 0f); assertEquals(Films["angels500"].look.mood, Films["angels500"].look.asScan(true).mood, 0f)
        val r = Cabinet.recipe("angelsmono")!!; val q = r.scanned(p); assertEquals("scanner_mono", p.paper[q[At.PAPER0].toInt()]); assertEquals("scanner_mono_hard", p.paper[q[At.PAPER1].toInt()]); assertEquals(r[At.PAPER0], q[At.PRINTED] - 1, 0f); assertEquals(r[At.MID0], q[At.PRINTED_MID], 0f)
        for (f in Films.standard.map { it.id } + Cabinet.save("x", r).id) assertTrue("the engine has room for 23 letters", Cabinet.scanName(f).length <= 23) }
    /** The papers survive a visit to the scanner, and a film made for the scanner brings it along. */
    @Test fun paperOrScannerBelongsToTheFilm() { cabinet(); val p = Cabinet.parts; for (f in Films.standard.filter { Cabinet.scannable(it.id) }) { val r = Cabinet.recipe(f.id)!!; assertEquals(f.id, r, r.finish(true).finish(false)); assertEquals(f.id, r[At.PAPER0], r.finish(true)[At.PAPER0], 0f); assertEquals(f.look.asScan(true), Cabinet.look(f.id, r.finish(true))) }
        val r = Cabinet.recipe("day250")!!; assertTrue("no scanner among the papers", com.filmkam.ui.printPicks(p, r).none { x -> x.options.any { "Scanner" in it } }); val old = r.with(At.PAPER0, p.paper.indexOf("scanner").toFloat()); val x = com.filmkam.ui.printPicks(p, old)[0]; assertEquals("a film of version 0.11 keeps its own", "Scanner", x.text(old))
        assertEquals(listOf("Finish", "Scanner", "Filters"), com.filmkam.ui.printSections(p, r.finish(true), r).map { it.title })
        val scan = com.filmkam.ui.printSections(p, r.finish(true), r).flatMap { it.knobs }.map { it.name }; val paper = com.filmkam.ui.printKnobs.map { it.name } - "Paper"; assertTrue("everything the paper has, except the paper: $scan", scan.containsAll(paper)); assertEquals(listOf("Finish", "Paper", "Enlarger"), com.filmkam.ui.printSections(p, r, r).map { it.title }); val v = Cabinet.recipe("velvia100")!!; assertEquals(listOf("Paper", "Enlarger"), com.filmkam.ui.printSections(p, v, v).map { it.title })
        val mine = Cabinet.save("Scanned", r.finish(true)); val c = Films["fuji200"].look; assertTrue(c.on(mine).scanned); assertFalse("the next film is printed again", c.on(mine).on(Films["cine500"]).scanned); assertTrue("your own switch goes on", c.asScan(true).on(Films["cine500"]).scanned); assertFalse(c.on(mine).asScan(false).on(Films["cine500"]).scanned)
        assertEquals("sharing keeps it", r.finish(true), Parcel.open(Parcel.wrap("a", r.finish(true), p), p).second) }
    /** The circle shows the dye, not the light it swallows: real dyes come out cyan, magenta and yellow, and a dye that swallows green looks magenta. */
    @Test fun dyesLookLikeDyes() { cabinet(); val p = Cabinet.parts; val r = Cabinet.recipe("day250")!!; fun c(q: Recipe, k: Int) = com.filmkam.ui.dyeColour(q, k, p).let { listOf(it.red, it.green, it.blue) }
        val (cyan, magenta, yellow) = (0..2).map { c(r, it) }
        assertTrue("$cyan", cyan[0] < cyan[1] && cyan[0] < cyan[2]); assertTrue("$magenta", magenta[1] < magenta[0] && magenta[1] < magenta[2]); assertTrue("$yellow", yellow[2] < yellow[0] && yellow[2] < yellow[1]); fun single(nm: Float, wide: Float = 80f) = c(r.with(0, At.DYE_PEAK, nm).with(0, At.DYE_WIDE, wide), 0)
        val g = single(545f); assertTrue("$g", g[1] < g[0] && g[1] < g[2]); val b = single(445f); assertTrue("$b", b[2] < b[0] && b[2] < b[1]); val grey = single(560f, 6000f); assertTrue("$grey", grey.max() - grey.min() < .03f) }
    /** The scanner's settings start as usual, reach the engine, stay when a layer goes, and films from before keep their number. */
    @Test fun scannerSettings() { cabinet(); val p = Cabinet.parts; val r = Cabinet.recipe("angels500")!!.finish(true); for (k in com.filmkam.ui.scanKnobs + com.filmkam.ui.scanFilters) { val home = k.at(r); assertEquals("${k.name} at its start changes nothing", r, k.put(r, home)); assertTrue(k.name, k.put(r, home + 3) != r); assertEquals(k.name, home + 3, k.at(k.put(r, home + 3))) }
        val b = com.filmkam.ui.scanKnobs[0]; assertEquals(b.put(r, 60)[At.SCAN_MID], b.put(r, 60).scanned(p)[At.MID0], 0f); assertTrue(r.scanned(p)[At.PRINTED] > 0); assertEquals("neutral forgets the print", 0f, com.filmkam.ui.scanBalance.put(r, 1).scanned(p)[At.PRINTED], 0f)
        val own = r.with(At.SCAN_TOP, 1.5f); assertEquals(1.5f, own.minus(1)[At.SCAN_TOP], 0f); assertEquals("kept while the film is on paper", 1.5f, own.finish(false)[At.SCAN_TOP], 0f)
        val j = JSONObject(r.json(p).toString()); j.put("numbers", org.json.JSONArray((0 until At.SCAN).map { r[it].toDouble() })); assertEquals("a film from 0.11", r, Recipe.of(j, p)); val old = java.nio.ByteBuffer.allocate(At.SCAN * 4); for (i in 0 until At.SCAN) old.putFloat(r[i]); assertEquals("own-" + java.security.MessageDigest.getInstance("SHA-1").run { update("a".toByteArray()); digest(old.array()) }.take(8).joinToString("") { "%02x".format(it) }, Cabinet.number("a", r)); assertTrue(Cabinet.number("a", own) != Cabinet.number("a", r)) }
    @Test fun everyPaperHasAName() { cabinet(); for (id in Cabinet.parts.paper) assertTrue("$id is shown as it is called in the engine", '_' !in com.filmkam.ui.paper(id)) }
    /** The switch must not touch the other setting that shares its number: how the camera's colours are read. */
    @Test fun greenTintIsASwitchOfItsOwn() {
        cabinet(); val pick = com.filmkam.ui.filmPicks.single { it.name == "Green tint" }; for ((id, kept) in listOf("angels500" to "Kept", "night500" to "Removed", "twilight640" to "Removed")) { val r = Cabinet.recipe(id)!!; assertEquals(id, kept, pick.text(r)); val q = pick.put(r, 1 - pick.at(r)); assertTrue(kept != pick.text(q)); assertEquals(r[At.PLAIN].toInt() and 1, q[At.PLAIN].toInt() and 1); assertEquals(r, pick.put(q, 1 - pick.at(q))) }
    }
    @Test fun recipesAreStoredByName() { cabinet(); val p = Cabinet.parts; val r = Cabinet.recipe("fuji400h")!!.with(2, At.CRYSTAL, 1.5f); val j = JSONObject(r.json(p).toString()); assertEquals(r, Recipe.of(j, p)); val other = Parts(p.sens.reversed(), p.dye, p.base, p.curve, p.grain, p.paper.reversed(), p.films); val moved = Recipe.of(j, other)!!
        assertEquals("a later library may number its parts differently", p.sens[r.of(0, At.SENS).toInt()], other.sens[moved.of(0, At.SENS).toInt()]); assertNull("a part that does not exist any more", Recipe.of(j, Parts(emptyList(), p.dye, p.base, p.curve, p.grain, p.paper, p.films))) }
    /** Photos keep the state of a film they were developed with, whatever happens to the film afterwards. */
    @Test fun changedFilmsLeaveOldPhotosAlone() {
        val dir = cabinet(); val r = Cabinet.recipe("day250")!!; val a = Cabinet.save("Mine", r.with(0, At.SPEED, 1f)); assertEquals(listOf(a), Films.own); assertEquals("plain", Films.all.last().id); val photo = Photo("x", "x", 1, a.look)
        val b = Cabinet.save("Mine", r.with(0, At.SPEED, 2f), a.id); assertEquals("the new state takes the place of the old one", listOf(b.id), Films.own.map { it.id }); assertTrue(a.id != b.id); assertEquals(1f, Cabinet.recipe(a.id)!!.of(0, At.SPEED), 0f); assertEquals("Mine", Films[a.id].name)
        Cabinet.tidy(setOf(photo.look.film)); Cabinet.open(dir, library.readBytes()) { "" }; assertEquals("after a restart", listOf(b.id), Films.own.map { it.id }); assertEquals(a.name to a.look, Films[a.id].let { it.name to it.look }); assertEquals(photo, Photo.of("x", photo.json())); assertEquals(a.id, Look.of(JSONObject(a.look.json().toString())).film)
        Cabinet.remove(b.id); assertTrue(Films.own.isEmpty()); Cabinet.tidy(setOf(a.id)); assertNull("nobody needs it any more", Cabinet.recipe(b.id)); assertNotNull(Cabinet.recipe(a.id)); assertTrue(File(dir, "${a.id}.json").exists()); assertFalse(File(dir, "${b.id}.json").exists())
        val d = Cabinet.draft(r.with(0, At.SPEED, 3f)); assertNotNull(Cabinet.recipe(d)); Cabinet.tidy(emptySet()); assertTrue(dir.listFiles()!!.none { it.name.startsWith("own-") })
    }
    /** Version 0.8 rebuilt ten films. Photos move to their new settings where you had not chosen others; pictures made before are never replaced. */
    @Test fun looksOfOlderVersionsMoveOn() {
        fun old(l: Look) = JSONObject(l.json().toString()).apply { remove("made") }
        val n = Look("night500", exposure = 1f); val m = Look.of(old(n)); assertEquals(Films["night500"].look.copy(exposure = 1f), m); assertEquals("your own choice stays", 1.7f, Look.of(old(n.copy(grain = 1.7f))).grain, 0f)
        assertEquals("films set aside stay as they are", Look("gold200"), Look.of(old(Look("gold200")))); val t = Look.of(old(Look("twilight640", grain = 1f, punch = 0f, auto = false, rebuild = false))); assertEquals(Films["twilight640"].look, t)
        val p = Photo.of("a", JSONObject().put("name", "a").put("taken", 1).put("stage", "SAVED").put("look", old(n)).put("prints", org.json.JSONArray().put(JSONObject().put("uri", "content://1").put("look", old(n)))).toString()); assertEquals("night500@7", p.prints.single().look.film); assertTrue(p.edited); assertNull(p.replaced()); assertEquals("Night 500T", Films[p.prints.single().look.film].name); assertEquals(p, Photo.of("a", p.json()))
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
        for (d in listOf("spv" to 0x00010500, "spv11" to 0x00010300)) for (f in File(a, d.first).listFiles()!!) { val b = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN); assertEquals(f.name, 0x07230203, b.getInt(0)); assertEquals(f.path, d.second, b.getInt(4)) }; assertEquals(4L * 24 * 18 * 3, File(a, "check.bin").length()) }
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
    @Test fun albumNamesAreSafe() { assertEquals("a b", Darkroom.album(" a/b. ")); assertEquals("FilmKam", Darkroom.album(" / ")); assertEquals("Fjäll 2026", Darkroom.album("Fjäll 2026")) }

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
