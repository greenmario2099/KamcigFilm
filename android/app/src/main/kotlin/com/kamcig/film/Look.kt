package com.kamcig.film

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject

/** Picture formats: long side divided by short side, 0 = everything the sensor saw. */
enum class Format(val label: String, val ratio: Float) { FULL("Full", 0f), CLASSIC("3:2", 1.5f), WIDE("16:9", 16f / 9), SQUARE("1:1", 1f), PANORAMA("65:24", 65f / 24) }

/** Everything that decides how a photo looks. Kept with the photo, never baked into the original. */
data class Look(
    val film: String, val exposure: Float = 0f, val scan: Float = 0f, val kelvin: Float = 0f, val mood: Float = .25f, val grain: Float = 2.8f, val punch: Float = 1f,
    val halation: Float = 1f, val clean: Float = 1f, val auto: Boolean = true, val rebuild: Boolean = true, val format: Format = Format.FULL,
    /** Pulled film: so many stops more light, and a print that much darker. As bright as before, but with finer grain and softer highlights. */
    val pull: Int = 0,
    /** Filter in front of the lens: its angle in degrees, its [Filter.body], strength (1 = as in nature), and how far the pattern is moved, in parts of the upright picture. */
    val filter: Filter = Filter.NONE, val turn: Float = 0f, val body: Float = 1f, val amount: Float = 1f, val moveX: Float = 0f, val moveY: Float = 0f, val where: Where = Where.SKY,
    /** Which state of the painting belongs to this look, see [Brush]. 0 = nothing painted. */
    val brush: Int = 0,
    /** The negative is scanned instead of printed on paper. */
    val scanned: Boolean = false,
) {
    /** In the order `look_of` in cpp/filmjni.c reads it. */
    fun array(quality: Int = 92, seed: Int = 1, meter: Float? = null) = floatArrayOf(exposure + pull, scan - pull, kelvin, mood, grain, punch, halation, clean, if (!auto) 0f else if (meter == null) 1f else 2f, if (rebuild) 1f else 0f, quality.toFloat(), seed.toFloat(), meter ?: 0f,
        filter.ordinal.toFloat(), turn, body, amount, moveX, moveY, where.ordinal.toFloat())

    /** Another film brings its own character; what you decided about the photo itself stays. */
    fun on(film: Film): Look { val scan = if (scanned == Films[this.film].look.scanned) film.look.scanned else scanned      // every film brings paper or scanner along; only what you switched yourself goes on to the next one
        return film.look.asScan(scan).copy(exposure = exposure, scan = this.scan, clean = clean, format = format, pull = pull, filter = filter, turn = turn, body = body, amount = amount, moveX = moveX, moveY = moveY, where = where, brush = brush) }

    /** Scanner or paper. Each starts at its own punch and mood (Recipe.finish). Films that cannot be scanned stay on paper. */
    fun asScan(yes: Boolean): Look { if (yes == scanned || yes && !Cabinet.scannable(film)) return this; val r = Cabinet.recipe(film)?.finish(yes) ?: return copy(scanned = false); return copy(scanned = yes, punch = r[At.PUNCH], mood = r[At.MOOD]) }
    /** Where the settings of this look start. */
    val start get() = Films[film].look.asScan(scanned)

    /** Another filter starts at its own settings; where it works and what you painted stay. */
    fun behind(f: Filter) = if (f == filter) this else copy(filter = f, turn = 0f, body = f.body, amount = 1f, moveX = 0f, moveY = 0f)
    /** The same look for another photo: the painting stays behind. */
    val bare get() = copy(brush = 0)

    fun json(): JSONObject = JSONObject().put("film", film).put("exposure", exposure).put("scan", scan).put("kelvin", kelvin).put("mood", mood).put("grain", grain).put("punch", punch)
        .put("halation", halation).put("clean", clean).put("auto", auto).put("rebuild", rebuild).put("format", format.name).put("pull", pull)
        .put("filter", filter.name).put("turn", turn).put("body", body).put("amount", amount).put("moveX", moveX).put("moveY", moveY).put("where", where.name).put("brush", brush).put("scanned", scanned).put("made", MADE)

    companion object {
        /** Which generation of films a stored look was made for: 8 = made of physical properties. */
        const val MADE = 8
        /**
         * Looks stored before version 0.8 name films that have been rebuilt since. What was left at the film's own setting moves to its new one. [print]: the look of a finished picture; it
         * gets a name that no present look has, so that saving again never replaces a picture made with the older film.
         */
        fun of(j: JSONObject, print: Boolean = false): Look { val l = read(j); if (j.optInt("made") >= MADE || !Films.rebuilt(l.film)) return l; if (print) return l.copy(film = l.film + "@7")
            val old = when (l.film) { "twilight640" -> Look("", grain = 1f, punch = 0f, auto = false, rebuild = false); "redscale" -> Look("", grain = 1.4f, punch = 0f, auto = false, rebuild = false); else -> Look("") }; val new = Films[l.film].look
            return l.copy(grain = if (l.grain == old.grain) new.grain else l.grain, punch = if (l.punch == old.punch) new.punch else l.punch, auto = if (l.auto == old.auto) new.auto else l.auto, rebuild = if (l.rebuild == old.rebuild) new.rebuild else l.rebuild) }
        private fun read(j: JSONObject): Look {
            val base = Films[j.optString("film")].look; fun f(k: String, d: Float) = j.optDouble(k, d.toDouble()).toFloat().let { if (it.isFinite()) it else d }
            return Look(j.optString("film").takeIf { it.startsWith(Cabinet.OWN) || it.endsWith("@7") } ?: base.film, f("exposure", 0f), f("scan", 0f), f("kelvin", base.kelvin), f("mood", base.mood), f("grain", base.grain), f("punch", base.punch), f("halation", 1f), f("clean", 1f),
                j.optBoolean("auto", base.auto), j.optBoolean("rebuild", base.rebuild), Format.entries.firstOrNull { it.name == j.optString("format") } ?: Format.FULL, j.optInt("pull").coerceIn(0, 3),
                Filter.entries.firstOrNull { it.name == j.optString("filter") } ?: Filter.NONE, f("turn", 0f), f("body", 1f), f("amount", 1f), f("moveX", 0f), f("moveY", 0f), Where.entries.firstOrNull { it.name == j.optString("where") } ?: Where.SKY, j.optInt("brush"), j.optBoolean("scanned"))
        }
    }
}

/** One film. [light] is the colour temperature it is made for. */
class Film(val id: String, val name: String, val note: String, val light: Int, val look: Look)

/** All films, in the order of the picker. Their settings must equal those inside the film files; FilmsTest compares them. */
object Films {
    private fun film(id: String, name: String, light: Int, note: String, look: Look = Look(id)) = Film(id, name, note, light, look)
    private fun real(id: String, name: String, light: Int, note: String, punch: Float) = Film(id, name, note, light, Look(id, grain = 1f, punch = punch))      // grain as its maker measured it; punch: 1 = hard paper
    private val built = listOf(
        film("twilight640", "Twilight 640T", 3200, "Cyan skies, purple shadows, red glow", Look("twilight640", grain = 2.95f, punch = 0f, auto = false)),
        real("night500", "Night 500T", 3200, "Tungsten film with a warm glow around lights", 0f),
        Film("angels500", "Angels 500T", "Neon nights after Fallen Angels: green tubes, amber lamps, deep black", 4200, Look("angels500", mood = .3f, grain = 1f, punch = 0f)),
        Film("angelsmono", "Angels Mono", "Fallen Angels' spoiled scenes on hard black-and-white film", 4200, Look("angelsmono", mood = .3f, grain = 1f, punch = 0f)),
        real("cine500", "Cinema 500T", 3200, "Clean tungsten cinema film", 1f),
        real("day250", "Daylight 250D", 5500, "Cinema film for daylight", 1f),
        real("day50", "Daylight 50D", 5500, "Finest grain, made for sun", 1f),
        real("velvia100", "Velvia 100", 5500, "Slide film for landscapes: deep, glowing colour", 0f),
        real("provia100", "Provia 100F", 5500, "Slide film: clean, cool and true to life", 0f),
        real("fuji200", "Fuji C200", 5500, "Everyday Fuji green", 0f),
        real("fuji400h", "Fuji Pro 400H", 5500, "Cool and gentle, with a fourth layer", 0f),
        real("mono400", "Mono 400", 5500, "Black and white, like Tri-X", 0f),
        real("inverse500", "Inverse 500T", 3200, "Colours swapped, red turns blue", 1f),
        film("redscale", "Redscale", 5500, "Loaded back to front, black to red to yellow", Look("redscale", grain = 4.3f, punch = 0f, auto = false)),
    )
    /** Set aside on 30 December 2026, because they look too much alike. Photos taken with them still find them here. */
    private val resting = listOf(film("portra160", "Portra 160", 5500, "Soft portraits"), film("portra400", "Portra 400", 5500, "All-round portrait film"), film("portra800", "Portra 800", 5500, "Portraits in low light"), film("gold200", "Gold 200", 5500, "Warm holiday colour"), film("ektar100", "Ektar 100", 5500, "Strong, clean colour"))
    private val plain = film("plain", "No film", 5500, "The photo as the sensor saw it", Look("plain", mood = 0f, grain = 0f, punch = 0f))
    private val byId = (built + resting + plain).associateBy { it.id }; private val versions = java.util.concurrent.ConcurrentHashMap<String, Film>()
    /** The films you made that are on the shelf. */
    var own by mutableStateOf<List<Film>>(emptyList()); private set
    /** Everything to choose from, "No film" last. */
    val all: List<Film> get() = built + own + plain
    val stored get() = built + resting + plain
    /** Every film there is except "No film", in your order; those you never moved follow in the app's own. */
    fun sorted(order: List<String>): List<Film> { val at = order.withIndex().associate { it.value to it.index }; return (built + own + resting).sortedBy { at[it.id] ?: Int.MAX_VALUE } }
    val standard: List<Film> get() = built
    val aside: List<Film> get() = resting
    /** What the pickers show: every film you have not hidden, and [now], the one in use, so that a photo never loses sight of its own film. "No film" always comes last. */
    fun choice(hidden: Set<String>, now: String, order: List<String> = emptyList()): List<Film> { val used = get(now).id; return sorted(order).filter { it.id !in hidden || it.id == used } + plain }
    /** Is this one of the films that were rebuilt from physical properties in version 0.8? */
    fun rebuilt(id: String) = built.any { it.id == id }
    /** [shelf]: your films to choose from. [known]: states that photos may name. */
    fun mine(shelf: List<Film>, known: Collection<Film>) { known.forEach { versions[it.id] = it }; own = shelf }
    operator fun get(id: String) = byId[id.substringBefore('@')] ?: versions[id] ?: built.first()
}
