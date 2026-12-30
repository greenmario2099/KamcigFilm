package com.kamcig.film.camera

/**
 * One at a time, always the newest. While one is being worked on, the next one waits; if a newer one comes, that waits instead and the older one is given back with [drop].
 * Throwing away whatever comes in the meantime is simpler, but halves the pace as soon as the work takes a little longer than the time between two: on the S23 Ultra 38 ms
 * for a preview picture instead of 33 made 15 pictures per second out of 30.
 */
internal class Newest<T : Any>(private val drop: (T) -> Unit) {
    private var waiting: T? = null; private var working = false
    /** True: work on it now, then on everything [next] hands out. False: it waits its turn. */
    @Synchronized fun offer(x: T): Boolean { if (!working) { working = true; return true }; waiting?.let(drop); waiting = x; return false }
    /** The one that waited, or null: then the work is done. */
    @Synchronized fun next(): T? { val x = waiting; waiting = null; if (x == null) working = false; return x }
    @Synchronized fun clear() { waiting?.let(drop); waiting = null }
    @get:Synchronized val idle get() = !working
}
