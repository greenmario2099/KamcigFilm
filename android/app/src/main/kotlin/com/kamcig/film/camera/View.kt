package com.kamcig.film.camera

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.kamcig.film.Format
import kotlin.math.max
import kotlin.math.min

/**
 * How the sensor maps to the screen: a part of it ([part]: x, y, w, h), turned clockwise by [turn] degrees, mirrored for the front lens, fitted into [room].
 * Points on the sensor run from 0 to 1 in both directions of the whole sensor.
 */
class View(private val whole: Size, private val part: IntArray, private val turn: Int, private val mirror: Boolean, private val room: Size) {
    private val upright = turn % 180 == 0; val width = (if (upright) part[2] else part[3]).toFloat(); val height = (if (upright) part[3] else part[2]).toFloat(); val fit = min(room.width / width, room.height / height)
    val left get() = (room.width - width * fit) / 2; val top get() = (room.height - height * fit) / 2

    fun sensor(o: Offset): Offset {
        var u = ((o.x - left) / (width * fit)).coerceIn(0f, 1f); val v = ((o.y - top) / (height * fit)).coerceIn(0f, 1f); if (mirror) u = 1 - u
        val a = when (turn) { 90 -> Offset(v, 1 - u); 180 -> Offset(1 - u, 1 - v); 270 -> Offset(1 - v, u); else -> Offset(u, v) }; return Offset((part[0] + a.x * part[2]) / whole.width, (part[1] + a.y * part[3]) / whole.height)
    }
    fun screen(q: Offset): Offset {
        val x = (q.x * whole.width - part[0]) / part[2]; val y = (q.y * whole.height - part[1]) / part[3]; var u = when (turn) { 90 -> 1 - y; 180 -> 1 - x; 270 -> y; else -> x }; val v = when (turn) { 90 -> x; 180 -> 1 - y; 270 -> 1 - x; else -> y }
        if (mirror) u = 1 - u; return Offset(left + u * width * fit, top + v * height * fit)
    }

    companion object {
        /** The part of a [w] x [h] sensor a format uses, or real pixels around [loupe]. Same rule as studio_aspect in engine/host/studio.h. */
        fun window(w: Int, h: Int, f: Format, loupe: Offset?): IntArray {
            val even = 1.inv()
            if (loupe != null) { val a = min(1344, w and 15.inv()); val b = min(1008, h and 15.inv()); return intArrayOf((w * loupe.x - a / 2).toInt().coerceIn(0, w - a) and even, (h * loupe.y - b / 2).toInt().coerceIn(0, h - b) and even, a, b) }
            var long = max(w, h).toDouble(); var short = min(w, h).toDouble(); if (f.ratio > 0) { if (long / short > f.ratio) long = short * f.ratio else short = long / f.ratio }
            val x = long.toInt() and 15.inv(); val y = short.toInt() and 15.inv(); val a = if (w > h) x else y; val b = if (w > h) y else x; return intArrayOf((w - a) / 2 and even, (h - b) / 2 and even, a, b)
        }
    }
}
