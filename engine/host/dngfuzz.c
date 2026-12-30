// Robustness test: damages real DNG files in thousands of ways; the reader must refuse them, never crash or hang.
#include "dng.h"
#include <time.h>
int main(int c, char **a) {
    int ok = 0, bad = 0; unsigned s = 1; for (int k = 1; k < c; k++) { if (!strncmp(a[k], "seed=", 5)) { s = atoi(a[k] + 5); continue; }
        FILE *f = fopen(a[k], "rb"); fseek(f, 0, SEEK_END); size_t n = ftell(f); rewind(f); uint8_t *o = malloc(n), *d; if (fread(o, 1, n, f) != n) return 1; fclose(f); size_t head = n < 150000 ? n : 150000;
        for (int i = 0; i < 400; i++) {
            size_t m = i % 5 == 0 ? (s = s * 1103515245 + 12345, (s >> 4) % n) : n; d = malloc(m ? m : 1); memcpy(d, o, m); int hits = 1 + i % 24;                 // every 5th file is cut short; exact-size buffers make overreads visible
            for (int j = 0; j < hits; j++) { s = s * 1103515245 + 12345; size_t p = (s >> 8) % (i % 3 ? (head < 2000 ? head : 2000) : head); s = s * 1103515245 + 12345; if (p < m) d[p] = (uint8_t)(s >> 16); }
            Dng g; if (dng_parse(d, m, &g, 1 + i % 5)) ok++; else bad++; dng_free(&g); free(d);
        }
        free(o);
    }
    printf("%d damaged files: %d still readable, %d refused, no crash\n", ok + bad, ok, bad); return 0;
}
