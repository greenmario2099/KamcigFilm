// Test tool: decode a DNG, print its metadata as JSON and optionally write the samples as raw uint16.
#include "dng.h"
#include <time.h>
static double ms(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return t.tv_sec * 1e3 + t.tv_nsec * 1e-6; }
static void arr(const char *n, const double *v, int k) { printf("\"%s\":[", n); for (int i = 0; i < k; i++) printf("%s%.10g", i ? "," : "", v[i]); printf("],"); }
int main(int c, char **a) {
    int th = c > 3 ? atoi(a[3]) : 8; FILE *f = fopen(a[1], "rb"); if (!f) return 1; fseek(f, 0, SEEK_END); size_t n = ftell(f); rewind(f); uint8_t *d = malloc(n); if (fread(d, 1, n, f) != n) return 1; fclose(f);
    Dng g; double best = 1e9; for (int i = 0; i < 5; i++) { double t = ms(); if (!dng_parse(d, n, &g, th)) { fprintf(stderr, "%s\n", g.err); return 2; } t = ms() - t; if (t < best) best = t; if (i < 4) dng_free(&g); }
    if (c > 2 && *a[2] != '-') { f = fopen(a[2], "wb"); fwrite(g.px, 2, (size_t)g.w * g.h, f); fclose(f); }
    printf("{\"w\":%d,\"h\":%d,\"cfa\":[%d,%d,%d,%d],\"white\":%g,\"orient\":%d,\"iso\":%d,\"has_fm\":%d,\"ill\":[%d,%d],\"ev\":%g,\"gm\":[%d,%d],\"decode_ms\":%.2f,\"threads\":%d,", g.w, g.h, g.cfa[0], g.cfa[1], g.cfa[2], g.cfa[3], g.white, g.orient, g.iso, g.has_fm, g.ill1, g.ill2, g.baseline_ev, g.gm_w, g.gm_h, best, th);
    double b[4] = { g.black[0], g.black[1], g.black[2], g.black[3] }; arr("black", b, 4); arr("cm1", g.cm1, 9); arr("cm2", g.cm2, 9); arr("fm1", g.fm1, 9); arr("fm2", g.fm2, 9); arr("cc1", g.cc1, 9); arr("cc2", g.cc2, 9); arr("ab", g.ab, 3); arr("noise", g.noise, 6); arr("gm_org", g.gm_org, 2); arr("gm_step", g.gm_step, 2);
    printf("\"gain\":["); for (int k = 0; k < 4; k++) { printf("%s[", k ? "," : ""); if (g.gain[k]) for (int i = 0; i < g.gm_w * g.gm_h; i++) printf("%s%.5g", i ? "," : "", g.gain[k][i]); printf("]"); } printf("],"); 
    printf("\"neutral\":[%.10g,%.10g,%.10g]}\n", g.neutral[0], g.neutral[1], g.neutral[2]); return 0;
}
