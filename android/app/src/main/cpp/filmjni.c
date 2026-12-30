// Thin layer between Kotlin (Native.kt) and the engine. Whatever can be tested on the PC lives in engine/host/studio.h instead.
#include <jni.h>
#include <android/bitmap.h>
#include <errno.h>
#include <unistd.h>
#include "studio.h"
#define FN(type, name) JNIEXPORT type JNICALL Java_com_kamcig_film_Native_##name
static void throw_(JNIEnv *e, const char *cls, const char *msg) { jclass c = (*e)->FindClass(e, cls); if (c) (*e)->ThrowNew(e, c, msg); }
// Engine code between TRY and DONE: a failure inside comes back here and becomes an exception; Kotlin then opens a fresh engine.
#define TRY(otherwise) jmp_buf j_; trap = &j_; if (setjmp(j_)) { trap = 0; throw_(e, "java/lang/IllegalStateException", trouble); return otherwise; }
#define DONE trap = 0
#define TEXT(var, js, max) char var[max] = { 0 }; { jsize l_ = (*e)->GetStringUTFLength(e, js); if (l_ < max) (*e)->GetStringUTFRegion(e, js, 0, (*e)->GetStringLength(e, js), var); }
static FilmSettings look_of(JNIEnv *e, jfloatArray a) {                     // same order as Look.array() in Look.kt
    float v[20]; (*e)->GetFloatArrayRegion(e, a, 0, 20, v);
    return (FilmSettings){ .exposure = v[0], .scan = v[1], .kelvin = v[2], .mood = v[3], .grain = v[4], .punch = v[5], .halation = v[6], .clean = v[7], .auto_exposure = (int)v[8], .meter = v[12], .rebuild = v[9] > 0, .quality = (int)v[10], .seed = (int)v[11],
        .filter = (int)v[13], .turn = v[14], .body = v[15], .amount = v[16], .move = { v[17], v[18] }, .where = (int)v[19] };
}
FN(jlong, open)(JNIEnv *e, jclass c, jstring dir) { TEXT(d, dir, 380) TRY(0) Studio *s = studio_open(d); DONE; return (jlong)(intptr_t)s; }
// Makes a film file from a recipe (Recipe.kt) and the engine's library of measured data. Needs no engine; about 50 ms.
FN(jboolean, makeFilm)(JNIEnv *e, jclass c, jstring library, jfloatArray recipe, jstring name, jstring out) {
    TEXT(l, library, 500) TEXT(n, name, 40) TEXT(o, out, 500) float r[R_SIZE]; if ((*e)->GetArrayLength(e, recipe) != R_SIZE) return 0; (*e)->GetFloatArrayRegion(e, recipe, 0, R_SIZE, r); size_t k = 0, size = 0;
    TRY(0) uint8_t *d = read_file(l, &k); DONE; Library *lib = library_of(d, k); if (!lib) return 0; uint8_t *b = maker_film(lib, r, n, &size); free(lib->file); free(lib); if (!b) return 0;
    char part[510]; snprintf(part, sizeof part, "%s.part", o); FILE *f = fopen(part, "wb"); int ok = f && fwrite(b, 1, size, f) == size; if (f && fclose(f)) ok = 0; free(b); if (ok && rename(part, o)) ok = 0; if (!ok) remove(part); return (jboolean)ok;
}
// Does this phone's graphics driver calculate correctly? 1: yes. 2: with small blocks, which the engine uses from now on. 0: no.
// What this phone's graphics chip is and how the engine uses it, for the phone report.
FN(jstring, about)(JNIEnv *e, jclass c, jlong h) { char t[1500]; studio_about((const Studio *)(intptr_t)h, t, sizeof t); for (char *p = t; *p; p++) if (*p & 128) *p = '?'; return (*e)->NewStringUTF(e, t); }
FN(jint, check)(JNIEnv *e, jclass c, jlong h) { TRY(0) int r = studio_check((Studio *)(intptr_t)h); DONE; return r; }
// Loads a photo file at 1/bin of its size. Returns width, height, orientation, light in kelvin, ISO, exposure time, f-number, focal length, how many
// stops automatic exposure would add, the brightness hint in the file, and where the crop lies in the whole photo: x, y, width and height of the whole.
FN(jfloatArray, load)(JNIEnv *e, jclass c, jlong h, jstring path, jint bin, jfloat ratio, jfloatArray look) {
    Studio *s = (Studio *)(intptr_t)h; TEXT(p, path, 1000) FilmSettings o = look_of(e, look); TRY(0) int ok = studio_load(s, p, bin, ratio, &o); DONE;
    if (!ok) { throw_(e, "java/lang/IllegalArgumentException", s->f->own.err); return 0; }
    const Film *f = s->f; const Dng *g = f->dng; float v[14] = { f->w, f->h, g->orient, f->kelvin, g->iso, (float)g->exposure, (float)g->fnumber, (float)g->focal, studio_asks(s), (float)g->baseline_ev, g->at[0], g->at[1], g->at[2] ? g->at[2] : g->w, g->at[2] ? g->at[3] : g->h };
    jfloatArray r = (*e)->NewFloatArray(e, 14); if (r) (*e)->SetFloatArrayRegion(e, r, 0, 14, v); return r;
}
FN(jstring, text)(JNIEnv *e, jclass c, jlong h) { const Dng *g = ((Studio *)(intptr_t)h)->f->dng; char t[200]; snprintf(t, sizeof t, "%s\n%s\n%s", g->make, g->model, g->datetime); for (char *p = t; *p; p++) if (*p & 128) *p = '?'; return (*e)->NewStringUTF(e, t); }
FN(void, develop)(JNIEnv *e, jclass c, jlong h, jstring film, jfloatArray look) { Studio *s = (Studio *)(intptr_t)h; TEXT(n, film, 40) FilmSettings o = look_of(e, look); TRY() film_develop(s->f, studio_film(s, n), &o, 0, 0); DONE; }
// Share of the picture last developed with a filter that is sky, 0 to 1.
FN(jfloat, sky)(JNIEnv *e, jclass c, jlong h) { return ((Studio *)(intptr_t)h)->f->sky; }
// What was painted over the photo that is loaded (w x h values, -127 .. 127), or null for nothing.
FN(void, brush)(JNIEnv *e, jclass c, jlong h, jbyteArray cells, jint w, jint n) {
    Film *f = ((Studio *)(intptr_t)h)->f; if (!cells || w < 1 || n < 1 || (*e)->GetArrayLength(e, cells) < w * n) { film_brush(f, 0, 0, 0); return; } jbyte *p = malloc((size_t)w * n); (*e)->GetByteArrayRegion(e, cells, 0, w * n, p); film_brush(f, (const signed char *)p, w, n); free(p);
}
static int to_fd(void *fd, const void *d, size_t n) { size_t at = 0; while (at < n) { ssize_t w = write(*(int *)fd, (const char *)d + at, n - at); if (w < 0 && errno == EINTR) continue; if (w <= 0) return 0; at += (size_t)w; } return 1; }
// Develops and writes a JPEG file. Returns its size.
FN(jlong, save)(JNIEnv *e, jclass c, jlong h, jstring film, jfloatArray look, jint fd) {
    Studio *s = (Studio *)(intptr_t)h; TEXT(n, film, 40) FilmSettings o = look_of(e, look); size_t k = 0; TRY(0) uint8_t *j = film_develop(s->f, studio_film(s, n), &o, &k, 0); DONE;
    int to = fd, ok = j && k && to_fd(&to, j, k); free(j); if (!ok) { throw_(e, "java/io/IOException", errno == ENOSPC ? "storage is full" : "the photo could not be written"); return 0; } return (jlong)k;
}
// Develops and writes a 32-bit TIFF file.
FN(void, tiff)(JNIEnv *e, jclass c, jlong h, jstring film, jfloatArray look, jint fd) {
    Studio *s = (Studio *)(intptr_t)h; TEXT(n, film, 40) FilmSettings o = look_of(e, look); int to = fd; TRY() int ok = film_tiff(s->f, studio_film(s, n), &o, to_fd, &to); DONE;
    if (!ok) throw_(e, "java/io/IOException", errno == ENOSPC ? "storage is full" : "the photo could not be written");
}
// One picture for the video encoder: brightness at full size, colour at half, in the three buffers the encoder hands out.
FN(void, video)(JNIEnv *e, jclass c, jlong h, jobject y, jobject u, jobject v, jint y_row, jint c_row, jint c_step, jint w, jint n) {
    uint8_t *p[3] = { (*e)->GetDirectBufferAddress(e, y), (*e)->GetDirectBufferAddress(e, u), (*e)->GetDirectBufferAddress(e, v) }; jlong need = (jlong)c_row * (n / 2 - 1) + (jlong)c_step * (w / 2 - 1) + 1;
    if (!p[0] || !p[1] || !p[2] || (*e)->GetDirectBufferCapacity(e, y) < (jlong)y_row * (n - 1) + w || (*e)->GetDirectBufferCapacity(e, u) < need || (*e)->GetDirectBufferCapacity(e, v) < need) { throw_(e, "java/lang/IllegalArgumentException", "unusable video buffer"); return; } studio_video((Studio *)(intptr_t)h, p[0], p[1], p[2], y_row, c_row, c_step, w, n);
}
static uint8_t *lock(JNIEnv *e, jobject bmp, AndroidBitmapInfo *b) { void *p = 0; if (AndroidBitmap_getInfo(e, bmp, b) || b->format != ANDROID_BITMAP_FORMAT_RGBA_8888 || AndroidBitmap_lockPixels(e, bmp, &p)) { throw_(e, "java/lang/IllegalArgumentException", "unusable bitmap"); return 0; } return p; }
FN(void, pixels)(JNIEnv *e, jclass c, jlong h, jobject bmp, jint x, jint y) { AndroidBitmapInfo b; uint8_t *p = lock(e, bmp, &b); if (!p) return; studio_pixels((Studio *)(intptr_t)h, p, (int)b.width, (int)b.height, b.stride, x, y); AndroidBitmap_unlockPixels(e, bmp); }
// Grain microscope: opens the photo and tells which share of each layer's crystals develops around a point. out: 64 x 64 x 3 values, then the pixel of the first one (x, y).
FN(void, probe)(JNIEnv *e, jclass c, jlong h, jstring path, jstring film, jfloatArray look, jfloat x, jfloat y, jfloatArray out) {
    Studio *s = (Studio *)(intptr_t)h; TEXT(p, path, 1000) TEXT(n, film, 40) FilmSettings o = look_of(e, look); static __thread float v[PROBE * PROBE * 3 + 2]; int at[2]; TRY() int ok = studio_load(s, p, 8, 0, &o); if (ok) studio_probe(s, n, &o, x, y, v, at); DONE;
    if (!ok) { throw_(e, "java/lang/IllegalArgumentException", s->f->own.err); return; } v[PROBE * PROBE * 3] = (float)at[0]; v[PROBE * PROBE * 3 + 1] = (float)at[1]; (*e)->SetFloatArrayRegion(e, out, 0, PROBE * PROBE * 3 + 2, v);
}
// What stays the same for one lens. ints: width, height, colour filter (4), light sources of the two calibrations. m: colour, calibration and forward matrices, two of each.
FN(void, lens)(JNIEnv *e, jclass c, jlong h, jintArray ints, jfloatArray m, jstring model, jfloat focal) {
    Dng *g = &((Studio *)(intptr_t)h)->live; TEXT(name, model, 40) snprintf(g->model, sizeof g->model, "%s", name); g->focal = focal; jint v[8]; float q[54]; (*e)->GetIntArrayRegion(e, ints, 0, 8, v); (*e)->GetFloatArrayRegion(e, m, 0, 54, q); g->w = v[0]; g->h = v[1]; for (int i = 0; i < 4; i++) g->cfa[i] = v[2 + i]; g->ill1 = v[6]; g->ill2 = v[7];
    double *to[] = { g->cm1, g->cm2, g->cc1, g->cc2, g->fm1, g->fm2 }, sum = 0; for (int k = 0; k < 6; k++) for (int i = 0; i < 9; i++) { to[k][i] = q[9 * k + i]; if (k == 4) sum += fabs(q[9 * k + i]); } g->has_fm = sum > .1; g->ab[0] = g->ab[1] = g->ab[2] = 1; g->orient = 1;
}
// One viewfinder picture. frame: neutral colour (3), black levels (4), white level, noise (6), ISO, exposure time, orientation the photo would get. window: x, y, w, h in sensor pixels.
// report: histogram red, green, blue, brightness (4 x 64), burnt-out shares (3), black share, crisp share, stops automatic exposure would add, light in kelvin.
FN(void, frame)(JNIEnv *e, jclass c, jlong h, jobject raw, jint row_bytes, jfloatArray frame, jfloatArray shading, jint sw, jint sh, jint bin, jintArray window, jfloatArray spot, jstring film, jfloatArray look, jobject bmp, jint aids, jfloat peak, jfloatArray report) {
    Studio *s = (Studio *)(intptr_t)h; Dng *g = &s->live; TEXT(n, film, 40) FilmSettings o = look_of(e, look); float v[17]; jint r[4]; (*e)->GetFloatArrayRegion(e, frame, 0, 17, v); (*e)->GetIntArrayRegion(e, window, 0, 4, r); (*e)->GetFloatArrayRegion(e, spot, 0, 4, s->f->spot);
    for (int i = 0; i < 3; i++) g->neutral[i] = v[i]; for (int i = 0; i < 4; i++) g->black[i] = v[3 + i]; g->white = v[7]; for (int i = 0; i < 6; i++) g->noise[i] = v[8 + i]; g->has_noise = v[8] > 0; g->iso = (int)v[14]; g->exposure = v[15]; g->orient = (int)v[16];
    const uint16_t *px = (*e)->GetDirectBufferAddress(e, raw); if (!px || (*e)->GetDirectBufferCapacity(e, raw) < (jlong)row_bytes * (g->h - 1) + g->w * 2) { throw_(e, "java/lang/IllegalArgumentException", "unusable camera frame"); return; }
    if (shading && sw > 1 && sh > 1) { float *q = malloc((size_t)sw * sh * 16); (*e)->GetFloatArrayRegion(e, shading, 0, sw * sh * 4, q); studio_shading(s, q, sw, sh); free(q); } else studio_shading(s, 0, 0, 0);
    TRY() studio_frame(s, px, row_bytes / 2, bin, r, n, &o); DONE;
    AndroidBitmapInfo b; uint8_t *p = lock(e, bmp, &b); if (!p) return; Aids a; studio_show(s, p, (int)b.width, (int)b.height, b.stride, aids, peak, &a); AndroidBitmap_unlockPixels(e, bmp);
    float out[264]; out[263] = studio_light(px, row_bytes / 2, g->w, g->h, g->black); for (int k = 0; k < 4; k++) for (int i = 0; i < BINS; i++) out[k * BINS + i] = (float)a.hist[k][i]; out[256] = a.burnt[0]; out[257] = a.burnt[1]; out[258] = a.burnt[2]; out[259] = a.black; out[260] = a.sharp; out[261] = studio_asks(s); out[262] = s->f->kelvin; (*e)->SetFloatArrayRegion(e, report, 0, 264, out);
}
// ---- measuring polarisation with a real polariser in front of the lens, see engine/host/measure.h ----
// ints: width, height, colour filter (4). levels: black (4), white.
FN(jlong, measureNew)(JNIEnv *e, jclass c, jintArray ints, jfloatArray levels) { jint v[6]; float b[5]; (*e)->GetIntArrayRegion(e, ints, 0, 6, v); (*e)->GetFloatArrayRegion(e, levels, 0, 5, b); return (jlong)(intptr_t)measure_new(v[0], v[1], (int[]){ v[2], v[3], v[4], v[5] }, b, b[4]); }
// Looks at a RAW frame. report: how far the turn is covered (0 .. 1), frames kept, 1 = this frame is the best photo so far and was stored as such.
FN(void, measureAdd)(JNIEnv *e, jclass c, jlong p, jobject raw, jint row_bytes, jfloatArray report) {
    Measure *m = (Measure *)(intptr_t)p; const uint16_t *px = (*e)->GetDirectBufferAddress(e, raw); if (!px || (*e)->GetDirectBufferCapacity(e, raw) < (jlong)row_bytes * (m->H - 1) + m->W * 2) { throw_(e, "java/lang/IllegalArgumentException", "unusable camera frame"); return; }
    double was = m->when[MEASURE_MOST]; measure_add(m, px, row_bytes / 2); float r[3] = { m->cover, (float)m->n, m->when[MEASURE_MOST] != was }; (*e)->SetFloatArrayRegion(e, report, 0, 3, r);
}
// Works out the map and writes it to a file. Returns null, or what went wrong.
FN(jstring, measureSolve)(JNIEnv *e, jclass c, jlong p, jstring path) {
    Measure *m = (Measure *)(intptr_t)p; TEXT(q, path, 1000) int8_t *map = malloc((size_t)m->w * m->h * 8); float turn[2]; if (!map || !m->seen) { free(map); return (*e)->NewStringUTF(e, "The camera gave no pictures."); }
    int ok = measure_solve(m, map, turn); if (ok && !measure_store(q, map, m->w, m->h, turn)) { ok = 0; snprintf(m->msg, sizeof m->msg, "The measurement could not be stored."); } free(map); return ok ? 0 : (*e)->NewStringUTF(e, m->msg);
}
// The RAW picture of the best frame; valid until measureFree.
FN(jobject, measurePhoto)(JNIEnv *e, jclass c, jlong p) { Measure *m = (Measure *)(intptr_t)p; return (*e)->NewDirectByteBuffer(e, m->photo, (jlong)m->W * m->H * 2); }
FN(void, measureFree)(JNIEnv *e, jclass c, jlong p) { measure_free((Measure *)(intptr_t)p); }

// ---- many frames become one photo with little noise, see engine/host/merge.h ----
typedef struct { Merge *m; int w, h, cfa[4], held; float black[4], white, f, light; double S, O; uint16_t *out; } Night;
// ints: width, height, colour filter (4). levels: black (4), white, noise as the phone states it (2), focal length in pixels.
FN(jlong, nightNew)(JNIEnv *e, jclass c, jintArray ints, jfloatArray levels) { jint v[6]; float b[8]; (*e)->GetIntArrayRegion(e, ints, 0, 6, v); (*e)->GetFloatArrayRegion(e, levels, 0, 8, b); Night *n = calloc(1, sizeof *n); if (!n) return 0; n->w = v[0]; n->h = v[1]; for (int i = 0; i < 4; i++) { n->cfa[i] = v[2 + i]; n->black[i] = b[i]; } n->white = b[4]; n->S = b[5]; n->O = b[6]; n->f = b[7]; return (jlong)(intptr_t)n; }
// The noise of these frames as the phone states it (S x light + O), before the first one is worked in.
FN(void, nightState)(JNIEnv *e, jclass c, jlong p, jfloat S, jfloat O, jstring model, jfloat focal, jfloat iso) { Night *n = (Night *)(intptr_t)p; if (n->m) return; TEXT(name, model, 40) n->S = S; n->O = O; film_known(name, focal, iso, n->white - n->black[0], &n->S, &n->O); }
// Copies a frame, so that the camera gets its own back at once. Returns the copy, or 0 if there is not enough memory. It ends in nightAdd or nightDrop.
FN(jlong, nightHold)(JNIEnv *e, jclass c, jlong p, jobject raw, jint row_bytes) {
    Night *n = (Night *)(intptr_t)p; const uint8_t *px = (*e)->GetDirectBufferAddress(e, raw); size_t row = (size_t)n->w * 2; if (!px || row_bytes < (jint)row || (*e)->GetDirectBufferCapacity(e, raw) < (jlong)row_bytes * (n->h - 1) + (jlong)row) { throw_(e, "java/lang/IllegalArgumentException", "unusable camera frame"); return 0; }
    uint8_t *o = malloc(row * n->h); if (o) for (int y = 0; y < n->h; y++) memcpy(o + row * y, px + (size_t)row_bytes * y, row); if (o && !n->held++) n->light = studio_light((uint16_t *)o, n->w, n->w, n->h, n->black); return (jlong)(intptr_t)o;
}
// How much fine detail a held frame shows, to compare it with others of the same scene.
FN(jfloat, nightSharp)(JNIEnv *e, jclass c, jlong p, jlong held) { const Night *n = (Night *)(intptr_t)p; return merge_detail((const uint16_t *)(intptr_t)held, n->w, n->w, n->h); }
// How much light the first held frame has, see studio_light.
FN(jfloat, nightLight)(JNIEnv *e, jclass c, jlong p) { return ((Night *)(intptr_t)p)->light; }
FN(void, nightDrop)(JNIEnv *e, jclass c, jlong held) { free((void *)(intptr_t)held); }
// Works a held frame in and frees it. Returns how much of it counted (0 .. 1), or -1 if there is not enough memory.
FN(jfloat, nightAdd)(JNIEnv *e, jclass c, jlong p, jlong held) {
    Night *n = (Night *)(intptr_t)p; uint16_t *px = (uint16_t *)(intptr_t)held; float r = -1;
    if (!n->m) { double each[3]; studio_noise(px, n->w, n->w, n->h, n->cfa, n->black, n->white, &n->S, &n->O, each); n->m = merge_new(n->w, n->h, n->cfa, (n->black[0] + n->black[1] + n->black[2] + n->black[3]) / 4, n->white, (float)n->S, (float)n->O, n->f); if (n->m) merge_dark(n->m, each); } if (n->m) r = merge_add(n->m, px, n->w); free(px); return r;
}
// The finished RAW picture, valid until nightFree. scale: how much finer than the sensor its values are; base: the new black for a sensor that cut off everything below its own. report: noise that is left (2), frames that counted.
FN(jobject, nightFinish)(JNIEnv *e, jclass c, jlong p, jint scale, jint base, jfloatArray report) {
    Night *n = (Night *)(intptr_t)p; if (!n->m || (!n->out && !(n->out = malloc((size_t)n->w * n->h * 2)))) return 0; merge_finish(n->m, n->out, scale, base); double k = fmax(n->m->frames, 1); float r[3] = { (float)(n->S / k), (float)(n->O / k), (float)k }; (*e)->SetFloatArrayRegion(e, report, 0, 3, r); return (*e)->NewDirectByteBuffer(e, n->out, (jlong)n->w * n->h * 2);
}
FN(void, nightFree)(JNIEnv *e, jclass c, jlong p) { Night *n = (Night *)(intptr_t)p; merge_free(n->m); free(n->out); free(n); }
// Tells a RAW file Android has just written that its values are finer than the sensor's, and how little noise is left.
FN(jboolean, finer)(JNIEnv *e, jclass c, jstring path, jint factor, jint base, jfloat S, jfloat O) { TEXT(q, path, 1000) return dng_finer(q, factor, base, S, O) ? JNI_TRUE : JNI_FALSE; }

FN(void, release)(JNIEnv *e, jclass c, jlong h) { Studio *s = (Studio *)(intptr_t)h; TRY() film_free(s->f); vk_free(&s->f->v, &s->f->raw); vk_free(&s->f->v, &s->f->tint); dng_free(&s->f->own); DONE; }
FN(void, saveCache)(JNIEnv *e, jclass c, jlong h) { Studio *s = (Studio *)(intptr_t)h; TRY() film_save_cache(s->f); DONE; }
