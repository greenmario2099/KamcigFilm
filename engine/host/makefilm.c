// Writes film files from recipes: makefilm library.bin outdir [film ...]. Without names: all built-in films.
#include <time.h>
#include "vk.h"
#include "maker.h"
int main(int c, char **a) {
    if (c < 3) { fprintf(stderr, "usage: makefilm library.bin outdir [film ...]\n"); return 1; } size_t n; uint8_t *d = read_file(a[1], &n); Library *l = library_of(d, n); if (!l) { fprintf(stderr, "not a library\n"); return 1; } int bad = 0;
    for (int i = 0; i < l->n[6]; i++) { const LibFilm *f = &l->film[i]; int want = c == 3; for (int k = 3; k < c; k++) want |= !strcmp(a[k], f->id); if (!want) continue; double t = now_ms(); size_t size = 0; uint8_t *b = maker_film(l, f->r, f->name, &size); if (!b) { printf("%s: refused\n", f->id); bad = 1; continue; } char p[600]; snprintf(p, sizeof p, "%s/%s.film", a[2], f->id); FILE *o = fopen(p, "wb"); if (!o || fwrite(b, 1, size, o) != size) bad = 1; if (o) fclose(o); free(b); printf("%-12s %d layers, %zu KB, %.0f ms\n", f->id, (int)f->r[R_LAYERS], size / 1024, now_ms() - t); }
    return bad;
}
