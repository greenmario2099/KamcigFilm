// Command line: filmcli ASSETS in.dng out.jpg stock [key=value ...] [reps=N]   With out.tif it writes a 32-bit TIFF instead.
//   With "-" instead of out.jpg it reads one picture per line from its input: out.jpg stock [key=value ...]. The photo is then read only once.
//   Times are for a warm engine, as inside the app.
#include "film.h"
static int to_file(void *f, const void *d, size_t n) { return fwrite(d, 1, n, f) == n; }
static int setting(FilmSettings *o, int *reps, int *bin, char *a) {      // one key=value; 0 = unknown
    char *e = strchr(a, '='); if (!e) return 0; double v = atof(e + 1); size_t n = (size_t)(e - a);
    const struct { const char *k; float *f; int *i; } K[] = { { "exposure", &o->exposure, 0 }, { "scan", &o->scan, 0 }, { "kelvin", &o->kelvin, 0 }, { "mood", &o->mood, 0 }, { "grain", &o->grain, 0 }, { "punch", &o->punch, 0 }, { "halation", &o->halation, 0 }, { "clean", &o->clean, 0 }, { "auto", 0, &o->auto_exposure }, { "rebuild", 0, &o->rebuild }, { "quality", 0, &o->quality }, { "seed", 0, &o->seed }, { "reps", 0, reps }, { "bin", 0, bin },
        { "filter", 0, &o->filter }, { "where", 0, &o->where }, { "turn", &o->turn, 0 }, { "body", &o->body, 0 }, { "amount", &o->amount, 0 }, { "movex", &o->move[0], 0 }, { "movey", &o->move[1], 0 } };
    for (size_t i = 0; i < sizeof K / sizeof *K; i++) if (strlen(K[i].k) == n && !memcmp(K[i].k, a, n)) { if (K[i].f) *K[i].f = (float)v; else *K[i].i = (int)v; return 1; } return 0;
}
static FilmStock *stock_of(Film *f, const char *dir, const char *name) { char p[512]; snprintf(p, sizeof p, "%s/stocks/%s.film", dir, name); return stock_load(f, p); }
static int load(Film *f, const uint8_t *d, size_t n, int bin, const FilmSettings *o, FilmTimes *t) {
    if (bin == 1 ? !film_load(f, d, n, o, t) : (dng_free(&f->own), f->dng = &f->own, !dng_parse(d, n, &f->own, WORKERS))) { fprintf(stderr, "%s\n", f->own.err); return 0; } if (bin > 1) film_use(f, bin, o, t); return 1;
}
static int store(const char *p, const uint8_t *j, size_t n) { FILE *w = fopen(p, "wb"); int ok = w && fwrite(j, 1, n, w) == n; if (!ok) fprintf(stderr, "cannot write %s\n", p); if (w) fclose(w); return ok; }
static int many(Film *f, const char *dir, const char *photo) {
    size_t n; uint8_t *d = read_file(photo, &n); char line[1000], last[40] = ""; FilmStock *s = 0; int now = 0, k = 0; double a = now_ms();
    while (fgets(line, sizeof line, stdin)) {
        char *out = strtok(line, " \r\n"), *film = strtok(0, " \r\n"); if (!out || !film) continue; if (strcmp(film, last)) { snprintf(last, sizeof last, "%s", film); s = stock_of(f, dir, film); if (!s) return 1; }      // loaded again after a change; a test program may waste the memory
        FilmSettings o = s->defaults; int reps = 1, bin = 1; o.amount = 1; o.body = -1; for (char *q; (q = strtok(0, " \r\n"));) if (!setting(&o, &reps, &bin, q)) { fprintf(stderr, "unknown setting %s\n", q); return 1; } if (o.body < 0) o.body = polar_body(o.filter);
        if (bin != now && !load(f, d, n, bin, &o, 0)) return 2; now = bin; size_t jn; uint8_t *j = film_develop(f, s, &o, &jn, 0); if (!store(out, j, jn)) return 2; free(j); k++;
    }
    printf("%d pictures in %.1f s, sky %.1f %% of the photo\n", k, (now_ms() - a) / 1000, f->sky * 100); film_save_cache(f); return 0;
}
int main(int c, char **a) {
    if (c < 5 && !(c == 4 && !strcmp(a[3], "-"))) { fprintf(stderr, "usage: filmcli assets in.dng out.jpg stock [exposure= scan= kelvin= mood= grain= punch= halation= clean= auto= rebuild= bin= quality= seed= reps= filter=0..9 turn= body= amount= movex= movey= where=0..2]\n"); return 1; }
    double t0 = now_ms(); Film *f = film_open(a[1]); if (c == 4) return many(f, a[1], a[2]); FilmStock *s = stock_of(f, a[1], a[4]); if (!s) return 1; double t1 = now_ms(); FilmSettings o = s->defaults; int reps = 1, bin = 1; o.amount = 1; o.body = -1;
    for (int i = 5; i < c; i++) if (!setting(&o, &reps, &bin, a[i])) { fprintf(stderr, "unknown setting %s\n", a[i]); return 1; }
    if (o.body < 0) o.body = polar_body(o.filter); double best = 1e9, all_[256]; FilmTimes T = { 0 }; if (reps > 256) reps = 256;
    for (int r = 0; r < reps; r++) {
        FilmTimes t = { 0 }; double s0 = now_ms(); size_t n, jn; uint8_t *d = read_file(a[2], &n); double rd = now_ms() - s0; if (!load(f, d, n, bin, &o, &t)) return 2;
        size_t ln = strlen(a[3]); if (ln > 4 && !strcmp(a[3] + ln - 4, ".tif")) { FILE *w = fopen(a[3], "wb"); if (!w || !film_tiff(f, s, &o, to_file, w)) { fprintf(stderr, "cannot write %s\n", a[3]); return 2; } fclose(w); { static float gain[(HDR_HIGH - HDR_LOW) * HDR_STEPS]; double k = film_hdr(s, &o, gain); printf("HDR TIFF written in %.0f ms. The print is followed up to %+.2f stops above middle grey (%.2f of white)\n", now_ms() - s0, k, film_grey(s, &o, k)); } free(d); continue; }
        uint8_t *j = film_develop(f, s, &o, &jn, &t); if (!store(a[3], j, jn)) return 2; t.total = now_ms() - s0; t.read += rd; all_[r] = t.total; free(d); free(j);
        if (r == 0) printf("%s, %s, %dx%d, light %.0f K, exposure x%.2f, noise %.2e x light + %.2e (file says %.2e, %.2e)\nfirst photo %.0f ms (engine start %.0f ms)\n", s->name, f->v.name, f->w, f->h, f->kelvin, f->ae[0], f->noise[2], f->noise[3], f->dng->noise[2], f->dng->noise[3], t.total, t1 - t0); if (r == 0 && o.filter) printf("sky: %.1f %% of the picture\n", f->sky * 100);
        if (t.total < best) { best = t.total; T = t; }
    }
    for (int i = 0; i < reps; i++) for (int k = i + 1; k < reps; k++) if (all_[k] < all_[i]) { double x = all_[i]; all_[i] = all_[k]; all_[k] = x; }
    printf("file to saved JPEG: median %.0f ms, best %.0f ms = read %.0f + upload %.0f + RAW steps %.0f + film steps %.0f + JPEG %.0f + save\n", all_[reps / 2], best, T.read, T.upload, T.front, T.film, T.pack); film_save_cache(f); return 0;
}
