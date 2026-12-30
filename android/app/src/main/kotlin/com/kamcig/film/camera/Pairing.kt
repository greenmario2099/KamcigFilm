package com.kamcig.film.camera

/**
 * Brings each picture together with its record; they arrive in either order. A picture may already be closed when its turn comes: closing a camera takes back all of its
 * pictures, even one that arrives late. Such a one is dropped. On 29 December 2026 one ended the app, because its time could no longer be read.
 * [time] gives null for a closed picture. Everything here runs on the camera's thread.
 */
internal class Pairing<I : AutoCloseable, R>(private val time: (I) -> Long?, private val both: (I, R) -> Unit) {
    private val pictures = ArrayDeque<I>(); private val records = LinkedHashMap<Long, R>()
    fun picture(i: I) { pictures += i; match() }
    fun record(t: Long, r: R) { records[t] = r; while (records.size > 24) records.remove(records.keys.first()); match() }
    fun clear() { pictures.forEach { it.close() }; pictures.clear(); records.clear() }
    private fun match() {
        while (pictures.isNotEmpty()) { val i = pictures.first(); val t = time(i); if (t == null) { pictures.removeFirst().close(); continue }
            val r = records.remove(t); if (r == null) { if (pictures.size > 4) { pictures.removeFirst().close(); continue }; return }; pictures.removeFirst(); both(i, r) }
    }
}
