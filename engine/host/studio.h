// What the app needs on top of the photo engine: films by name, pixels for the screen, the live viewfinder and its aids.
// Plain C without any Android code, so the PC can test all of it (studiotest.c).
#pragma once
#include "film.h"
#include "merge.h"
#define FILMS 40
#define BINS 64
enum { AID_ZEBRA = 1, AID_PEAK = 2 };
typedef struct { Film *f; FilmStock *stock[FILMS]; char name[FILMS][24]; int films; Dng live; float *gain[4]; int gains; } Studio;
typedef struct { int hist[4][BINS]; float burnt[3], black, sharp; } Aids;                 // histogram of red, green, blue, brightness; shares of the picture

static Studio *studio_open(const char *dir) { Studio *s = calloc(1, sizeof *s); s->f = film_open(dir); return s; }
static FilmStock *studio_film(Studio *s, const char *name) {                // films are loaded when first used and then kept
    for (int i = 0; i < s->films; i++) if (!strcmp(s->name[i], name)) return s->stock[i];
    if (strlen(name) > 23 || strchr(name, '/')) fail("unknown film %.40s", name);
    // Films made in the app are called own-..., and every change makes a new one. When the shelf is full, the oldest of them goes back.
    if (s->films == FILMS) { int i = 0; while (i < s->films && strncmp(s->name[i], "own-", 4)) i++; if (i == s->films) i = 0; Film *f = s->f; if (f->bound == s->stock[i]) f->bound = 0; f->ring_of = f->ring2_of = 0; stock_free(f, s->stock[i]); s->films--; memmove(&s->stock[i], &s->stock[i + 1], (s->films - i) * sizeof *s->stock); memmove(s->name[i], s->name[i + 1], (s->films - i) * sizeof *s->name); }
    char p[512]; snprintf(p, sizeof p, "%s/%s/%s.film", s->f->dir, strncmp(name, "own-", 4) ? "stocks" : "../films", name); FILE *there = fopen(p, "rb"); if (!there) fail("unknown film %.40s", name); fclose(there); FilmStock *t = stock_load(s->f, p); if (!t) fail("damaged film file %s", name);
    strcpy(s->name[s->films], name); return s->stock[s->films++] = t;
}
// Narrows a photo to a window (x, y, w, h in sensor pixels, even numbers). The lens shading map keeps describing the whole sensor, and the
// frame keeps its size on the film, so a crop has the same grain as the full picture.
static void studio_window(Dng *g, const int *r) {
    if (!g->at[2]) { g->at[2] = g->w; g->at[3] = g->h; } g->at[0] += r[0]; g->at[1] += r[1]; g->px += (size_t)r[1] * g->stride + r[0] * (g->linear ? 3 : 1); if (g->gm_w) { g->gm_org[0] = (g->gm_org[0] * g->h - r[1]) / r[3]; g->gm_org[1] = (g->gm_org[1] * g->w - r[0]) / r[2]; g->gm_step[0] *= (double)g->h / r[3]; g->gm_step[1] *= (double)g->w / r[2]; } g->w = r[2]; g->h = r[3];
}
// The largest centred window with the given long side to short side ratio; 0 = the whole picture. Multiples of 16 fit every preview size.
static void studio_aspect(const Dng *g, float ratio, int *r) {
    int L = g->w > g->h ? g->w : g->h, S = g->w > g->h ? g->h : g->w; double l = L, m = S; if (ratio > 0) { if (l / m > ratio) l = m * ratio; else m = l / ratio; }
    int a = (int)l & ~15, b = (int)m & ~15; r[2] = g->w > g->h ? a : b; r[3] = g->w > g->h ? b : a; r[0] = (g->w - r[2]) / 2 & ~1; r[1] = (g->h - r[3]) / 2 & ~1;
}
// Reads a photo file at 1/bin of its size. Returns 0 and leaves the reason in f->own.err when the file cannot be used.
static int studio_load(Studio *s, const char *path, int bin, float ratio, const FilmSettings *o) {
    Film *f = s->f; f->live = f->keep_map = 0; FILE *t = fopen(path, "rb"); if (!t) { snprintf(f->own.err, sizeof f->own.err, "file not found"); return 0; } fclose(t);
    size_t n; uint8_t *d = read_file(path, &n); dng_free(&f->own); f->dng = &f->own; memset(f->spot, 0, sizeof f->spot); int ok = dng_parse(d, n, &f->own, WORKERS); free(d); film_measured(f, 0, 0, 0, 0);
    size_t l = strlen(path); if (ok && l > 4 && l < 1000 && !strcmp(path + l - 4, ".dng")) { char q[1004]; memcpy(q, path, l - 4); strcpy(q + l - 4, ".pol"); int w = 0, h = 0; float turn[2]; int8_t *m = measure_load(q, f->own.w, f->own.h, &w, &h, turn); if (m) film_measured(f, m, w, h, turn); free(m); }      // measured polarisation lies next to the photo
    if (ok && ratio > 0) { int r[4]; studio_aspect(&f->own, ratio, r); studio_window(&f->own, r); } if (ok) film_use(f, bin, o, 0); return ok;
}
// How many stops automatic exposure adds to this photo. Developing with the meter off and `exposure` set to this (less 0.3 stops at full punch) gives the same picture.
static float studio_asks(const Studio *s) { return log2f(s->f->ae[0]) - (float)fmax(-3, fmin(3, s->f->dng->baseline_ev)); }      // with the meter off, the brightness hint in the file counts
// Copies a part of the developed picture row by row; parts outside stay untouched.
static void studio_pixels(const Studio *s, uint8_t *out, int w, int h, size_t stride, int x, int y) {
    const Film *f = s->f; const uint8_t *px = f->px.p; if (!px) return;
    for (int r = 0; r < h; r++) { int q = y + r; if (q < 0 || q >= f->h) continue; int a = x < 0 ? -x : 0, b = x + w > f->w ? f->w - x : w; if (b > a) memcpy(out + r * stride + a * 4, px + ((size_t)q * f->w + x + a) * 4, (size_t)(b - a) * 4); }
}

// The middle w x h pixels of the developed picture for a video encoder: Rec. 709 colours (the picture itself has the wider Display P3), brightness 16..235 and
// colour 16..240, one colour value for four pixels. w and h are even. Shared among WORKERS threads.
typedef struct { const Film *f; uint8_t *y, *u, *v; int yr, cr, cs, w, h, part; } VideoJob;
static uint8_t video_curve[4097]; static float video_light[256]; static pthread_once_t video_once = PTHREAD_ONCE_INIT;
static void video_tables(void) { for (int i = 0; i < 256; i++) video_light[i] = (float)to_light(i / 255.); for (int i = 0; i <= 4096; i++) { double l = pow(i / 4096., 2); video_curve[i] = (uint8_t)(255 * (l <= .0031308 ? 12.92 * l : 1.055 * pow(l, 1 / 2.4) - .055) + .5); } }      // the table runs over the root of the light, so that dark tones get enough entries
static void *video_rows(void *a) {
    const VideoJob *j = a; const Film *f = j->f; const uint8_t *px = f->px.p; int x0 = (f->w - j->w) / 2, y0 = (f->h - j->h) / 2, from = j->h / 2 * j->part / WORKERS, to = j->h / 2 * (j->part + 1) / WORKERS;
    for (int r = from; r < to; r++) for (int x = 0; x < j->w; x += 2) {
        int sum[3] = { 0, 0, 0 };
        for (int k = 0; k < 4; k++) {
            const uint8_t *p = px + ((size_t)(y0 + 2 * r + (k >> 1)) * f->w + x0 + x + (k & 1)) * 4; float l[3] = { video_light[p[0]], video_light[p[1]], video_light[p[2]] }, o[3] = { 1.2249f * l[0] - .2247f * l[1], -.0420f * l[0] + 1.0419f * l[1], -.0197f * l[0] - .0786f * l[1] + 1.0979f * l[2] }; int c[3];
            for (int i = 0; i < 3; i++) { c[i] = video_curve[(int)(sqrtf(fminf(1, fmaxf(0, o[i]))) * 4096 + .5f)]; sum[i] += c[i]; }
            j->y[(size_t)(2 * r + (k >> 1)) * j->yr + x + (k & 1)] = (uint8_t)((11966 * c[0] + 40254 * c[1] + 4064 * c[2] + (16 << 16) + 32768) >> 16);
        }
        size_t o = (size_t)r * j->cr + (size_t)(x / 2) * j->cs; j->u[o] = (uint8_t)((-6596 * sum[0] - 22188 * sum[1] + 28784 * sum[2] + (128 << 18) + (1 << 17)) >> 18); j->v[o] = (uint8_t)((28784 * sum[0] - 26144 * sum[1] - 2640 * sum[2] + (128 << 18) + (1 << 17)) >> 18);
    }
    return 0;
}
static void studio_video(const Studio *s, uint8_t *y, uint8_t *u, uint8_t *v, int y_row, int c_row, int c_step, int w, int h) {
    pthread_once(&video_once, video_tables); if (!s->f->px.p || w > s->f->w || h > s->f->h) return; pthread_t t[WORKERS]; VideoJob j[WORKERS]; int ok[WORKERS];
    for (int i = 0; i < WORKERS; i++) { j[i] = (VideoJob){ s->f, y, u, v, y_row, c_row, c_step, w, h, i }; ok[i] = i && !pthread_create(&t[i], 0, video_rows, &j[i]); } for (int i = 0; i < WORKERS; i++) if (!ok[i]) video_rows(&j[i]); else pthread_join(t[i], 0);
}

// For the grain microscope: which share of each layer's crystals develops around a point of the loaded photo (x, y from 0 to 1 along the file's rows and
// columns). Fills PROBE x PROBE x 3 values from 0 to 1, one per pixel, red layer first, and `corner` with the pixel of the first one. Only the
// neighbourhood is calculated, as far as the glow reaches; exposure is taken from the whole photo. Load the photo again before developing it.
enum { PROBE = 64, PROBE_AROUND = 448 };
static void studio_probe(Studio *s, const char *film, const FilmSettings *look, float x, float y, float *out, int *corner) {
    Film *f = s->f; FilmStock *k = studio_film(s, film); const Dng *all_ = &f->own; FilmSettings o = *look; static __thread Dng part; int n = PROBE_AROUND, w, h;
    if (o.auto_exposure == 1) { o.auto_exposure = 2; o.meter = log2f(f->ae[0]); } o.grain = 0; int a[2] = { (int)(x * all_->w), (int)(y * all_->h) }, r[4] = { a[0] - n / 2, a[1] - n / 2, n, n }, size[2] = { all_->w, all_->h };
    for (int i = 0; i < 2; i++) { if (r[2 + i] > size[i]) r[2 + i] = size[i] & ~15; r[i] = r[i] < 0 ? 0 : r[i] > size[i] - r[2 + i] ? size[i] - r[2 + i] : r[i]; r[i] &= ~1; }
    if (film_filtered(f, &o)) { film_map(f, &o); f->keep_map = 1; }      // the sky is found in the whole picture
    part = *all_; studio_window(&part, r); f->dng = &part; film_use(f, 1, &o, 0); film_develop(f, k, &o, 0, 0); f->keep_map = 0; w = f->w; h = f->h; int groups[S_COUNT][2] = { [S_PROBE] = { up(w, f->tile), up(h, 16) } };
    Buf d = vk_buffer(&f->v, (VkDeviceSize)w * h * 16, MEM_READBACK); film_step(f, S_PROBE, (Bind[]){ { &f->par }, { &f->film }, { &f->inhib }, { 0, &k->curves }, { 0, &k->look }, { &d } }, 6, (int32_t[]){ 1 }, 1); film_go(f, S_PROBE, S_PROBE, groups); vk_sync(&f->v, &d, 1);
    for (int i = 0; i < 2; i++) { int c = a[i] - r[i] - PROBE / 2, most = (i ? h : w) - PROBE; corner[i] = c < 0 ? 0 : c > most ? most : c; } const float *p = d.p; const uint16_t *q = k->curve16 + (size_t)k->nt * 4;      // the second row of the curves: density by light
    for (int c = 0; c < 3; c++) { double lo = from_half(q[c]), hi = from_half(q[4 * (k->nt - 1) + c]); for (int j = 0; j < PROBE; j++) for (int i = 0; i < PROBE; i++) { double v = (p[((size_t)(corner[1] + j) * w + corner[0] + i) * 4 + c] - lo) / fmax(hi - lo, 1e-6); out[(j * PROBE + i) * 3 + c] = (float)fmin(1, fmax(0, v)); } }
    corner[0] += r[0]; corner[1] += r[1]; vk_free(&f->v, &d);
}

// Lens shading of a live frame: four gains (red, green in even rows, green in odd rows, blue) per point, as the camera reports it.
static void studio_shading(Studio *s, const float *rggb, int w, int h) {
    Dng *g = &s->live; if (!rggb || w < 2 || h < 2) { g->gm_w = g->gm_h = 0; return; }
    if (s->gains < w * h) { for (int i = 0; i < 4; i++) { free(s->gain[i]); s->gain[i] = malloc((size_t)w * h * 4); } s->gains = w * h; }
    g->gm_w = w; g->gm_h = h; g->gm_org[0] = g->gm_org[1] = 0; g->gm_step[0] = 1.0 / (h - 1); g->gm_step[1] = 1.0 / (w - 1);
    for (int c = 0; c < 4; c++) { int k = g->cfa[c] == 0 ? 0 : g->cfa[c] == 2 ? 3 : 1 + (c >> 1); g->gain[c] = s->gain[c]; for (int i = 0; i < w * h; i++) s->gain[c][i] = rggb[4 * i + k]; }
}
// One viewfinder picture from a RAW frame in memory: exactly the engine that develops the photo later, only at 1/bin of the size.
// The frame's description must be in s->live. A window (x, y, w, h in sensor pixels, even numbers) magnifies a part of it.
static void studio_frame(Studio *s, const uint16_t *raw, int stride, int bin, const int *window, const char *film, const FilmSettings *o) {
    Film *f = s->f; FilmStock *k = studio_film(s, film); static __thread Dng part; const Dng *g = &s->live; s->live.px = (uint16_t *)raw; s->live.stride = stride; s->live.frame = g->w > g->h ? g->w : g->h;
    if (window && window[2] > 0) { part = *g; studio_window(&part, window); g = &part; }
    f->live = 1; f->keep_map = bin == 1 && f->map_ok && f->map_cell == 32; f->dng = g; film_use(f, bin, o, 0); film_develop(f, k, o, 0, 0); f->keep_map = 0;      // the magnifier keeps the sky found in the last whole picture
}
// Copies the viewfinder picture out and, on the way, draws the aids and counts the histogram.
static void studio_show(const Studio *s, uint8_t *out, int w, int h, size_t stride, int aids, float peak, Aids *a) {
    const Film *f = s->f; const uint32_t *px = f->px.p, *aid = f->aid.p; memset(a, 0, sizeof *a); if (!px) return; if (w > f->w) w = f->w; if (h > f->h) h = f->h; if (aid) vk_sync(&f->v, &f->aid, 1);
    long lost[3] = { 0 }, dark = 0, crisp = 0; uint32_t limit = (uint32_t)(peak * 256);
    for (int y = 0; y < h; y++) {
        const uint32_t *p = px + (size_t)y * f->w; uint32_t *q = (uint32_t *)(out + y * stride); memcpy(q, p, (size_t)w * 4);
        if (!(y & 1)) for (int x = 0; x < w; x += 2) { uint32_t v = p[x]; int r = v & 255, g = v >> 8 & 255, b = v >> 16 & 255, l = (54 * r + 183 * g + 19 * b) >> 8; a->hist[0][r >> 2]++; a->hist[1][g >> 2]++; a->hist[2][b >> 2]++; a->hist[3][l >> 2]++; dark += l < 3; }
        if (aid) { const uint32_t *d = aid + (size_t)y * f->w; for (int x = 0; x < w; x++) {
            uint32_t v = d[x]; if (v >> 16) { lost[0] += v >> 16 & 1; lost[1] += v >> 17 & 1; lost[2] += v >> 18 & 1; if (aids & AID_ZEBRA && ((x + y) >> 2 & 1)) q[x] = 0xff3d6affu; }
            if ((v & 0xffff) > limit) { crisp++; if (aids & AID_PEAK) q[x] = 0xff60ff40u; } } }
    }
    double n = (double)w * h; for (int c = 0; c < 3; c++) a->burnt[c] = (float)(lost[c] / n); a->black = (float)(dark * 4 / n); a->sharp = (float)(crisp / n);
}

// Noise of a frame straight from the sensor (S x light + O), for merging: what the frame shows itself. Of what the phone states only S counts, and only as an upper limit: the S23 Ultra
// states up to 17 times too much. For O both phones state 0; believing that, merging took ordinary noise for movement and left out 11 of 12 dark frames.
static void studio_noise(const uint16_t *raw, int stride, int w, int h, const int *cfa, const float *black, float white, double *S, double *O, double each[3]) {      // each: read noise by colour
    Dng g; memset(&g, 0, sizeof g); g.w = w; g.h = h; g.px = (uint16_t *)raw; g.stride = stride; g.white = white; for (int i = 0; i < 4; i++) { g.black[i] = black[i]; g.cfa[i] = cfa[i]; }
    const double steps = white - black[0], q = 1 / (steps * steps * 12), stated = *S > 0 ? *S : 1.9e-3; double s = 0, o = 0; int seen = film_see_noise(&g, &s, &o, each); if (!seen) { *S = stated; *O = fmax(*O > 0 ? *O : cut_read(stated, steps), q); each[0] = each[1] = each[2] = *O; return; }
    *S = fmin(stated, s); *O = fmax(fmax(o, *O), q); if (s > stated && seen == 1) *O = fmax(o + (s - stated) * .003, *O); if (seen == 1) each[0] = each[1] = each[2] = *O;      // light noise that the phone rules out belongs to the read noise
}
// How much light a frame holds: mean above black, in steps of the sensor, from every 16th group of colours. Noise cancels out. Two frames of one scene tell by it how their
// exposures really compare; the S23 Ultra states ISO 31364 for frames that hold ISO 6475.
static float studio_light(const uint16_t *raw, int stride, int w, int h, const float *black) { double s = 0; int n = 0; for (int y = 0; y + 1 < h; y += 32) for (int x = 0; x + 1 < w; x += 32) { const uint16_t *p = raw + (size_t)y * stride + x; s += p[0] - black[0] + p[1] - black[1] + p[stride] - black[2] + p[stride + 1] - black[3]; n += 4; } return n ? (float)(s / n) : 0; }

// What this phone's graphics chip and driver are, and the way of calculating in use: for the report in Settings.
static void studio_about(const Studio *s, char *to, size_t n) { snprintf(to, n, "%s\nway: blocks of %d, %s", s->f->v.about, s->f->tile, s->f->v.plain ? "no textures" : "textures"); }

// ---- self-check ----
// Graphics drivers make mistakes without saying so: the S23 Ultra's left out most of the picture until the shaders were written differently, and the S22's could not be tried
// yet. So before its first photo the app develops a small calculated scene in three ways and compares it with what the PC got (check.bin, written by "checktest ... write").
enum { CHECK_W = 768, CHECK_H = 576, CHECK_N = 24 * 18 * 3, PICTURES = 4 };
static void studio_scene(uint16_t *px) {      // soft slopes, stripes, coloured squares, lamps; only whole numbers, so that every phone gets the very same one
    for (int y = 0; y < CHECK_H; y++) for (int x = 0; x < CHECK_W; x++) { int c = (y & 1) * 2 + (x & 1), k = c == 0 ? 11 : c == 3 ? 8 : 16, v = 40 + x * 300 / CHECK_W + y * 120 / CHECK_H, a = x / 96, b = y / 96; if ((a + b) % 3 == 0) v += 60 * ((x + y) / 5 % 2); if ((a * 5 + b * 3) % 7 == 0) { v = v * 2; k = (a + c) % 3 ? k / 2 : k; } int dx = x % 256 - 128, dy = y % 192 - 96, d = dx * dx + dy * dy; v += 90000 / (d + 60); if (d < 150) v = 9000; v = 64 + v * k / 16; px[y * CHECK_W + x] = (uint16_t)(v > 1023 ? 1023 : v); }
}
static int studio_compare(Studio *s, uint8_t *mean) {      // fills mean: colours of areas of 32 x 32 pixels, one picture after another; the last film has four layers and so needs the other print step
    static const struct { const char *film; int bin, filter; } way[PICTURES] = { { "night500", 1, 0 }, { "twilight640", 1, F_CASE }, { "day250", 4, 0 }, { "fuji400h", 1, F_CASE } }; Dng *g = &s->live; Dng keep = *g; memset(g, 0, sizeof *g); uint16_t *px = malloc(CHECK_W * CHECK_H * 2); studio_scene(px); g->w = CHECK_W; g->h = CHECK_H; g->stride = CHECK_W; g->px = px; g->frame = CHECK_W; g->orient = 1; g->white = 1023; g->iso = 100; g->ill1 = 21; g->ill2 = 17; g->bits = 16; g->focal = 6; g->exposure = .01f; g->has_noise = 1; strcpy(g->model, "check");
    for (int i = 0; i < 4; i++) { g->black[i] = 64; g->cfa[i] = i == 0 ? 0 : i == 3 ? 2 : 1; } for (int i = 0; i < 9; i++) { static const double cm[9] = { .9, -.3, -.1, -.4, 1.2, .2, -.1, .2, .6 }; g->cm1[i] = g->cm2[i] = cm[i]; g->cc1[i] = g->cc2[i] = i % 4 == 0; } for (int i = 0; i < 3; i++) { g->ab[i] = 1; g->neutral[i] = i == 0 ? .65 : i == 2 ? .55 : 1; g->noise[2 * i] = 1e-4; g->noise[2 * i + 1] = 1e-7; }
    static float gain[4][13 * 17]; g->gm_w = 17; g->gm_h = 13; g->gm_org[0] = g->gm_org[1] = 0; g->gm_step[0] = 1. / 12; g->gm_step[1] = 1. / 16; for (int c = 0; c < 4; c++) { g->gain[c] = gain[c]; for (int i = 0; i < 13 * 17; i++) { const int x = i % 17 - 8, y = i / 17 - 6; gain[c][i] = 1 + (x * x + y * y) * (4 + c) / 512.f; } }      // a lens that gets darker towards the corners
    int ok = 1; Film *f = s->f; const Dng *was = f->dng; for (int w = 0; w < PICTURES; w++) { FilmStock *t = studio_film(s, way[w].film); FilmSettings o = t->defaults; o.grain = 0; o.filter = way[w].filter; o.amount = o.body = 1; o.auto_exposure = 0; f->live = 0; f->dng = g; f->map_ok = 0; film_measured(f, 0, 0, 0, 0); film_use(f, way[w].bin, &o, 0); film_develop(f, t, &o, 0, 0); const uint8_t *p = f->px.p; if (!p) { ok = 0; break; } int z = 32 / way[w].bin; for (int a = 0; a < 24 * 18; a++) for (int c = 0; c < 3; c++) { long q = 0; for (int y = 0; y < z; y++) for (int x = 0; x < z; x++) q += p[4 * ((size_t)(a / 24 * z + y) * f->w + a % 24 * z + x) + c]; mean[w * CHECK_N + a * 3 + c] = (uint8_t)((q + z * z / 2) / (z * z)); } }
    f->dng = was; f->map_ok = 0; free(px); s->live = keep; return ok;
}
// How far the phone is from what the PC got: 0 = the same, below 1 = right. In the fine stripes a rounding error may turn the direction of a line, on the S23 Ultra in 1 of 50 areas; so up
// to 2 % of all values may be off as long as the mean is right to 0.75. What drivers do wrong, such as leaving out tiles or reading textures wrong, is far more.
static float studio_error(Studio *s, const uint8_t *want) {
    uint8_t *got = malloc(PICTURES * CHECK_N); int off = 0; long sum = 0; const int ran = studio_compare(s, got); for (int i = 0; ran && i < PICTURES * CHECK_N; i++) { int e = abs(got[i] - want[i]); sum += e; off += e > 3; }
    free(got); return ran ? (float)fmax(off * 50. / (PICTURES * CHECK_N), sum / (.75 * PICTURES * CHECK_N)) : 1e9f;
}
static void studio_way(Studio *s, int tile, int plain) { if (s->f->tile == tile && s->f->v.plain == plain) return; if (s->f->v.plain != plain) { for (int i = 0; i < s->films; i++) stock_free(s->f, s->stock[i]); s->films = 0; } film_free(s->f); film_tile(s->f, tile, plain); }
// Finds the way of calculating that is right on this phone. 1: the normal one. 2: small blocks. 3: tables in ordinary memory instead of textures. 4: both. 0: none is right, then the one with
// the smallest error is used. Textures come first only on graphics chips where they have been seen to work; everywhere else the ways without them do, because a fault like that of the
// S24 Ultra might show itself later than at the first start. The answer is written down for the next start: block size, + 100 without textures, then the errors of all ways tried.
static int studio_check(Studio *s) {
    char p[512], text[200]; snprintf(p, sizeof p, "%s/check.bin", s->f->dir); size_t n = 0; uint8_t *want = read_file(p, &n); if (n != PICTURES * CHECK_N) { free(want); return 1; }
    const int small = vk_small(&s->f->v); int best = -1, k = 0; float least = 1e30f; text[0] = 0;
    for (int i = 0; i < 4; i++) { const int w = s->f->v.proven ? i : i ^ 2; if (small && !(w & 1)) continue; studio_way(s, w & 1 ? 16 : 32, w >> 1); float e = studio_error(s, want); k += snprintf(text + k, sizeof text - k, " %d:%.2f", (w & 1 ? 16 : 32) + 100 * (w >> 1), e); if (e < least) { least = e; best = w; } if (e <= 1) break; }
    free(want); studio_way(s, best & 1 ? 16 : 32, best >> 1); const int good = least <= 1; snprintf(p, sizeof p, "%s/verdict", s->f->dir);
    FILE *f = fopen(p, "wb"); if (f) { fprintf(f, "%d %s%s\n", (best & 1 ? 16 : 32) + 100 * (best >> 1), good ? "right" : "wrong", text); fclose(f); } return good ? best + 1 : 0;
}
