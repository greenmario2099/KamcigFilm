package com.kamcig.film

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
) {
    /** In the order `look_of` in cpp/filmjni.c reads it. */
    fun array(quality: Int = 92, seed: Int = 1, meter: Float? = null) = floatArrayOf(exposure + pull, scan - pull, kelvin, mood, grain, punch, halation, clean, if (!auto) 0f else if (meter == null) 1f else 2f, if (rebuild) 1f else 0f, quality.toFloat(), seed.toFloat(), meter ?: 0f,
        filter.ordinal.toFloat(), turn, body, amount, moveX, moveY, where.ordinal.toFloat())

    /** Another film brings its own character; what you decided about the photo itself stays. */
    fun on(film: Film) = film.look.copy(exposure = exposure, scan = scan, clean = clean, format = format, pull = pull, filter = filter, turn = turn, body = body, amount = amount, moveX = moveX, moveY = moveY, where = where, brush = brush)

    /** Another filter starts at its own settings; where it works and what you painted stay. */
    fun behind(f: Filter) = if (f == filter) this else copy(filter = f, turn = 0f, body = f.body, amount = 1f, moveX = 0f, moveY = 0f)
    /** The same look for another photo: the painting stays behind. */
    val bare get() = copy(brush = 0)

    fun json(): JSONObject = JSONObject().put("film", film).put("exposure", exposure).put("scan", scan).put("kelvin", kelvin).put("mood", mood).put("grain", grain).put("punch", punch)
        .put("halation", halation).put("clean", clean).put("auto", auto).put("rebuild", rebuild).put("format", format.name).put("pull", pull)
        .put("filter", filter.name).put("turn", turn).put("body", body).put("amount", amount).put("moveX", moveX).put("moveY", moveY).put("where", where.name).put("brush", brush)

    companion object {
        fun of(j: JSONObject): Look {
            val base = Films[j.optString("film")].look; fun f(k: String, d: Float) = j.optDouble(k, d.toDouble()).toFloat().let { if (it.isFinite()) it else d }
            return Look(base.film, f("exposure", 0f), f("scan", 0f), f("kelvin", base.kelvin), f("mood", base.mood), f("grain", base.grain), f("punch", base.punch), f("halation", 1f), f("clean", 1f),
                j.optBoolean("auto", base.auto), j.optBoolean("rebuild", base.rebuild), Format.entries.firstOrNull { it.name == j.optString("format") } ?: Format.FULL, j.optInt("pull").coerceIn(0, 3),
                Filter.entries.firstOrNull { it.name == j.optString("filter") } ?: Filter.NONE, f("turn", 0f), f("body", 1f), f("amount", 1f), f("moveX", 0f), f("moveY", 0f), Where.entries.firstOrNull { it.name == j.optString("where") } ?: Where.SKY, j.optInt("brush"))
        }
    }
}

/** One film. [light] is the colour temperature it is made for. */
class Film(val id: String, val name: String, val note: String, val light: Int, val look: Look)

/** All films, in the order of the picker. Their settings must equal those inside the film files; FilmsTest compares them. */
object Films {
    private fun film(id: String, name: String, light: Int, note: String, look: Look = Look(id)) = Film(id, name, note, light, look)
    val all = listOf(
        film("twilight640", "Twilight 640T", 3200, "Cyan skies, purple shadows, red glow", Look("twilight640", grain = 1f, punch = 0f, auto = false, rebuild = false)),
        film("night500", "Night 500T", 3200, "Tungsten film with a warm glow around lights"),
        film("cine500", "Cinema 500T", 3200, "Clean tungsten cinema film"),
        film("day250", "Daylight 250D", 5500, "Cinema film for daylight"),
        film("day50", "Daylight 50D", 5500, "Finest grain, made for sun"),
        film("portra160", "Portra 160", 5500, "Soft portraits"),
        film("portra400", "Portra 400", 5500, "All-round portrait film"),
        film("portra800", "Portra 800", 5500, "Portraits in low light"),
        film("gold200", "Gold 200", 5500, "Warm holiday colour"),
        film("ektar100", "Ektar 100", 5500, "Strong, clean colour"),
        film("fuji200", "Fuji C200", 5500, "Everyday Fuji green"),
        film("fuji400h", "Fuji Pro 400H", 5500, "Cool and gentle"),
        film("mono400", "Mono 400", 5500, "Black and white"),
        film("inverse500", "Inverse 500T", 3200, "Colours swapped, red turns blue"),
        film("redscale", "Redscale", 5500, "Loaded back to front, black to red to yellow", Look("redscale", grain = 1.4f, punch = 0f, auto = false, rebuild = false)),
        film("plain", "No film", 5500, "The photo as the sensor saw it", Look("plain", mood = 0f, grain = 0f, punch = 0f)),
    )
    private val byId = all.associateBy { it.id }
    operator fun get(id: String) = byId[id] ?: all.first()
}
