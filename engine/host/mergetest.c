// Test tool: merges frames from a file. mergetest frames.u16 W H N out.u16 S O f [black white]      (frames: N pictures of W x H sensor values, colours GRBG)
// With MOVES=file in the environment it also stores where every 8 x 8 tile went (x, y in pixels), for tests/check_align.py. CFA=1201 sets another order of colours.
// S and O are what a phone would state; like in the app, the first frame has the last word.
#include "studio.h"
#define ms now_ms
int main(int c, char **a) {
    int W = atoi(a[2]), H = atoi(a[3]), N = atoi(a[4]); FILE *f = fopen(a[1], "rb"); uint16_t *r = malloc((size_t)W * H * 2); float B = c > 9 ? atof(a[9]) : 64, L = c > 10 ? atof(a[10]) : 1023; double t = 0, S = atof(a[6]), O = atof(a[7]); int cfa[4] = { 1, 0, 2, 1 }; if (getenv("CFA")) for (int i = 0; i < 4; i++) cfa[i] = getenv("CFA")[i] - 48; Merge *m = 0;
    for (int i = 0; i < N; i++) { if (fread(r, 2, (size_t)W * H, f) != (size_t)W * H) return 1; double z = ms(); if (!m) { double each[3]; studio_noise(r, W, W, H, cfa, (float[]){ B, B, B, B }, L, &S, &O, each); printf("noise %.3g x light + %.3g\n", S, O); m = merge_new(W, H, cfa, B, L, (float)S, (float)O, atof(a[8])); merge_dark(m, each); } float u = merge_add(m, r, W); if (getenv("MOVES") && i) { FILE *q = fopen(getenv("MOVES"), i > 1 ? "ab" : "wb"); fwrite(m->move, 4, (size_t)2 * m->tw * m->th, q); fclose(q); } t += ms() - z; printf("%d: %.2f of it used, moved %.2f %.2f px, rolled %.3f degrees\n", i, u, (m->turn[1] + m->turn[3]) * m->f, (m->turn[4] - m->turn[0]) * m->f, m->turn[2] * 57.29578); }
    double z = ms(); int base = dng_cut((float[]){ B, B, B, B }, L) ? 1024 : 0; merge_finish(m, r, 16, base); if (base) printf("black is now %d\n", base); printf("on average %.1f of %d frames, %.1f ms per frame, %.1f ms at the end\n", m->frames, N, t / N, ms() - z); FILE *o = fopen(a[5], "wb"); fwrite(r, 2, (size_t)W * H, o); fclose(o); merge_free(m); return 0;
}
