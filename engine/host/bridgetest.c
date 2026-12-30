// Runs the night functions of the app's bridge (filmjni.c) on the PC, called just as Kotlin calls them, with a pretended Android around them. They must give exactly what the
// engine gives without the bridge, for camera buffers with and without spare bytes at the end of each row. bridgetest frames.u16 W H N S O f
#include "../../android/app/src/main/cpp/filmjni.c"
typedef struct { void *p; jlong n; } Held;      // a Java array or a direct buffer
static int thrown; static Held made;
static jclass find_(JNIEnv *e, const char *n) { return (jclass)n; }
static jint throw_new(JNIEnv *e, jclass c, const char *m) { printf("exception %s: %s\n", (const char *)c, m); thrown++; return 0; }
static void ints_(JNIEnv *e, jintArray a, jsize from, jsize n, jint *o) { Held *h = (Held *)a; if ((from + n) * 4 > h->n) thrown++; else memcpy(o, (jint *)h->p + from, n * 4); }
static void floats_(JNIEnv *e, jfloatArray a, jsize from, jsize n, jfloat *o) { Held *h = (Held *)a; if ((from + n) * 4 > h->n) thrown++; else memcpy(o, (jfloat *)h->p + from, n * 4); }
static void set_floats(JNIEnv *e, jfloatArray a, jsize from, jsize n, const jfloat *v) { Held *h = (Held *)a; if ((from + n) * 4 > h->n) thrown++; else memcpy((jfloat *)h->p + from, v, n * 4); }
static void *address(JNIEnv *e, jobject b) { return ((Held *)b)->p; }
static jlong capacity(JNIEnv *e, jobject b) { return ((Held *)b)->n; }
static jobject buffer(JNIEnv *e, void *p, jlong n) { made = (Held){ p, n }; return (jobject)&made; }
static jsize text_length(JNIEnv *e, jstring s) { return (jsize)strlen((const char *)s); }
static void text_region(JNIEnv *e, jstring s, jsize from, jsize n, char *o) { memcpy(o, (const char *)s + from, n); o[n] = 0; }
int main(int c, char **a) {
    struct JNINativeInterface t = { .FindClass = find_, .ThrowNew = throw_new, .GetIntArrayRegion = ints_, .GetFloatArrayRegion = floats_, .SetFloatArrayRegion = set_floats, .GetDirectBufferAddress = address, .GetDirectBufferCapacity = capacity, .NewDirectByteBuffer = buffer, .GetStringLength = text_length, .GetStringUTFLength = text_length, .GetStringUTFRegion = text_region }; const struct JNINativeInterface *tp = &t; JNIEnv *e = (JNIEnv *)&tp;
    int W = atoi(a[2]), H = atoi(a[3]), N = atoi(a[4]), cfa[4] = { 1, 0, 2, 1 }, bad = 0; size_t one = (size_t)W * H; uint16_t *in = malloc(one * N * 2), *want = malloc(one * 2); FILE *f = fopen(a[1], "rb"); if (fread(in, 2, one * N, f) != one * N) return 1; fclose(f);
    double S = atof(a[5]), O = atof(a[6]), each[3]; Merge *m = 0; for (int i = 0; i < N; i++) { uint16_t *r = malloc(one * 2); memcpy(r, in + i * one, one * 2); if (!m) { studio_noise(r, W, W, H, cfa, (float[]){ 64, 64, 64, 64 }, 1023, &S, &O, each); m = merge_new(W, H, cfa, 64, 1023, (float)S, (float)O, atof(a[7])); merge_dark(m, each); } merge_add(m, r, W); free(r); } merge_finish(m, want, 16, 0); double frames = m->frames; merge_free(m);
    for (int spare = 0; spare < 2; spare++) {
        jint v[6] = { W, H, 1, 0, 2, 1 }; float l[8] = { 64, 64, 64, 64, 1023, (float)atof(a[5]), (float)atof(a[6]), (float)atof(a[7]) }, report[3]; Held hv = { v, sizeof v }, hl = { l, sizeof l }, hr = { report, sizeof report }; jlong p = Java_com_kamcig_film_Native_nightNew(e, 0, (jintArray)&hv, (jfloatArray)&hl), held[64]; int row = W * 2 + spare * 48; size_t n = (size_t)row * (H - 1) + W * 2; if (N > 63) return 1;
        for (int i = 0; i < N; i++) { uint8_t *cam = malloc(n); for (int y = 0; y < H; y++) { memcpy(cam + (size_t)y * row, in + i * one + (size_t)y * W, W * 2); if (y + 1 < H) memset(cam + (size_t)y * row + W * 2, 0xa5, row - W * 2); } Held hc = { cam, (jlong)n }; held[i] = Java_com_kamcig_film_Native_nightHold(e, 0, p, (jobject)&hc, row); free(cam); if (!held[i]) bad++; }      // all are held before the first is worked in, and the camera has its buffers back
        for (int i = 0; i < N; i++) if (Java_com_kamcig_film_Native_nightAdd(e, 0, p, held[i]) < 0) bad++;
        Held *o = (Held *)Java_com_kamcig_film_Native_nightFinish(e, 0, p, 16, 0, (jfloatArray)&hr); int same = o && o->n == (jlong)one * 2 && !memcmp(o->p, want, one * 2); printf("rows with %d spare bytes: %s, %.1f frames counted, noise left %.3g x light + %.3g\n", row - W * 2, same ? "same as without the bridge" : "DIFFERENT", report[2], report[0], report[1]); if (!same || fabs(report[2] - frames) > .01 || !(report[0] > 0 && report[0] < S)) bad++; Java_com_kamcig_film_Native_nightFree(e, 0, p);
    }
    jint v[6] = { W, H, 1, 0, 2, 1 }; float l[8] = { 64, 64, 64, 64, 1023, 0, 0, 0 }, report[3]; Held hv = { v, sizeof v }, hl = { l, sizeof l }, hr = { report, sizeof report }, few = { in, 1000 }; jlong p = Java_com_kamcig_film_Native_nightNew(e, 0, (jintArray)&hv, (jfloatArray)&hl);
    if (Java_com_kamcig_film_Native_nightHold(e, 0, p, (jobject)&few, W * 2) || thrown != 1) bad++; if (Java_com_kamcig_film_Native_nightFinish(e, 0, p, 16, 0, (jfloatArray)&hr)) bad++;      // a buffer that is too small is refused; no frame, no picture
    // a lens we have measured gets our figures, any other keeps what the phone states
    const Night *n = (Night *)(intptr_t)p; Java_com_kamcig_film_Native_nightState(e, 0, p, 1e-3f, 2e-6f, (jstring)"Some phone", 7.9f, 400); if (n->S != 1e-3f || n->O != 2e-6f) bad++; Java_com_kamcig_film_Native_nightState(e, 0, p, 1e-3f, 2e-6f, (jstring)"SM-S918B", 7.9f, 3200); if (fabs(n->S / 1.84e-3 - 1) > .01 || fabs(sqrt(n->O) * 959 - 2.95) > .02) bad++;
    Java_com_kamcig_film_Native_nightState(e, 0, p, 1e-3f, 2e-6f, (jstring)"SM-S901B", 5.4f, 640); if (n->S != 1e-3f || fabs(sqrt(n->O) * 959 - 3.84) > .02) bad++;
    Java_com_kamcig_film_Native_nightDrop(e, 0, 0); Java_com_kamcig_film_Native_nightFree(e, 0, p); printf("%s\n", bad ? "FAILED" : "ok"); return bad != 0;
}
