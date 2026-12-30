package com.kamcig.film

/** A filter in front of the lens. Works on polarised light, which comes from blue sky, water and shiny things. Same order as in engine/host/polar.h. */
enum class Filter(val label: String, val note: String, val short: String = label) {
    NONE("No filter", "Nothing in front of the lens"),
    POLARISER("Polariser", "Darker sky, fewer reflections"),
    CASE("CD case", "Bands of colour sweep across the sky"),
    SCREEN("Screen protector", "Rings of colour in the sky", "Protector"),
    SLEEVE("Plastic sleeve", "One clear colour over the whole sky", "Sleeve"),
    RED_GREEN("Red/green", "Brown land; the sky turns red or green"),
    RED_BLUE("Red/blue", "The sky turns red or blue"),
    PINK_ORANGE("Pink/orange", "The sky turns pink or orange"),
    BLUE_YELLOW("Blue/yellow", "The sky turns blue or yellow"),
    BLUE_LIME("Blue/lime", "The sky turns blue or lime green");

    val plastic get() = this in CASE..SLEEVE
    val colours get() = this >= RED_GREEN
    /** What [Look.body] starts with: the thickness of the plastic, or how much of a two-colour filter's own tint stays in the picture. */
    val body get() = if (colours) .3f else 1f
}

/** What a filter works on. A photo does not record polarisation, so everything beyond the open sky is a guess. */
enum class Where(val label: String) { SKY("Sky"), WATER("Water too"), SHINE("Shine too") }
