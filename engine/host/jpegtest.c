// Test tool: coefficients in, JPEG file out, with timings for several thread counts.
#ifdef __ARM_NEON
#include <arm_neon.h>
#endif
#include "jpeg.h"
#include <stdio.h>
#include <time.h>
static double ms(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return t.tv_sec * 1e3 + t.tv_nsec * 1e-6; }
int main(int c, char **a) {
    int w = atoi(a[2]), h = atoi(a[3]), ql = atoi(a[4]); (void)c; FILE *f = fopen(a[1], "rb"); size_t n = (size_t)((w + 7) / 8) * ((h + 7) / 8) * 384; int16_t *k = malloc(n); if (!f || fread(k, 1, n, f) != n) return 1; fclose(f);
    uint8_t q[128], *o = 0; jpeg_quant(ql, q); size_t sz = 0;
    for (int t = 1; t <= 8; t++) { double b = 1e9; for (int i = 0; i < 7; i++) { free(o); double s = ms(); o = jpeg_encode(k, w, h, q, 0, 0, 0, 0, t, &sz); s = ms() - s; if (s < b) b = s; } printf("%d thread%s %.1f ms, %.2f MB\n", t, t > 1 ? "s" : "", b, sz / 1e6); }
    f = fopen(a[5], "wb"); fwrite(o, 1, sz, f); fclose(f); return 0;
}
