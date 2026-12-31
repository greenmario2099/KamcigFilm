package com.kamcig.film

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.kamcig.film.camera.CameraBox
import com.kamcig.film.camera.Controls
import com.kamcig.film.camera.Report
import com.kamcig.film.ui.CameraScreen
import com.kamcig.film.ui.Editor
import com.kamcig.film.ui.FilmMaker
import com.kamcig.film.ui.Ink
import com.kamcig.film.ui.Microscope
import com.kamcig.film.ui.Photos
import com.kamcig.film.ui.SettingsScreen
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.exp

/** Draws the real screens on the PC and saves them as pictures in build/shots, to look at without a phone. */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [36], application = KamcigApp::class)
class ScreensTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val app get() = RuntimeEnvironment.getApplication() as KamcigApp
    private val pictures = File("../../results/compare/img")

    /** Stands in for the C engine: finished pictures from the comparison page. */
    private inner class Painted(name: String) : Engine(app, name) {
        fun of(file: File, name: String): Bitmap { val film = if (name.startsWith("own-")) "day250" else name; val pot = file.name.startsWith("pot"); val n = if (pot) "galaxys10" else "pixel4a"; val f = File(pictures, if (film == "plain") "${n}_plain.jpg" else "s_${n}_$film.jpg"); return BitmapFactory.decodeFile(f.path) }
        private fun info(b: Bitmap) = Info(b.width * 3, b.height * 3, 1, 5248f, 55, 1 / 120f, 1.7f, 4.4f, 1.1f, .9f, "Google Pixel 4a", "2020:11:01 12:00:00")
        override suspend fun picture(file: File, bin: Int, look: Look, reuse: Bitmap?, meter: Float?) = of(file, look.film).let { Picture(it, info(it)) }
        override suspend fun info(file: File, look: Look) = info(of(file, look.film))
        override suspend fun save(file: File, bin: Int, look: Look, quality: Int, fd: Int, meter: Float?) = 0L
        override suspend fun film(file: File, count: Int, look: (Int) -> Look, meter: Float?, each: (Long, Info, Int) -> Unit) {}
        override suspend fun tiff(file: File, look: Look, fd: Int, meter: Float?) {}
        override suspend fun probe(file: File, look: Look, x: Float, y: Float, meter: Float?) = FloatArray(64 * 64 * 3 + 2).also { a -> for (v in 0 until 64) for (u in 0 until 64) { val d = kotlin.math.hypot(u - 31f, v - 33f); a[(v * 64 + u) * 3] = if (u > 32) .75f else .3f; a[(v * 64 + u) * 3 + 1] = .45f; a[(v * 64 + u) * 3 + 2] = (.7f - d / 60).coerceIn(.05f, 1f) }; val b = of(file, look.film); a[a.size - 2] = b.width * 3 * x - 32; a[a.size - 1] = b.height * 3 * y - 32 }
        override suspend fun rest() {}
    }
    @Before fun fill() {
        app.quick = Painted("quick"); app.full = Painted("full"); app.darkroom = Darkroom(app, app.library, app.full, app.scope, app.settings); val dir = File(app.filesDir, "photos").apply { mkdirs() }; val thumbs = File(app.cacheDir, "thumbs").apply { mkdirs() }
        Films.all.dropLast(1).forEachIndexed { i, f -> val id = (if (i % 3 == 1) "pot" else "forest") + i; File(dir, "$id.dng").writeText("x")
            val p = Photo(id, "$id.dng", 1000L - i, f.look, listOf(Stage.READY, Stage.SAVED, Stage.SAVED, Stage.WAITING, Stage.DEVELOPING, Stage.FAILED)[i % 6].let { if (it == Stage.DEVELOPING) Stage.READY else it }, if (i % 6 in 1..2) listOf(Print("content://$i", if (i % 6 == 2) f.look.copy(exposure = 1f) else f.look)) else emptyList(), "no space left".takeIf { i % 6 == 5 }, "1/120 s · ISO 55 · 4.4 mm · f/1.7")
            File(dir, "$id.json").writeText(p.json()); File(pictures, "s_${if (id.startsWith("pot")) "galaxys10" else "pixel4a"}_${f.id}.jpg").copyTo(File(thumbs, "${id}_0.jpg"), true) }
        app.library.read()
    }
    private fun shot(name: String, content: @Composable () -> Unit) {
        rule.setContent { Box(Modifier.fillMaxSize().background(Ink.paper)) { content() } }; repeat(6) { rule.mainClock.advanceTimeBy(400); Thread.sleep(250); rule.waitForIdle() }; save(name)
    }
    private fun save(name: String) {
        val b = rule.onRoot().captureToImage().asAndroidBitmap(); val dir = File(System.getProperty("shots")!!).apply { mkdirs() }; File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun main() = Robolectric.buildActivity(MainActivity::class.java).get()
    private fun box(problem: String? = null) = CameraBox(app).apply { this.problem = problem; val b = (app.quick as Painted).of(File("forest"), "twilight640"); picture = Picture(b, Info(b.width * 4, b.height * 4, 1, 3200f, 125, .008f, 1.7f, 6.3f, 0f, 0f, "", ""))
        report = Report(125, 8_000_000, 5248f, -.7f, FloatArray(256) { i -> val x = i % 64; 900f * exp(-(x - 18f - 4 * (i / 64)) * (x - 18f - 4 * (i / 64)) / 160f) + 60 }, .04f, .1f, 1.2f, true, 24f) }

    @Test @Config(qualifiers = "w384dp-h823dp-xhdpi") fun photosS23() = shot("photos_s23") { Photos(app, {}, {}, {}, {}, {}, {}, {}) }
    @Test @Config(qualifiers = "w384dp-h823dp-xhdpi") fun editorS23() = shot("editor_s23") { Editor(app, "forest0", {}, { _, _ -> }, {}) }
    @Test @Config(qualifiers = "w360dp-h780dp-xhdpi") fun editorS22() = shot("editor_pot_s22") { Editor(app, "pot1", {}, { _, _ -> }, {}) }
    @Test @Config(qualifiers = "w384dp-h823dp-xhdpi") fun editorMenu() { rule.setContent { Box(Modifier.fillMaxSize().background(Ink.paper)) { Editor(app, "pot1", {}, { _, _ -> }, {}) } }; rule.mainClock.advanceTimeBy(400); Thread.sleep(300); rule.waitForIdle(); rule.onNodeWithContentDescription("More").performClick(); rule.waitForIdle(); rule.onNodeWithText("Save the original as DNG").assertExists(); save("editor_menu") }
    private fun maker(name: String, photo: String, vararg keys: String) { rule.setContent { Box(Modifier.fillMaxSize().background(Ink.paper)) { FilmMaker(app, photo, app.library[photo]!!.look.film, {}) {} } }; rule.mainClock.advanceTimeBy(400); Thread.sleep(300); rule.waitForIdle(); keys.forEach { rule.onAllNodes(hasContentDescription(it, substring = true) or hasText(it)).onFirst().performClick(); repeat(3) { rule.mainClock.advanceTimeBy(400); Thread.sleep(200); rule.waitForIdle() } }; save(name) }
    @Test @Config(qualifiers = "w384dp-h823dp-xhdpi") fun filmMaker() = maker("maker_s23", "forest0")
    @Test @Config(qualifiers = "w360dp-h780dp-xhdpi") fun filmMakerSixLayers() = maker("maker_layers_s22", "forest3", "Add a layer", "Add a layer", "Add a layer")
    @Test @Config(qualifiers = "w384dp-h823dp-xhdpi") fun filmMakerPrint() = maker("maker_print", "pot1", "Print")
    @Test @Config(qualifiers = "w384dp-h823dp-xhdpi") fun filmMakerFilm() = maker("maker_film", "pot1", "Film")
    private fun editor(name: String, vararg keys: String) { rule.setContent { Box(Modifier.fillMaxSize().background(Ink.paper)) { Editor(app, "forest0", {}, { _, _ -> }, {}) } }; rule.mainClock.advanceTimeBy(400); Thread.sleep(300); rule.waitForIdle(); keys.forEach { rule.onAllNodes(hasContentDescription(it, substring = true) or hasText(it)).onFirst().performClick(); repeat(3) { rule.mainClock.advanceTimeBy(400); Thread.sleep(200); rule.waitForIdle() } }; save(name) }
    @Test @Config(qualifiers = "w384dp-h823dp-xhdpi") fun editorFilters() = editor("editor_filters", "Filter", "CD case")
    @Test @Config(qualifiers = "w360dp-h780dp-xhdpi") fun editorBrush() = editor("editor_brush_s22", "Filter", "Polariser", "Brush ")
    @Test @Config(qualifiers = "w384dp-h823dp-xhdpi") fun microscope() = shot("micro_crystals") { Microscope(app, "forest0") {} }
    private fun scope(name: String, vararg keys: String) { rule.setContent { Box(Modifier.fillMaxSize().background(Ink.paper)) { Microscope(app, "forest0") {} } }; rule.mainClock.advanceTimeBy(400); Thread.sleep(300); rule.waitForIdle(); keys.forEach { rule.onNodeWithContentDescription(it, substring = true).performClick(); rule.mainClock.advanceTimeBy(200); Thread.sleep(100); rule.waitForIdle() }; save(name) }
    @Test @Config(qualifiers = "w384dp-h823dp-xhdpi") fun microscopeInSpace() = scope("micro_3d", "View ")
    @Test @Config(qualifiers = "w384dp-h823dp-xhdpi") fun microscopeClouds() = scope("micro_clouds", "Show ")
    @Test @Config(qualifiers = "w384dp-h823dp-xhdpi") fun microscopeNegative() = scope("micro_negative", "Show ", "Negative ")
    @Test @Config(qualifiers = "w384dp-h823dp-xhdpi") fun microscopeEdge() = scope("micro_edge", "View ", "View ", "Negative ")
    @Test @Config(qualifiers = "w384dp-h823dp-xhdpi") fun settingsS23() = shot("settings_s23") { SettingsScreen(app, {}, {}, {}) }
    @Test @Config(qualifiers = "w384dp-h823dp-xhdpi") fun cameraS23() = shot("camera_s23") { CameraScreen(app, main(), true, {}, {}, {}, {}, box()) }
    @Test @Config(qualifiers = "w360dp-h780dp-xhdpi") fun cameraS22() = shot("camera_manual_s22") { CameraScreen(app, main(), true, {}, {}, {}, {}, box().apply { set(Controls(iso = 100, time = 2_000_000_000L, focus = 2f, whiteLock = true)) }) }
    @Test @Config(qualifiers = "w384dp-h823dp-xhdpi") fun cameraFilter() { rule.setContent { Box(Modifier.fillMaxSize().background(Ink.paper)) { CameraScreen(app, main(), true, {}, {}, {}, {}, remember { box() }.apply { look = look.behind(Filter.SCREEN) }) } }; rule.mainClock.advanceTimeBy(400); rule.waitForIdle(); rule.onNodeWithContentDescription("Pro ", substring = true).performClick(); rule.waitForIdle(); rule.onNodeWithContentDescription("Filter ", substring = true).performClick(); repeat(3) { rule.mainClock.advanceTimeBy(400); Thread.sleep(100); rule.waitForIdle() }; save("camera_filter") }
    @Test @Config(qualifiers = "w360dp-h780dp-xhdpi") fun cameraPro() { rule.setContent { Box(Modifier.fillMaxSize().background(Ink.paper)) { CameraScreen(app, main(), true, {}, {}, {}, {}, remember { box() }.apply { set(Controls(lightLock = true)) }) } }; later(); rule.onNodeWithContentDescription("Timer", substring = true).assertDoesNotExist(); rule.onNodeWithContentDescription("Pro 1 on").performClick(); later(); rule.onNodeWithContentDescription("Timer Off").performClick(); later(); rule.onNodeWithContentDescription("Timer 2 s").assertExists(); save("camera_pro_s22") }
    @Test @Config(qualifiers = "w384dp-h823dp-xhdpi") fun lastPhotoOpensTheList() { var list = false; var one = false; rule.setContent { CameraScreen(app, main(), true, {}, { list = true }, { one = true }, {}, remember { box() }) }; later(); rule.onNodeWithContentDescription("Open photos").performClick(); org.junit.Assert.assertTrue(list && !one) }
    @Test @Config(qualifiers = "w384dp-h823dp-xhdpi") fun films() { app.settings.hidden += "redscale"; Cabinet.save("Neon Nights", Cabinet.recipe("angels500")!!); shot("films_s23") { com.kamcig.film.ui.FilmsScreen(app, { _, _, _ -> }, {}, {}) {} }; rule.onNodeWithText("Night 500T").performClick(); rule.onNodeWithContentDescription("Share Neon Nights").performScrollTo().performClick(); later(); rule.onNodeWithText("Copy as text").assertExists(); save("films_share"); org.junit.Assert.assertTrue("night500" in app.settings.hidden) }
    /** Opening a photo and coming back must not move the list. */
    @Test @Config(qualifiers = "w384dp-h420dp-xhdpi") fun photoListKeepsItsPlace() { var open by androidx.compose.runtime.mutableStateOf(false); lateinit var grid: androidx.compose.foundation.lazy.grid.LazyGridState
        rule.setContent { grid = androidx.compose.foundation.lazy.grid.rememberLazyGridState(); if (!open) Photos(app, { open = true }, {}, {}, {}, {}, {}, {}, grid) }; later(); rule.runOnIdle { grid.requestScrollToItem(6) }; later(); val before = grid.firstVisibleItemIndex to grid.firstVisibleItemScrollOffset; org.junit.Assert.assertTrue(before.first > 0)
        open = true; later(); open = false; later(); org.junit.Assert.assertEquals(before, grid.firstVisibleItemIndex to grid.firstVisibleItemScrollOffset) }
    /** Turning a wheel with a finger changes the film, and one undo takes it back. */
    @Test @Config(qualifiers = "w384dp-h823dp-xhdpi") fun paperWheelTurns() { rule.setContent { Box(Modifier.fillMaxSize().background(Ink.paper)) { FilmMaker(app, "pot1", "night500", {}) {} } }; later(); rule.onNodeWithContentDescription("Print").performClick(); later(); val w = rule.onNodeWithContentDescription("Soft paper"); fun now() = w.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.StateDescription]
        val first = now()
        w.performTouchInput { swipe(center, center.copy(x = center.x - 130.dp.toPx()), 900) }; later(); val second = now(); org.junit.Assert.assertNotEquals(first, second); save("maker_wheel"); rule.onNodeWithContentDescription("Undo").performClick(); later(); org.junit.Assert.assertEquals(first, now()) }
    /** Dragging a film by its handle moves it, and the camera follows. */
    @Test @Config(qualifiers = "w384dp-h823dp-xhdpi") fun filmsCanBeMoved() { rule.setContent { com.kamcig.film.ui.FilmsScreen(app, { _, _, _ -> }, {}, {}) {} }; later(); val first = Films.sorted(emptyList()).map { it.id }; rule.onNodeWithContentDescription("Move Twilight 640T").performTouchInput { swipe(center, center.copy(y = center.y + 150.dp.toPx()), 600) }; later(); org.junit.Assert.assertEquals(listOf(first[1], first[2], first[0]), app.settings.order.take(3)); org.junit.Assert.assertEquals(first[1], Films.choice(app.settings.hidden, "day50", app.settings.order).first().id); save("films_moved") }
    @Test @Config(qualifiers = "w384dp-h823dp-xhdpi") fun editorScan() { editor("editor_scan", "Night 500T", "Finish Paper"); rule.onNodeWithContentDescription("Finish Scanner").assertExists(); rule.onNodeWithContentDescription("Mood 10%").assertExists(); rule.onNodeWithText("Night 500T, scanned").assertExists() }
    @Test @Config(qualifiers = "w384dp-h823dp-xhdpi") fun filmFromTheList() { val before = app.library["forest0"]!!.look; rule.setContent { Box(Modifier.fillMaxSize().background(Ink.paper)) { FilmMaker(app, "forest0", "day50", {}) {} } }; later(); rule.onNodeWithText("Copy of Daylight 50D").assertExists(); rule.onNodeWithText("Save").performClick(); later(); org.junit.Assert.assertEquals("My Daylight 50D", Films.own.single().name); org.junit.Assert.assertEquals(before, app.library["forest0"]!!.look) }
    /** Changing a film in the list of films leaves the photo alone that it is shown on; the camera, the order and the hiding follow. */
    @Test fun changedFilmsKeepTheirPlace() { val s = app.settings; s.order = listOf("a", "old", "b"); s.film = "old"; s.hidden = setOf("old", "c"); s.renamed("old", "new"); org.junit.Assert.assertEquals(listOf("a", "new", "b"), s.order); org.junit.Assert.assertEquals("new", s.film); org.junit.Assert.assertEquals(setOf("new", "c"), s.hidden) }
    /** The exported DNG is the original, byte for byte. */
    @Test fun originalsAreCopiedWhole() { val a = File(app.cacheDir, "a.dng").apply { writeBytes(ByteArray(3_000_001) { (it * 31).toByte() }) }; val b = File(app.cacheDir, "b.dng"); android.os.ParcelFileDescriptor.open(b, android.os.ParcelFileDescriptor.parseMode("rwt")).use { Darkroom.copy(a, it) }; org.junit.Assert.assertArrayEquals(a.readBytes(), b.readBytes()) }
    /** A film for the scanner shows no papers; with paper chosen they are back, and the photo it is shown on keeps its look. */
    @Test @Config(qualifiers = "w384dp-h823dp-xhdpi") fun paperOrScannerInTheCreator() { val f = Cabinet.save("Scanned", Cabinet.recipe("day250")!!.finish(true)); val before = app.library["forest0"]!!.look; rule.setContent { Box(Modifier.fillMaxSize().background(Ink.paper)) { FilmMaker(app, "forest0", f.id, {}) {} } }; later(); rule.onNodeWithContentDescription("Print").performClick(); later(); save("maker_scanner"); rule.onNodeWithContentDescription("Soft paper").assertDoesNotExist()
        rule.onNodeWithContentDescription("Finish").performTouchInput { swipe(center, center.copy(x = center.x + 130.dp.toPx()), 900) }; later(); rule.onNodeWithContentDescription("Soft paper").assertExists(); save("maker_paper"); rule.onNodeWithText("Save").performClick(); later(); org.junit.Assert.assertFalse(Films.own.single().look.scanned); org.junit.Assert.assertEquals(before, app.library["forest0"]!!.look) }
    @Test @Config(qualifiers = "w384dp-h823dp-xhdpi") fun filmsOpenFromThePhotoList() { var films = false; rule.setContent { Photos(app, {}, {}, {}, { films = true }, {}, {}, {}) }; later(); save("photos_s23b"); rule.onNodeWithContentDescription("Films").performClick(); org.junit.Assert.assertTrue(films) }
    /** Right after a shot the photo counts as just taken, for five seconds; one that was already there never does. */
    @Test fun aShotCanBeOpenedForFiveSeconds() { var newest by androidx.compose.runtime.mutableStateOf<String?>("old"); var shot by androidx.compose.runtime.mutableStateOf(0L); var now: String? = "?"; rule.mainClock.autoAdvance = false; val tell = { change: () -> Unit -> rule.runOnUiThread { change(); androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }; rule.waitForIdle() }; rule.setContent { now = com.kamcig.film.ui.justTaken(newest, shot) }; rule.mainClock.advanceTimeBy(500); org.junit.Assert.assertNull(now)
        tell { shot = 1 }; rule.mainClock.advanceTimeBy(500); org.junit.Assert.assertNull("still being saved", now); tell { newest = "new" }; rule.mainClock.advanceTimeBy(4500); org.junit.Assert.assertEquals("new", now); tell { newest = "newer" }; rule.mainClock.advanceTimeBy(4500); org.junit.Assert.assertEquals("the next shot starts its own five seconds", "newer", now); rule.mainClock.advanceTimeBy(1000); org.junit.Assert.assertNull(now) }
    @Test @Config(qualifiers = "w384dp-h823dp-xhdpi") fun dyeColourIsShown() { rule.setContent { Box(Modifier.fillMaxSize().background(Ink.paper)) { FilmMaker(app, "forest0", "day250", {}) {} } }; later(); rule.onNodeWithContentDescription("Layer 2").performClick(); later(); rule.onNodeWithContentDescription("Dye strength").performScrollTo(); later(); save("maker_dye") }
    private fun later() = repeat(3) { rule.mainClock.advanceTimeBy(400); Thread.sleep(100); rule.waitForIdle() }
    /** The camera screen without the message that this computer has no camera. */
    private fun quiet(name: String, b: CameraBox) {
        rule.setContent { Box(Modifier.fillMaxSize().background(Ink.paper)) { CameraScreen(app, main(), true, {}, {}, {}, {}, remember { b }) } }
        later(); b.problem = null; rule.waitForIdle(); save(name)
    }
    @Test @Config(qualifiers = "w360dp-h780dp-xhdpi") fun cameraNight() = quiet("camera_night_s22", box().apply { gathering = com.kamcig.film.camera.Gathering(5, 8) })
    private fun guide(name: String) { rule.setContent { Box(Modifier.fillMaxSize().background(Ink.black)) { com.kamcig.film.ui.Guide(Modifier.align(androidx.compose.ui.Alignment.Center), {}, {}) } }; rule.waitForIdle(); rule.onNodeWithText("Start").assertExists(); save(name) }
    @Test @Config(qualifiers = "w384dp-h823dp-xhdpi") fun measuringGuide() = guide("guide_s23")
    @Test @Config(qualifiers = "w360dp-h780dp-xhdpi") fun measuringGuideSmall() = guide("guide_s22")
    @Test @Config(qualifiers = "w384dp-h823dp-xhdpi") fun cameraMeasuring() = quiet("camera_measuring", box().apply { measuring = com.kamcig.film.camera.Measuring(.62f, "Turn the filter slowly") })
    @Test @Config(qualifiers = "w360dp-h780dp-xhdpi") fun cameraNotAllowed() = shot("camera_ask_s22") { CameraScreen(app, main(), false, {}, {}, {}, {}, box()) }
}
