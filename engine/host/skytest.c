// What the sky finder gets and what it makes of it. Usage: skytest ASSETS photo.dng out.bin [where] [live] -> width, height, then per cell 4 + 12 numbers
#include "film.h"
int main(int c, char **a) {
    if (c < 4) return 1; Film *f = film_open(a[1]); size_t n; uint8_t *d = read_file(a[2], &n); char p[512]; snprintf(p, sizeof p, "%s/stocks/plain.film", a[1]); FilmStock *s = stock_load(f, p); FilmSettings o = s->defaults; o.filter = F_CASE; o.amount = o.body = 1; o.where = c > 4 ? atoi(a[4]) : 0; f->live = c > 5 && atoi(a[5]);
    f->dng = &f->own; if (!dng_parse(d, n, &f->own, WORKERS)) { puts(f->own.err); return 2; } film_use(f, 4, &o, 0); film_develop(f, s, &o, 0, 0); int g[2] = { f->map_grid[0], f->map_grid[1] }, k = g[0] * g[1];
    float *cells = malloc((size_t)k * 16), *map = malloc((size_t)k * 48); memcpy(cells, f->cells.p, (size_t)k * 16); double t = now_ms(); for (int i = 0; i < 20; i++) polar_estimate(cells, g[0], g[1], f->dng->orient, o.where, 0, map, f->map_white); t = (now_ms() - t) / 20;
    FILE *w = fopen(a[3], "wb"); fwrite(g, 4, 2, w); fwrite(cells, 16, k, w); fwrite(map, 48, k, w); fclose(w); printf("%dx%d cells, sky %.1f %%, clouds %.2f %.2f %.2f, %.1f ms, turn %d\n", g[0], g[1], f->sky * 100, f->map_white[0] / f->map_white[1], 1., f->map_white[2] / f->map_white[1], t, f->dng->orient); return 0;
}
