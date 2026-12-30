// The self-check on the PC. checktest ASSETS write: stores what is right. checktest ASSETS: checks, also with small blocks, and that a wrong picture is noticed.
#include "studio.h"
int main(int c, char **a) {
    char p[512]; Studio *s = studio_open(a[1]); printf("%s, Vulkan %s, blocks of %d: ", s->f->v.name, s->f->v.old ? "1.1" : "1.2 or newer", s->f->tile);
    if (c > 2) { uint8_t *m = malloc(3 * CHECK_N); if (!studio_compare(s, m)) { printf("FAILED\n"); return 1; } snprintf(p, sizeof p, "%s/check.bin", a[1]); FILE *f = fopen(p, "wb"); fwrite(m, 1, 3 * CHECK_N, f); fclose(f); printf("stored\n"); return 0; }
    double t = now_ms(); int r = studio_check(s); printf("verdict %d in %.0f ms; ", r, now_ms() - t); film_tile(s->f, 16); film_free(s->f); int q = studio_check(s); printf("small blocks %d; ", q); s->f->spv[S_EMULSION] = s->f->spv[S_CALM]; s->f->spn[S_EMULSION] = s->f->spn[S_CALM]; memset(&s->f->pass[S_EMULSION], 0, sizeof(Pass)); film_free(s->f); int b = studio_check(s); printf("a broken step %d\n%s\n", b, r == 1 && q == 2 && b == 0 ? "ok" : "FAILED"); snprintf(p, sizeof p, "%s/verdict", a[1]); remove(p); return !(r == 1 && q == 2 && b == 0);
}
