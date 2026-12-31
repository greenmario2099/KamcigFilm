package com.kamcig.film

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.log2
import kotlin.math.pow

/** Places in the list of numbers that makes up a film, as in engine/host/maker.h. */
object At {
    const val LAYERS = 0; const val PAPER0 = 1; const val PAPER1 = 2; const val LIGHT = 3; const val MID0 = 4; const val MID1 = 5; const val BASE_UM = 6; const val PLATE = 7; const val WIDTH = 8; const val LAMP_SET = 9; const val LAMP = 10
    const val TURNED = 13; const val ABSORB = 14; const val YELLOW = 15; const val BLUE = 16; const val BASE = 17; const val GRAIN = 18; const val PUNCH = 19; const val AUTO = 20; const val REBUILD = 21; const val PLAIN = 24; const val MOOD = 25; const val LAMP_MID = 26; const val PRINTED = 27; const val PRINTED_MID = 28; const val SCANNER = 29; const val PAPER_PUNCH = 30; const val PAPER_MOOD = 31; const val HEAD = 32
    const val SENS = 0; const val PEAK = 1; const val WIDE = 2; const val SHIFT = 3; const val CURVE = 4; const val SPEED = 5; const val CONTRAST = 6; const val DENSITY = 7; const val DYE = 8; const val DYE_PEAK = 9; const val DYE_WIDE = 10; const val DYE_SHIFT = 11; const val DYE_AMOUNT = 12
    const val GRAINS = 13; const val CRYSTAL = 14; const val CRYSTAL0 = 15; const val COVERAGE = 16; const val SPREAD = 17; const val CLOUD = 18; const val CORE = 19; const val TAIL = 20; const val TAIL_SHARE = 21; const val HALATION = 22; const val LAYER = 32
    const val MOST = 6; const val COUPLE = HEAD + MOST * LAYER; const val SCAN = COUPLE + MOST * MOST
    /** The scanner's own settings; 0 = as usual. Added in 0.11.1, so shorter lists are films from before. */
    const val SCAN_MID = SCAN; const val SCAN_FILTER = SCAN + 1; const val SCAN_TOP = SCAN + 4; const val SCAN_BLACK = SCAN + 5; const val SCAN_WIDE = SCAN + 6; const val SCAN_NEUTRAL = SCAN + 7; const val SIZE = SCAN + 8
}

/** Everything films are made of, as the engine's library.bin lists it: names only, the measured curves stay with the engine. */
class Parts(val sens: List<String>, val dye: List<String>, val base: List<String>, val curve: List<String>, val grain: List<String>, val paper: List<String>, val films: Map<String, FloatArray>, /** What each dye swallows, 380 to 740 nm and beyond in steps of 5, as density. */ val dyes: List<FloatArray> = emptyList()) {
    companion object {
        /** Bytes of one entry of each kind; the last is a film: id 24, name 40, note 72, then its numbers. */
        private val BYTES = intArrayOf(32 + 81 * 4, 32 + 81 * 4, 32 + 81 * 4, 32 + 1024 * 4, 36 + 96 * 8, 32 + 12 + 128 * 4 + 128 * 12 + 81 * 4 + 2 * 81 * 12, 136 + At.SIZE * 4)
        fun of(bytes: ByteArray): Parts {
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN); require(String(bytes, 0, 4) == "LIB1") { "not a film library" }; val n = IntArray(7) { b.getInt(4 + 4 * it) }; var at = 36 + 2 * 81 * 12; require(at + n.indices.sumOf { n[it] * BYTES[it] } == bytes.size) { "damaged film library" }; val dyes = at + n[0] * BYTES[0]
            fun text(from: Int, most: Int): String { var l = 0; while (l < most && bytes[from + l] != 0.toByte()) l++; return String(bytes, from, l) }
            val names = List(6) { k -> List(n[k]) { text(at + it * BYTES[k], 32) }.also { at += n[k] * BYTES[k] } }
            return Parts(names[0], names[1], names[2], names[3], names[4], names[5], (0 until n[6]).associate { i -> val o = at + i * BYTES[6]; text(o, 24) to FloatArray(At.SIZE) { b.getFloat(o + 136 + 4 * it) } }, List(n[1]) { k -> FloatArray(81) { b.getFloat(dyes + k * BYTES[1] + 32 + 4 * it) } })
        }
    }
}

/** One film as numbers. Never changed in place: every change gives a new one. */
class Recipe(private val v: FloatArray) {
    init { require(v.size == At.SIZE) }
    val layers get() = v[At.LAYERS].toInt()
    operator fun get(i: Int) = v[i]
    fun of(layer: Int, i: Int) = v[At.HEAD + layer * At.LAYER + i]
    /** How strongly layer [from] holds back layer [to] while the film develops. */
    fun holds(from: Int, to: Int) = v[At.COUPLE + from * At.MOST + to]
    fun numbers() = v.copyOf()
    /** Is this film meant for the scanner? Its papers stay in the recipe either way. */
    val scans get() = v[At.SCANNER] > 0
    /** Paper or scanner, chosen for the film. A scan starts without extra punch and lets less of a lamp's colour through, or warm light turns lemon yellow; films made for neon light keep theirs. Going back gives exactly what was there before. */
    fun finish(scan: Boolean): Recipe = if (scan == scans) this else change {
        if (scan) { it[At.SCANNER] = 1f; it[At.PAPER_PUNCH] = v[At.PUNCH]; it[At.PAPER_MOOD] = v[At.MOOD]; it[At.PUNCH] = 0f; if (v[At.PLAIN].toInt() and 2 == 0) it[At.MOOD] = minOf(v[At.MOOD], .1f) }
        else { it[At.PUNCH] = v[At.PAPER_PUNCH]; it[At.MOOD] = v[At.PAPER_MOOD]; it[At.SCANNER] = 0f; it[At.PAPER_PUNCH] = 0f; it[At.PAPER_MOOD] = 0f } }
    /** The same film for the scanner: it takes the place of both papers, and the engine is told which paper it was, because a coloured print passes its tint on. Black-and-white paper makes a black-and-white scan. */
    fun scanned(p: Parts): Recipe { val was = p.paper.getOrElse(v[At.PAPER0].toInt()) { "" }; val s = if (was.startsWith("ilford")) "scanner_mono" else "scanner"
        return change { it[At.PRINTED] = v[At.PAPER0] + 1; it[At.PRINTED_MID] = v[At.MID0]; it[At.PAPER0] = p.paper.indexOf(s).toFloat(); it[At.PAPER1] = p.paper.indexOf("${s}_hard").toFloat(); val mid = if (v[At.SCAN_MID] > 0) v[At.SCAN_MID] else GREY; it[At.MID0] = mid; it[At.MID1] = mid; if (v[At.SCAN_NEUTRAL] > 0) { it[At.PRINTED] = 0f; it[At.LAMP_SET] = 0f } } }
    private inline fun change(what: (FloatArray) -> Unit) = Recipe(v.copyOf().also(what))
    fun with(i: Int, x: Float) = change { it[i] = x }
    fun with(layer: Int, i: Int, x: Float) = change { it[At.HEAD + layer * At.LAYER + i] = x }
    fun holding(from: Int, to: Int, x: Float) = change { it[At.COUPLE + from * At.MOST + to] = x }
    /** One more layer that starts as a copy of [from]. Two equal layers would double the dye, so both start with half of it. */
    fun plus(from: Int): Recipe = if (layers >= At.MOST) this else change { n ->
        val k = layers; n.copyInto(n, At.HEAD + k * At.LAYER, At.HEAD + from * At.LAYER, At.HEAD + (from + 1) * At.LAYER); for (l in intArrayOf(from, k)) n[At.HEAD + l * At.LAYER + At.DYE_AMOUNT] = v[At.HEAD + from * At.LAYER + At.DYE_AMOUNT] / 2; n[At.LAYERS] = k + 1f
        for (j in 0 until k) { n[At.COUPLE + k * At.MOST + j] = v[At.COUPLE + from * At.MOST + j] / 2; n[At.COUPLE + from * At.MOST + j] = v[At.COUPLE + from * At.MOST + j] / 2; n[At.COUPLE + j * At.MOST + k] = v[At.COUPLE + j * At.MOST + from] }
        n[At.COUPLE + from * At.MOST + k] = v[At.COUPLE + from * At.MOST + from] / 2; n[At.COUPLE + k * At.MOST + k] = v[At.COUPLE + from * At.MOST + from] / 2 }
    fun minus(layer: Int): Recipe = if (layers <= 1) this else change { n ->
        val keep = (0 until layers).filter { it != layer }; n.fill(0f, At.HEAD, At.SCAN); n[At.LAYERS] = keep.size.toFloat(); keep.forEachIndexed { i, o -> v.copyInto(n, At.HEAD + i * At.LAYER, At.HEAD + o * At.LAYER, At.HEAD + (o + 1) * At.LAYER); keep.forEachIndexed { j, q -> n[At.COUPLE + i * At.MOST + j] = holds(o, q) } } }
    override fun equals(other: Any?) = other is Recipe && v.contentEquals(other.v)
    override fun hashCode() = v.contentHashCode()

    /** Stored with the names of its parts, because their numbers may change with a later version of the app. */
    fun json(p: Parts): JSONObject = JSONObject().put("numbers", JSONArray(v.map { it.toDouble() })).put("parts", JSONObject().also { o -> slots(layers).forEach { (at, list) -> o.put("$at", list(p).getOrElse(v[at].toInt()) { "" }) } })
    companion object {
        private fun slots(n: Int): List<Pair<Int, (Parts) -> List<String>>> = listOf(At.PAPER0 to Parts::paper, At.PAPER1 to Parts::paper, At.BASE to Parts::base) + (0 until n).flatMap { k -> val o = At.HEAD + k * At.LAYER; listOf(o + At.SENS to Parts::sens, o + At.CURVE to Parts::curve, o + At.DYE to Parts::dye, o + At.GRAINS to Parts::grain) }
        fun of(j: JSONObject, p: Parts): Recipe? { val a = j.optJSONArray("numbers") ?: return null; if (a.length() != At.SIZE && a.length() != At.SCAN) return null; val v = FloatArray(At.SIZE) { if (it < a.length()) a.optDouble(it).toFloat() else 0f }; if (v.any { !it.isFinite() } || v[At.LAYERS].toInt() !in 1..At.MOST) return null
            val o = j.optJSONObject("parts") ?: return null; for ((at, list) in slots(v[At.LAYERS].toInt())) { val i = list(p).indexOf(o.optString("$at")); if (i < 0) return null; v[at] = i.toFloat() }; return Recipe(v) }
        /** Nominal speed of a film whose crystals and settings were changed: how many stops its fastest layer has gained. */
        fun faster(r: Recipe) = (0 until r.layers).maxOf { r.of(it, At.SPEED) + 2 * log2(r.of(it, At.CRYSTAL) / r.of(it, At.CRYSTAL0)) }
        /** Brightness of middle grey in a scan. */
        const val GREY = .184f
        fun notch(x: Float, step: Int) = 2f.pow(step / 8f) * x
    }
}

/**
 * The films you made. Each saved state is a file of its own with a number calculated from its content, and it never changes afterwards: photos name exactly the state they were developed with.
 * Changing a film puts a new state on the shelf, deleting one only takes it off; files go when no photo and no preset needs them any more.
 */
object Cabinet {
    private lateinit var folder: File; private var engine: () -> String = { "" }; private val recipes = HashMap<String, Recipe>()
    lateinit var parts: Parts; private set
    val ready get() = ::parts.isInitialized
    private val shelf get() = File(folder, "shelf.json")

    /** [library]: bytes of library.bin. [engine]: the folder where the engine finds it. */
    @Synchronized fun open(folder: File, library: ByteArray, engine: () -> String) {
        this.folder = folder.apply { mkdirs() }; this.engine = engine; parts = Parts.of(library); recipes.clear(); val films = folder.listFiles { f: File -> f.name.startsWith(OWN) && f.extension == "json" }.orEmpty().mapNotNull { f -> runCatching { read(f) }.getOrNull() }.associateBy { it.id }
        val on = runCatching { JSONArray(shelf.readText()) }.getOrNull()?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty(); Films.mine(on.mapNotNull { films[it] }, films.values)
    }
    private fun read(f: File): Film? { val j = JSONObject(f.readText()); val r = Recipe.of(j, parts) ?: return null; val id = f.nameWithoutExtension; recipes[id] = r; return film(id, j.optString("name", "My film"), r) }
    private fun film(id: String, name: String, r: Recipe) = Film(id, name, "Made by you", r[At.LIGHT].toInt(), look(id, r))
    /** What a film brings along by itself. */
    fun look(id: String, r: Recipe) = Look(id, mood = r[At.MOOD], grain = r[At.GRAIN], punch = r[At.PUNCH], auto = r[At.AUTO] > 0, rebuild = r[At.REBUILD] > 0, scanned = r.scans && scannable(r))
    /** The recipe of any film; null for those that have none: the ones set aside, and "No film". */
    @Synchronized fun recipe(id: String): Recipe? = recipes[id] ?: if (ready) parts.films[id]?.let(::Recipe) else null
    fun number(name: String, r: Recipe): String { val all = r.numbers().let { v -> if ((At.SCAN until At.SIZE).all { v[it] == 0f }) v.copyOf(At.SCAN) else v }; val b = ByteBuffer.allocate(all.size * 4); all.forEach { b.putFloat(it) };      // films from before 0.11.1 keep their number
        return OWN + MessageDigest.getInstance("SHA-1").run { update(name.toByteArray()); digest(b.array()) }.take(8).joinToString("") { "%02x".format(it) } }

    /** A state to look at while a film is being changed. It gets a number, but no place on the shelf. */
    @Synchronized fun draft(r: Recipe): String = number("", r).also { recipes[it] = r }
    /** Puts a film on the shelf, in the place of [old] if that is one of yours. */
    @Synchronized fun save(name: String, r: Recipe, old: String? = null): Film {
        val id = number(name, r); recipes[id] = r; val f = film(id, name, r); val file = File(folder, "$id.json"); val part = File(folder, "$id.part"); part.writeText(r.json(parts).put("name", name).toString()); replace(part, file)
        val now = Films.own.toList(); val at = now.indexOfFirst { it.id == old }; Films.mine((if (at >= 0) now.toMutableList().also { it[at] = f } else now + f).distinctBy { it.id }, listOf(f)); store(); return f
    }
    @Synchronized fun remove(id: String) { Films.mine(Films.own.filter { it.id != id }, emptyList()); store() }
    private fun store() { val part = File(folder, "shelf.part"); part.writeText(JSONArray(Films.own.map { it.id }).toString()); replace(part, shelf) }
    /** Makes the engine's file for one of your films if it is not there: after an update of the app, or for a draft. */
    @Synchronized fun ensure(id: String) { if (!id.startsWith(OWN) || File(folder, "$id.film").exists()) return; make(id, recipes[id] ?: throw IllegalArgumentException("This film is not on this phone any more"), Films[id].takeIf { it.id == id }?.name ?: "Draft") }
    /** Slides are never printed, so there is nothing to scan instead. Twilight, Redscale and copies of them have curves made for one print; scanned they turn purple and lime. */
    fun scannable(id: String) = recipe(id)?.let(::scannable) ?: false
    fun scannable(r: Recipe): Boolean { val paper = parts.paper.getOrElse(r[At.PAPER0].toInt()) { "" }; return !paper.startsWith("slide") && !paper.startsWith("scanner") && r[At.TURNED] == 0f && r[At.PLAIN].toInt() and 1 == 0 }
    /** The engine's name for the film of a look, whose file is there afterwards. A scan has a file of its own, made on this phone when it is first needed. The engine takes names of up to 23 letters. */
    @Synchronized fun stock(look: Look): String {
        if (!look.scanned || !scannable(look.film)) { ensure(look.film); return look.film }
        val id = scanName(look.film); if (!File(folder, "$id.film").exists()) make(id, recipe(look.film)!!.scanned(parts), Films[look.film].name); return id
    }
    internal fun scanName(id: String) = "${OWN}s${id.removePrefix(OWN)}"
    private fun make(id: String, r: Recipe, name: String) { val f = File(folder, "$id.film")
        require(Native.makeFilm(engine() + "/library.bin", r.numbers(), name, f.path)) { "No film can be made of these numbers" } }
    /** Throws away what nobody needs: engine files of drafts, and states that are neither on the shelf nor in [used]. */
    @Synchronized fun tidy(used: Set<String>) { val keep = used + Films.own.map { it.id }; folder.listFiles().orEmpty().forEach { f -> if (f.name.startsWith(OWN) && f.nameWithoutExtension !in keep) { f.delete(); recipes.remove(f.nameWithoutExtension) } } }
    /** A new version of the app may calculate films differently. */
    @Synchronized fun renew() { if (::folder.isInitialized) folder.listFiles { f -> f.extension == "film" }?.forEach { it.delete() } }
    const val OWN = "own-"
}
