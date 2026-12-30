package com.kamcig.film

import android.graphics.Bitmap
import java.nio.ByteBuffer

/** The engine's C functions, see cpp/filmjni.c. Call them only through [Engine], which keeps each engine on one thread. */
object Native {
    init { System.loadLibrary("film") }
    @JvmStatic external fun open(dir: String): Long
    @JvmStatic external fun load(h: Long, path: String, bin: Int, ratio: Float, look: FloatArray): FloatArray
    @JvmStatic external fun text(h: Long): String
    @JvmStatic external fun develop(h: Long, film: String, look: FloatArray)
    @JvmStatic external fun sky(h: Long): Float
    @JvmStatic external fun brush(h: Long, cells: ByteArray?, w: Int, n: Int)
    @JvmStatic external fun save(h: Long, film: String, look: FloatArray, fd: Int): Long
    @JvmStatic external fun tiff(h: Long, film: String, look: FloatArray, fd: Int)
    @JvmStatic external fun pixels(h: Long, bitmap: Bitmap, x: Int, y: Int)
    @JvmStatic external fun video(h: Long, y: ByteBuffer, u: ByteBuffer, v: ByteBuffer, yRow: Int, cRow: Int, cStep: Int, w: Int, n: Int)
    @JvmStatic external fun probe(h: Long, path: String, film: String, look: FloatArray, x: Float, y: Float, out: FloatArray)
    @JvmStatic external fun lens(h: Long, ints: IntArray, matrices: FloatArray, model: String, focal: Float)
    @JvmStatic external fun frame(h: Long, raw: ByteBuffer, rowBytes: Int, frame: FloatArray, shading: FloatArray?, sw: Int, sh: Int, bin: Int, window: IntArray, spot: FloatArray, film: String, look: FloatArray, bitmap: Bitmap, aids: Int, peak: Float, report: FloatArray)
    @JvmStatic external fun measureNew(ints: IntArray, levels: FloatArray): Long
    @JvmStatic external fun measureAdd(p: Long, raw: ByteBuffer, rowBytes: Int, report: FloatArray)
    @JvmStatic external fun measureSolve(p: Long, path: String): String?
    @JvmStatic external fun measurePhoto(p: Long): ByteBuffer
    @JvmStatic external fun measureFree(p: Long)
    @JvmStatic external fun nightNew(ints: IntArray, levels: FloatArray): Long
    @JvmStatic external fun nightState(p: Long, s: Float, o: Float, model: String, focal: Float, iso: Float)
    @JvmStatic external fun nightHold(p: Long, raw: ByteBuffer, rowBytes: Int): Long
    @JvmStatic external fun nightSharp(p: Long, held: Long): Float
    @JvmStatic external fun nightLight(p: Long): Float
    @JvmStatic external fun nightDrop(held: Long)
    @JvmStatic external fun nightAdd(p: Long, held: Long): Float
    @JvmStatic external fun nightFinish(p: Long, scale: Int, base: Int, report: FloatArray): ByteBuffer?
    @JvmStatic external fun nightFree(p: Long)
    @JvmStatic external fun finer(path: String, factor: Int, base: Int, s: Float, o: Float): Boolean
    @JvmStatic external fun makeFilm(library: String, recipe: FloatArray, name: String, out: String): Boolean
    @JvmStatic external fun check(h: Long): Int
    @JvmStatic external fun about(h: Long): String
    @JvmStatic external fun release(h: Long)
    @JvmStatic external fun saveCache(h: Long)
}
