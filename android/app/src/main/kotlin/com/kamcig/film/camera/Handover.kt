package com.kamcig.film.camera

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Hands single frames to whoever waits for one. The camera has only a few frames, and each must be given back exactly once, even if the one who wanted it has
 * left or lost patience in the meantime. Otherwise the camera runs dry, or a frame vanishes while it is still being read.
 * [post] runs something on the camera's thread. [offer] and [drop] may only be called there.
 */
internal class Handover<S : AutoCloseable>(private val post: (() -> Unit) -> Unit) {
    private var waiting: Pair<(S) -> Boolean, CompletableDeferred<S>>? = null
    /** True if someone was waiting for this frame; then it is no longer the caller's. */
    fun offer(s: S): Boolean { val (fits, to) = waiting ?: return false; if (!fits(s)) return false; waiting = null; if (!to.complete(s)) s.close(); return true }
    /** The camera closes: nobody needs to wait any longer. */
    fun drop() { waiting?.second?.cancel(); waiting = null }
    /** Waits for the next frame that [fits], for at most [patience] milliseconds. [start] runs on the camera's thread as soon as the frame would be noticed. */
    suspend fun next(patience: Long, complaint: String, start: () -> Unit = {}, fits: (S) -> Boolean): S {
        val d = CompletableDeferred<S>(); post { waiting = fits to d; start() }
        try { return withTimeout(patience) { d.await() } }
        catch (e: CancellationException) { d.cancel(); if (!d.isCancelled) withContext(NonCancellable) { d.await() }.close(); throw if (e is TimeoutCancellationException) IllegalStateException(complaint) else e }      // the frame came at the very moment we left
        finally { post { if (waiting?.second === d) waiting = null } }
    }
}
