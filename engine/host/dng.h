// DNG reader: Bayer files as phone cameras write them, uncompressed 8/10/12/14/16 bit or lossless JPEG, and files that already hold full colour (linear DNG).
#pragma once
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <math.h>

typedef struct {
    int w, h, bits, cfa[4], orient, crop[4], samples, photometric, linear; float black[4], white;       // linear: red, green and blue for every pixel instead of a mosaic; cfa and black then stand for red, green, green, blue
    double cm1[9], cm2[9], fm1[9], fm2[9], cc1[9], cc2[9], ab[3], neutral[3], noise[6], baseline_ev; int ill1, ill2, has_fm, has_noise;
    double exposure, fnumber, focal, gps[3]; int iso, has_gps; char make[64], model[64], datetime[24];
    int gm_w, gm_h; float *gain[4]; double gm_org[2], gm_step[2];      // lens shading, one map per Bayer position
    uint16_t *px, *own; int stride, frame;                              // samples, black not yet removed (own = start of the memory); samples from one row to the next; long side of the uncropped photo (gps: latitude, longitude, height; has_gps 1 = without height, 2 = with)
    int at[4];                                                          // where this window lies in the whole photo (x, y) and how large that is; all 0 = it is the whole photo
    char err[128];
} Dng;

typedef struct { const uint8_t *d; size_t n; int be; } Tiff;
static uint32_t t16(const Tiff *t, size_t o) { if (o + 2 > t->n) return 0; const uint8_t *p = t->d + o; return t->be ? p[0] << 8 | p[1] : p[1] << 8 | p[0]; }
static uint32_t t32(const Tiff *t, size_t o) { return t->be ? t16(t, o) << 16 | t16(t, o + 2) : t16(t, o + 2) << 16 | t16(t, o); }
static double tval(const Tiff *t, int type, size_t o) {
    union { uint32_t u; int32_t i; float f; } a = { t32(t, o) }, b = { t32(t, o + 4) }; union { uint64_t u; double d; } q;
    switch (type) {
        case 1: case 7: return o < t->n ? t->d[o] : 0; case 6: return o < t->n ? (int8_t)t->d[o] : 0; case 3: return t16(t, o); case 8: return (int16_t)t16(t, o);
        case 4: case 13: return a.u; case 9: return a.i; case 5: return b.u ? (double)a.u / b.u : 0; case 10: return b.i ? (double)a.i / b.i : 0; case 11: return a.f;
        case 12: q.u = t->be ? (uint64_t)a.u << 32 | b.u : (uint64_t)b.u << 32 | a.u; return q.d; }
    return 0;
}
static const int TSZ[14] = { 0, 1, 1, 2, 4, 8, 1, 1, 2, 4, 8, 4, 8, 4 };
typedef struct { int type; uint32_t count; size_t off; } Tag;
static Tag tag_at(const Tiff *t, size_t e) {
    Tag g = { (int)t16(t, e + 2), t32(t, e + 4), e + 8 }; if (g.type > 13) g.type = 1;
    if ((uint64_t)g.count * TSZ[g.type] > 4) g.off = t32(t, e + 8);
    if (g.off + (uint64_t)g.count * TSZ[g.type] > t->n) g.count = 0;
    return g;
}
static int tag_find(const Tiff *t, size_t ifd, int id, Tag *g) { int n = t16(t, ifd); for (int i = 0; i < n; i++) if ((int)t16(t, ifd + 2 + 12 * i) == id) { *g = tag_at(t, ifd + 2 + 12 * i); return g->count > 0; } return 0; }
static int tag_nums(const Tiff *t, size_t ifd, int id, double *v, int max) { Tag g; if (!tag_find(t, ifd, id, &g)) return 0; int n = (int)g.count < max ? (int)g.count : max; for (int i = 0; i < n; i++) v[i] = tval(t, g.type, g.off + (size_t)i * TSZ[g.type]); return n; }
static double tag_num(const Tiff *t, size_t ifd, int id, double def) { double v; return tag_nums(t, ifd, id, &v, 1) ? v : def; }

// A photo merged from many frames holds its values `factor` times finer than the sensor does, and `add` higher where the sensor knows nothing below black. Tells its file so, black
// and white level included, and how little noise is left (S x light + O). Only for files Android has just written: their lists stand at the beginning. Returns 0 if something was not there.
static void tput(Tiff *t, int type, size_t o, double v) { uint8_t *p = (uint8_t *)t->d + o; union { uint64_t u; double d; } q = { .d = v }; uint64_t u = type == 12 ? q.u : (uint64_t)(v + .5); int n = type == 3 ? 2 : type == 12 ? 8 : 4; for (int i = 0; i < n; i++) p[t->be ? n - 1 - i : i] = (uint8_t)(u >> 8 * i); }
static int dng_finer(const char *path, int factor, int add, double S, double O) {
    FILE *f = fopen(path, "r+b"); if (!f) return 0; size_t n = 1 << 20; uint8_t *d = calloc(n + 8, 1); n = d ? fread(d, 1, n, f) : 0; Tiff t = { d, n, n > 1 && d[0] == 'M' }; int done = 0; size_t ifd[9] = { n > 8 ? t32(&t, 4) : 0 }; double sub[8]; int k = 1, m = n > 8 ? tag_nums(&t, ifd[0], 330, sub, 8) : 0; for (int i = 0; i < m; i++) ifd[k++] = (size_t)sub[i];
    for (int i = 0; i < k && n > 8; i++) { Tag b, w, s; if (ifd[i] + 2 > n || !tag_find(&t, ifd[i], 50717, &w)) continue;
        for (uint32_t q = 0; q < w.count; q++) { size_t o = w.off + (size_t)q * TSZ[w.type]; tput(&t, w.type, o, tval(&t, w.type, o) * factor + add); } done |= 1;
        if (tag_find(&t, ifd[i], 50714, &b)) { for (uint32_t q = 0; q < b.count; q++) { size_t o = b.off + (size_t)q * TSZ[b.type]; if (b.type == 5) tput(&t, 4, o, (double)t32(&t, o) * factor + (double)add * t32(&t, o + 4)); else tput(&t, b.type, o, tval(&t, b.type, o) * factor + add); } done |= 2; }
        if ((tag_find(&t, ifd[i], 51041, &s) || tag_find(&t, ifd[0], 51041, &s)) && s.type == 12) { for (uint32_t q = 0; q < s.count; q++) tput(&t, 12, s.off + (size_t)q * 8, q & 1 ? O : S); done |= 4; } break; }
    int ok = (done & 3) == 3 && !fseek(f, 0, SEEK_SET) && fwrite(d, 1, n, f) == n; ok &= !fclose(f); free(d); return ok;
}

// Some phones, Samsung's with Exynos chips for example, take black off by themselves and store nothing below 0. Their photos need film_uncut in film.h.
enum { DNG_MOST = 16777216 };      // pixels the engine takes at once: with 8 bytes each they fill the 128 MB that every graphics chip accepts in one piece
// Merged by our own app from many frames (dng_finer): sixteen times finer steps than the sensors of both phones have, with or without room below black.
static int dng_ours(const Dng *g) { return !g->linear && g->black[0] == 1024 && (g->white == 16368 || g->white == 17392); }
static int dng_cut(const float *black, float white) { return black[0] < .5f && black[1] < .5f && black[2] < .5f && black[3] < .5f && white < 5000; }

// ---- lossless JPEG (ITU T.81 annex H), one tile ----
typedef struct { const uint8_t *p, *end; uint64_t bits; int n; } Bits;
static inline void bfill(Bits *b) {
    while (b->n <= 48) {
        uint64_t c = 0; if (b->p < b->end) { c = *b->p++; if (c == 0xff) { if (b->p < b->end && *b->p == 0) b->p++; else { b->p = b->end; c = 0; } } }
        b->bits |= c << (56 - b->n); b->n += 8;
    }
}
static int ljpeg(const uint8_t *d, size_t n, uint16_t *out, int stride, int maxw, int maxh) {
    static const int BAD = 0; const uint8_t *e = d + n; uint16_t (*lut)[65536 >> 2] = malloc(4 * sizeof *lut); int prec = 0, w = 0, h = 0, nc = 0, pred = 1, pt = 0, tbl[4] = { 0 }; struct { uint32_t code; uint8_t len, sym; } rare[4][32]; int nr[4] = { 0 };      // codes longer than 14 bits: legal, very rare
    if (!lut || n < 4 || d[0] != 0xff || d[1] != 0xd8) { free(lut); return BAD; }
    d += 2;
    while (d + 4 <= e) {
        if (*d != 0xff) { d++; continue; }
        int m = d[1]; if (m == 0xff) { d++; continue; } int len = d[2] << 8 | d[3]; const uint8_t *s = d + 4; if (d + 2 + len > e) break;
        if (m == 0xc3) { prec = s[0]; h = s[1] << 8 | s[2]; w = s[3] << 8 | s[4]; nc = s[5]; }
        else if (m == 0xc4) for (const uint8_t *q = s; q < d + 2 + len;) {                    // 14-bit lookup: code length and category in one read
            int id = *q++ & 3, tot = 0, code = 0; const uint8_t *cnt = q, *sym = q + 16; for (int i = 0; i < 16; i++) tot += cnt[i];
            memset(lut[id], 0, sizeof lut[id]); nr[id] = 0; if (sym + tot > d + 2 + len) { free(lut); return BAD; } int k = 0;
            for (int l = 1; l <= 16; l++, code <<= 1) for (int i = 0; i < cnt[l - 1]; i++, code++, k++) if (l <= 14) { int a = code << (14 - l); for (int j = 0; j < 1 << (14 - l) && a + j < 16384; j++) lut[id][a + j] = (uint16_t)(l << 8 | sym[k]); } else if (nr[id] < 32) { rare[id][nr[id]].code = code; rare[id][nr[id]].len = l; rare[id][nr[id]++].sym = sym[k]; }
            q = sym + tot;
        } else if (m == 0xda) { int ns = s[0]; for (int i = 0; i < ns && i < 4; i++) tbl[i] = s[2 + 2 * i] >> 4 & 3; pred = s[1 + 2 * ns]; pt = s[3 + 2 * ns] & 15; d += 2 + len; break; }
        d += 2 + len;
    }
    if (!w || !h || nc < 1 || nc > 4 || w * nc > maxw * 4) { free(lut); return BAD; }
    Bits b = { d, e, 0, 0 }; int row = w * nc; uint16_t *prev = calloc(row * 2 + 8, 2), *cur = prev + row; if (!prev) { free(lut); return BAD; }
    for (int y = 0; y < h; y++) {
        for (int x = 0; x < w; x++) for (int c = 0; c < nc; c++) {
            bfill(&b); uint16_t v = lut[tbl[c]][b.bits >> 50]; int l = v >> 8, s = v & 255; if (!l) for (int t = tbl[c], i = 0; i < nr[t]; i++) if (b.bits >> (64 - rare[t][i].len) == rare[t][i].code) { l = rare[t][i].len; s = rare[t][i].sym; break; }
            if (!l || s > 16) { free(lut); free(prev < cur ? prev : cur); return BAD; } b.bits <<= l; b.n -= l;
            int df = 0; if (s == 16) df = -32768; else if (s) { df = (int)(b.bits >> (64 - s)); b.bits <<= s; b.n -= s; if (df < 1 << (s - 1)) df -= (1 << s) - 1; }
            int i = x * nc + c, a = x ? cur[i - nc] : 0, u = prev[i], q = x ? prev[i - nc] : 0, p;
            if (!y) p = x ? a : 1 << (prec - pt - 1); else if (!x) p = u; else switch (pred) { case 1: p = a; break; case 2: p = u; break; case 3: p = q; break; case 4: p = a + u - q; break; case 5: p = a + ((u - q) >> 1); break; case 6: p = u + ((a - q) >> 1); break; default: p = (a + u) >> 1; }
            cur[i] = (uint16_t)(p + df);
        }
        if (y < maxh) { int k = row < maxw ? row : maxw; if (pt) for (int i = 0; i < k; i++) out[(size_t)y * stride + i] = cur[i] << pt; else memcpy(out + (size_t)y * stride, cur, (size_t)k * 2); }
        uint16_t *z = prev; prev = cur; cur = z;
    }
    free(lut); free(prev < cur ? prev : cur); return 1;
}
typedef struct { const Tiff *t; size_t ifd; Dng *g; int tw, th, nx, ny, next, ok; Tag off, len; pthread_mutex_t mu; } Tiles;
static void *tile_worker(void *a) {
    Tiles *q = a;
    for (;;) {
        pthread_mutex_lock(&q->mu); int i = q->next++; pthread_mutex_unlock(&q->mu); if (i >= q->nx * q->ny) return 0;
        int x = i % q->nx * q->tw, y = i / q->nx * q->th, S = q->g->samples; size_t o = (size_t)tval(q->t, q->off.type, q->off.off + (size_t)i * TSZ[q->off.type]), n = (size_t)tval(q->t, q->len.type, q->len.off + (size_t)i * TSZ[q->len.type]);
        if (o + n > q->t->n || !ljpeg(q->t->d + o, n, q->g->px + ((size_t)y * q->g->w + x) * S, q->g->w * S, (q->g->w - x < q->tw ? q->g->w - x : q->tw) * S, q->g->h - y < q->th ? q->g->h - y : q->th)) q->ok = 0;
    }
}
static void read_opcodes(const Tiff *t, size_t ifd, Dng *g) {        // lens shading: GainMap opcodes, always big-endian
    Tag k; if (!tag_find(t, ifd, 51009, &k)) return; Tiff b = { t->d + k.off, k.count, 1 }; uint32_t n = t32(&b, 0); size_t p = 4;
    for (uint32_t i = 0; i < n && p + 16 <= b.n; i++) {
        uint32_t id = t32(&b, p), len = t32(&b, p + 12); size_t q = p + 16; p = q + len; if (id != 9 || q + 76 > b.n) continue;
        int top = t32(&b, q), left = t32(&b, q + 4), rp = t32(&b, q + 24), cp = t32(&b, q + 28), mv = t32(&b, q + 32), mh = t32(&b, q + 36), mp = t32(&b, q + 72);
        if (mv < 2 || mh < 2 || mv > 512 || mh > 512 || q + 76 + (size_t)mv * mh * mp * 4 > b.n) continue;
        g->gm_h = mv; g->gm_w = mh; for (int j = 0; j < 2; j++) { g->gm_step[j] = tval(&b, 12, q + 40 + 8 * j); g->gm_org[j] = tval(&b, 12, q + 56 + 8 * j); }
        for (int c = 0; c < 4; c++) if ((rp == 1 || (c >> 1) == (top & 1)) && (cp == 1 || (c & 1) == (left & 1))) { free(g->gain[c]); g->gain[c] = malloc((size_t)mv * mh * 4); for (int j = 0; j < mv * mh; j++) g->gain[c][j] = (float)tval(&b, 11, q + 76 + (size_t)j * mp * 4); }
    }
}
static int dng_parse(const uint8_t *d, size_t n, Dng *g, int threads) {
    memset(g, 0, sizeof *g); Tiff t = { d, n, n > 1 && d[0] == 'M' }; if (n < 64 || t16(&t, 2) != 42) { strcpy(g->err, "not a DNG file"); return 0; }
    size_t i0 = t32(&t, 4), raw = 0; double v[16]; size_t cand[17] = { i0 }; int nc = 1; Tag s; if (tag_find(&t, i0, 330, &s)) for (uint32_t i = 0; i < s.count && nc < 17; i++) cand[nc++] = (size_t)tval(&t, s.type, s.off + 4 * i);
    for (int i = 0; i < nc; i++) { int ph = (int)tag_num(&t, cand[i], 262, 0); if (ph == 32803 || ph == 34892) { raw = cand[i]; g->photometric = ph; break; } }
    if (!raw) { strcpy(g->err, "no RAW image in this file"); return 0; }
    g->w = (int)tag_num(&t, raw, 256, 0); g->h = (int)tag_num(&t, raw, 257, 0); g->bits = (int)tag_num(&t, raw, 258, 16); g->samples = (int)tag_num(&t, raw, 277, 1); int comp = (int)tag_num(&t, raw, 259, 1);
    g->linear = g->photometric == 34892 && g->samples == 3; if (!g->linear && (g->photometric != 32803 || g->samples != 1)) { strcpy(g->err, "unsupported kind of DNG"); return 0; }
    if (comp == 52546) { strcpy(g->err, "packed as JPEG XL, which this app cannot read yet"); return 0; }
    if (g->w < 64 || g->h < 64 || (int64_t)g->w * g->h > 260000000) { strcpy(g->err, "unsupported size"); return 0; }
    if (g->bits < 8 || g->bits > 16) { strcpy(g->err, "unsupported number of bits"); return 0; }
    if (g->linear) { g->cfa[0] = 0; g->cfa[1] = g->cfa[2] = 1; g->cfa[3] = 2; } else if (tag_nums(&t, raw, 33422, v, 4) == 4) for (int i = 0; i < 4; i++) g->cfa[i] = (int)v[i] & 3; else { strcpy(g->err, "unsupported colour filter"); return 0; }
    int nb = tag_nums(&t, raw, 50714, v, 4); for (int i = 0; i < 4; i++) g->black[i] = nb ? (float)v[nb == 4 ? i : nb == 3 ? g->cfa[i] : 0] : 0; g->white = (float)tag_num(&t, raw, 50717, (1 << g->bits) - 1);
    double *m[] = { g->cm1, g->cm2, g->cc1, g->cc2, g->fm1, g->fm2 }; int id[] = { 50721, 50722, 50723, 50724, 50964, 50965 }, got[6]; for (int i = 0; i < 6; i++) got[i] = tag_nums(&t, i0, id[i], m[i], 9) == 9;
    if (!got[0]) { strcpy(g->err, "no colour matrix"); return 0; } if (!got[1]) memcpy(g->cm2, g->cm1, sizeof g->cm1);
    for (int k = 2; k < 4; k++) if (!got[k]) for (int i = 0; i < 9; i++) m[k][i] = i % 4 == 0; g->has_fm = got[4]; if (!got[5]) memcpy(g->fm2, g->fm1, sizeof g->fm1);
    if (tag_nums(&t, i0, 50727, g->ab, 3) != 3) g->ab[0] = g->ab[1] = g->ab[2] = 1; if (tag_nums(&t, i0, 50728, g->neutral, 3) != 3 || !(g->neutral[0] > 0 && g->neutral[1] > 0 && g->neutral[2] > 0)) { g->neutral[0] = .5; g->neutral[1] = 1; g->neutral[2] = .6; }      // missing or 0/0: a typical sensor in daylight
    g->ill1 = (int)tag_num(&t, i0, 50778, 21); g->ill2 = (int)tag_num(&t, i0, 50779, 17); g->baseline_ev = tag_num(&t, i0, 50730, 0); g->orient = (int)tag_num(&t, i0, 274, 1);
    int nn = tag_nums(&t, raw, 51041, g->noise, 6); if (!nn) nn = tag_nums(&t, i0, 51041, g->noise, 6); if (nn == 2) for (int i = 2; i < 6; i++) g->noise[i] = g->noise[i & 1]; g->has_noise = nn >= 2;
    g->crop[2] = g->w; g->crop[3] = g->h; if (tag_nums(&t, raw, 50719, v, 2) == 2) { g->crop[0] = (int)v[0]; g->crop[1] = (int)v[1]; if (tag_nums(&t, raw, 50720, v, 2) == 2) { g->crop[2] = (int)v[0]; g->crop[3] = (int)v[1]; } }
    Tag a; char *txt[] = { g->make, g->model }; int tid[] = { 271, 272 }; for (int i = 0; i < 2; i++) if (tag_find(&t, i0, tid[i], &a)) { int k = a.count < 63 ? a.count : 63; memcpy(txt[i], d + a.off, k); }
    size_t ex = (size_t)tag_num(&t, i0, 34665, 0); if (!ex) ex = i0;      // Android's own DNG writer keeps these in the main directory
    { g->exposure = tag_num(&t, ex, 33434, 0); g->fnumber = tag_num(&t, ex, 33437, 0); g->focal = tag_num(&t, ex, 37386, 0); g->iso = (int)tag_num(&t, ex, 34855, 0); if (tag_find(&t, ex, 36867, &a)) memcpy(g->datetime, d + a.off, a.count < 23 ? a.count : 23); }
    size_t gp = (size_t)tag_num(&t, i0, 34853, 0); if (gp && tag_nums(&t, gp, 2, v, 3) == 3 && tag_nums(&t, gp, 4, v + 3, 3) == 3) {      // where the photo was taken: degrees, minutes, seconds
        g->has_gps = 1; for (int k = 0; k < 2; k++) { g->gps[k] = v[3 * k] + v[3 * k + 1] / 60 + v[3 * k + 2] / 3600; if (tag_find(&t, gp, 1 + 2 * k, &a) && (d[a.off] == 'S' || d[a.off] == 'W')) g->gps[k] = -g->gps[k]; }
        if (tag_nums(&t, gp, 6, v, 1) == 1) { g->has_gps = 2; g->gps[2] = tag_num(&t, gp, 5, 0) == 1 ? -v[0] : v[0]; } }
    read_opcodes(&t, raw, g); const int S = g->samples;
    g->stride = g->w * S; g->own = g->px = malloc((size_t)g->w * g->h * S * 2 + 64); if (!g->px) { strcpy(g->err, "out of memory"); return 0; }
    if (comp == 7) {
        Tiles q = { &t, raw, g, g->w, g->h, 1, 1, 0, 1 }; int tl = tag_find(&t, raw, 324, &q.off) && tag_find(&t, raw, 325, &q.len);
        if (tl) { q.tw = (int)tag_num(&t, raw, 322, g->w); q.th = (int)tag_num(&t, raw, 323, g->h); } else { tag_find(&t, raw, 273, &q.off); tag_find(&t, raw, 279, &q.len); q.th = (int)tag_num(&t, raw, 278, g->h); }
        if (q.tw < 1 || q.th < 1 || q.tw > 100000 || q.th > 100000) { strcpy(g->err, "damaged file"); return 0; }
        q.nx = (g->w + q.tw - 1) / q.tw; q.ny = (g->h + q.th - 1) / q.th; if ((int)q.off.count < q.nx * q.ny || (int)q.len.count < q.nx * q.ny) { strcpy(g->err, "damaged file"); return 0; }
        pthread_mutex_init(&q.mu, 0); pthread_t th[16]; if (threads > 16) threads = 16; if (threads < 1) threads = 1; for (int i = 1; i < threads; i++) pthread_create(&th[i], 0, tile_worker, &q); tile_worker(&q); for (int i = 1; i < threads; i++) pthread_join(th[i], 0);
        if (!q.ok) { strcpy(g->err, "damaged lossless JPEG data"); return 0; }
    } else if (comp == 1) {
        Tag o, l; if (!tag_find(&t, raw, 273, &o)) { strcpy(g->err, "no image data"); return 0; } int rows = (int)tag_num(&t, raw, 278, g->h); if (rows < 1) rows = g->h; size_t rb = ((size_t)g->w * S * g->bits + 7) / 8; (void)l;
        for (int y = 0; y < g->h; y++) {
            size_t p = (size_t)tval(&t, o.type, o.off + (size_t)(y / rows) * TSZ[o.type]) + rb * (y % rows); uint16_t *r = g->px + (size_t)y * g->stride; if (y / rows >= (int)o.count || p + rb > n) { strcpy(g->err, "file is cut short"); return 0; }
            if (g->bits == 16 && !t.be) memcpy(r, d + p, rb);
            else if (g->bits == 16) for (int x = 0; x < g->w * S; x++) r[x] = (uint16_t)t16(&t, p + 2 * x);
            else { uint32_t acc = 0; int k = 0; const uint8_t *q = d + p; for (int x = 0; x < g->w * S; x++) { while (k < g->bits) { acc = acc << 8 | *q++; k += 8; } r[x] = (uint16_t)(acc >> (k - g->bits) & ((1u << g->bits) - 1)); k -= g->bits; } }
        }
    } else { strcpy(g->err, "unsupported RAW compression"); return 0; }
    if (g->linear) while ((int64_t)g->w * g->h > DNG_MOST) {               // 50 MP files: the engine works at 12 to 16 MP, so four pixels become one
        int w = g->w / 2, h = g->h / 2; for (int y = 0; y < h; y++) { const uint16_t *p = g->px + (size_t)(2 * y) * g->stride, *q = p + g->stride; uint16_t *r = g->px + (size_t)y * w * 3; for (int x = 0; x < w * 3; x++) { int i = x / 3 * 6 + x % 3; r[x] = (uint16_t)((p[i] + p[i + 3] + q[i] + q[i + 3] + 2) >> 2); } }
        g->w = w; g->h = h; g->stride = w * 3; for (int i = 0; i < 4; i++) g->crop[i] /= 2; }
    // a mosaic of 48 or 50 MP, as some phones hand out: four pixels of one colour become one. Their sum keeps what a mean would round away
    else while ((int64_t)g->w * g->h > DNG_MOST) {
        const int w = g->w / 4 * 2, h = g->h / 4 * 2, k = g->white * 4 <= 65535 ? 4 : 1; for (int y = 0; y < h; y++) { const uint16_t *p = g->px + (size_t)(y / 2 * 4 + y % 2) * g->stride, *q = p + 2 * g->stride; uint16_t *r = g->px + (size_t)y * w; for (int x = 0; x < w; x++) { const int i = x / 2 * 4 + x % 2, s = p[i] + p[i + 2] + q[i] + q[i + 2]; r[x] = (uint16_t)(k == 4 ? s : (s + 2) >> 2); } }
        g->w = w; g->h = h; g->stride = w; for (int i = 0; i < 4; i++) { g->crop[i] /= 2; g->black[i] *= k; } g->white *= k; for (int i = 0; i < 6; i++) g->noise[i] /= 4; }
    g->frame = g->w > g->h ? g->w : g->h; return 1;
}
static void dng_free(Dng *g) { free(g->own); for (int i = 0; i < 4; i++) free(g->gain[i]); memset(g, 0, sizeof *g); }
