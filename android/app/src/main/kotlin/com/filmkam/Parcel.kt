package com.filmkam

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * A film on its way to another phone, as text: a line to read, then the recipe, packed. The same text is what a shared file contains, so both arrive through one door.
 * What comes in was made by somebody else: its length is limited, every part must exist here, and every number is brought into the range the engine is made for.
 */
object Parcel {
    private const val MARK = "FILMKAM1:"; private const val OLD = "KAMCIG1:" /* until 0.11.1 */; private const val MOST = 60_000
    fun wrap(name: String, r: Recipe, p: Parts): String {
        val d = Deflater(9); d.setInput(r.json(p).put("name", name).toString().toByteArray()); d.finish(); val out = ByteArrayOutputStream(); val b = ByteArray(4096); while (!d.finished()) out.write(b, 0, d.deflate(b)); d.end()
        return "$name, a film for FilmKam. Copy all of this, then choose Paste under Films.\n$MARK${Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray())}."
    }
    fun holds(text: String) = MARK in text || OLD in text
    /** Name and recipe. Throws with words for the user if this is no film, or one that cannot be made here. */
    fun open(sent: String, p: Parts): Pair<String, Recipe> {
        val text = sent.replace(OLD, MARK); val from = text.indexOf(MARK); require(from >= 0) { "There is no film in this text" }; val end = text.indexOf('.', from); require(end > 0) { "The end of this film is missing. Copy all of it" }; require(end - from < MOST) { "This is too long to be a film" }
        val j = try {
            val i = Inflater(); i.setInput(Base64.getUrlDecoder().decode(text.substring(from + MARK.length, end).filterNot { it.isWhitespace() })); val b = ByteArray(MOST); var n = 0; while (!i.finished() && n < MOST) { val k = i.inflate(b, n, MOST - n); if (k == 0) break; n += k }; val whole = i.finished(); i.end(); require(whole); JSONObject(String(b, 0, n))
        } catch (_: Exception) { throw IllegalArgumentException("This film is damaged. Copy or send it again") }
        val r = Recipe.of(j, p) ?: throw IllegalArgumentException("This film needs a newer version of the app")
        return j.optString("name").filterNot { it.isISOControl() }.trim().take(30).ifEmpty { "Shared film" } to safe(r)
    }
    private val WHOLE = mapOf(At.LIGHT to 1000f..20000f, At.MID0 to .01f..0.8f, At.MID1 to .01f..0.8f, At.BASE_UM to 10f..1000f, At.PLATE to 0f..1f, At.WIDTH to 4f..200f, At.LAMP_SET to 0f..2f, At.LAMP to -10f..10f, At.LAMP + 1 to -10f..10f, At.LAMP + 2 to -10f..10f,
        At.TURNED to 0f..1f, At.ABSORB to 0f..4f, At.YELLOW to 0f..4f, At.BLUE to 0f..4f, At.GRAIN to 0f..10f, At.PUNCH to 0f..2f, At.AUTO to 0f..1f, At.REBUILD to 0f..1f, 22 to 0f..10f, 23 to 0f..10f, At.PLAIN to 0f..3f, At.MOOD to 0f..1f, At.LAMP_MID to 0f..0.8f, At.PRINTED to 0f..0f, At.PRINTED_MID to 0f..0f, At.SCANNER to 0f..1f, At.PAPER_PUNCH to 0f..2f, At.PAPER_MOOD to 0f..1f,
        At.SCAN_MID to 0f..0.8f, At.SCAN_FILTER to -3f..3f, At.SCAN_FILTER + 1 to -3f..3f, At.SCAN_FILTER + 2 to -3f..3f, At.SCAN_TOP to 0f..5f, At.SCAN_BLACK to 0f..1f, At.SCAN_WIDE to 0f..1f, At.SCAN_NEUTRAL to 0f..1f)
    private val LAYER = mapOf(At.PEAK to 0f..800f, At.WIDE to 5f..10000f, At.SHIFT to -300f..300f, At.SPEED to -12f..12f, At.CONTRAST to .1f..10f, At.DENSITY to 0f..6f, At.DYE_PEAK to 0f..800f, At.DYE_WIDE to 5f..10000f, At.DYE_SHIFT to -300f..300f, At.DYE_AMOUNT to 0f..6f,
        At.CRYSTAL to .05f..50f, At.CRYSTAL0 to .05f..50f, At.COVERAGE to .05f..20f, At.SPREAD to 0f..5f, At.CLOUD to .1f..60f, At.CORE to .05f..60f, At.TAIL to .1f..200f, At.TAIL_SHARE to 0f..1f, At.HALATION to 0f..3f)
    fun safe(r: Recipe): Recipe { val v = r.numbers(); fun hold(i: Int, to: ClosedFloatingPointRange<Float>) { v[i] = v[i].coerceIn(to) }
        WHOLE.forEach { (i, to) -> hold(i, to) }; for (k in 0 until r.layers) LAYER.forEach { (i, to) -> hold(At.HEAD + k * At.LAYER + i, to) }; for (i in At.COUPLE until At.SCAN) hold(i, -3f..3f); return Recipe(v) }
}
