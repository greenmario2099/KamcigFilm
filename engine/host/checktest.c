// The self-check on the PC. checktest ASSETS write: stores what is right. checktest ASSETS: checks every way of calculating, that a wrong picture is noticed, and that a phone that reads
// textures wrong (FILM_FAULT=texture, see vk_table16) ends up with the way that needs none, as does any phone we do not know (FILM_UNKNOWN=1).
#include "studio.h"
int main(int c, char **a) {
    char p[512]; Studio *s = studio_open(a[1]); printf("%s, Vulkan %s, blocks of %d: ", s->f->v.name, s->f->v.old ? "1.1" : "1.2 or newer", s->f->tile); size_t n;
    if (c > 2) { uint8_t *m = malloc(PICTURES * CHECK_N); if (!studio_compare(s, m)) { printf("FAILED\n"); return 1; } snprintf(p, sizeof p, "%s/check.bin", a[1]); FILE *f = fopen(p, "wb"); fwrite(m, 1, PICTURES * CHECK_N, f); fclose(f); printf("stored\n"); return 0; }
    const char *fault = getenv("FILM_FAULT"); double t = now_ms(); int r = studio_check(s); printf("verdict %d in %.0f ms; ", r, now_ms() - t); snprintf(p, sizeof p, "%s/verdict", a[1]); char *v = read_file(p, &n); v[n - 1] = 0; printf("%s; ", v); int bad = r != (fault || getenv("FILM_UNKNOWN") ? 3 : 1);
    snprintf(p, sizeof p, "%s/check.bin", a[1]); uint8_t *want = read_file(p, &n); for (int w = fault ? 2 : 0; w < 4; w++) { studio_way(s, w & 1 ? 16 : 32, w >> 1); float e = studio_error(s, want); printf("way %d off by %.3f; ", w + 1, e); bad |= !(e <= 1); }
    for (int w = 0; w < 4; w++) { studio_way(s, w & 1 ? 16 : 32, w >> 1); s->f->spv[S_EMULSION] = s->f->spv[S_CALM]; s->f->spn[S_EMULSION] = s->f->spn[S_CALM]; memset(&s->f->pass[S_EMULSION], 0, sizeof(Pass)); } int b = studio_check(s); printf("a broken step %d\n%s\n", b, !bad && b == 0 ? "ok" : "FAILED"); snprintf(p, sizeof p, "%s/verdict", a[1]); remove(p); return bad || b;
}
