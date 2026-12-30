// The photo engine: RAW file in, developed photo out.
//   film_open     once per app start
//   film_load     once per photo: RAW file -> clean camera colour, kept on the GPU
//   film_use      the same for a photo that is already in memory, in full quality or as a quick smaller version for screens
//   film_filter   once per photo, only with a filter in front of the lens: where is the light polarised?
//   film_develop  once per look: film, print, and either screen pixels or a JPEG file; can be repeated for edits
#pragma once
#include <unistd.h>
#ifdef __ARM_NEON
#include <arm_neon.h>
#endif
#include "vk.h"
#include "dng.h"
#include "jpeg.h"
#include "polar.h"
#include "measure.h"
#include "maker.h"

typedef struct {
    float exposure, scan;         // stops: more light on the film; brighter print
    float kelvin;                 // 0 = the photo's own white balance, otherwise the light treated as neutral
    float mood;                   // with kelvin 0: how much of the light's own colour stays. 0 = neutral, 1 = as this film sees it without a filter
    float grain;                  // 0 = off, 1 = as Kodak measured it on real film, 2.8 = our bold default
    float punch;                  // 0 = natural print, 1 = deep blacks and rich colour
    float halation, clean;        // 1 = normal, 0 = off. clean = sensor-noise filter
    int auto_exposure;            // 0 = as the photo was exposed, 1 = measured, 2 = `meter` was measured when the photo was taken
    float meter;                  // stops, as log2 of film_meter's result
    int rebuild;                  // 1 = rebuild burnt-out highlights, 0 = leave them as recorded: bright skies drift to cyan and pink
    int quality, seed;
    int filter, where;            // filter in front of the lens (polar.h), and what it works on
    float turn, body, amount, move[2];      // its angle in degrees; plastic: thickness, 1 = as in the video, two-colour: how much of its own tint stays; strength; how far the pattern is moved, in parts of the upright picture
} FilmSettings;
#define GLOW_N 64
#define GLOW_STEP 28.0            // um between the points of a film's glow pattern
typedef struct FilmStock {
    char name[40]; int mono, light, plain, tinted; FilmSettings defaults;      // plain: read the camera through its colour matrix only, without the forward matrix
    float xyz2exp[9], coupler[9], halation[3], cloud[3], per_stop[3], range[4], overlap[9], fog[3], burnt[4], lamp, sky, glow[GLOW_N][3]; int nt, ln, np; float *pitch, *across, *down; const uint16_t *curve16, *look16; float two[5][2][9]; Img curves, look, rainbow;
    int recipe, layers, waves; float width, to[6], couple[36]; const float *spec; void *file; struct FilmStock *more;     // films made by maker.h: number of layers, width of the picture on the film in mm, range of the print table, how layers hold each other back; with more than three layers light and dyes by wavelength, and layers 4 to 6 as a film of their own
         // the tables once for the graphics chip and once for film_grey
} FilmStock;
typedef struct { double read, upload, front, film, pack, total; } FilmTimes;

// Must match shaders/params.glsl
typedef struct { int32_t size[4]; float black[4], scale[4], clip[4], ns[4], no[4], gain[4], cam[3][4], coupler[3][4], glow[4], curve[4], look[4], cloud[3][4], across[10][4], down[10][4], shift[4], grain[4], overlap[3][4], burnt[4]; int32_t source[4]; float filter_all[3][4], filter_part[3][4], filter_place[4], filter_delay[2][4], filter_turn[4], filter_base[4], filter_map[4]; int32_t filter_grid[4]; float filter_white[4], missed[4], lost[4]; } Params;
enum { S_RAW, S_GREEN, S_REDBLUE, S_EXPOSE, S_CALMFIND, S_CALMWIDE1, S_CALMWIDE2, S_CALMWIDE3, S_CALMWIDE4, S_CALM, S_SURVEY, S_FILTER, S_GLOWDOWN, S_GLOWROW, S_GLOW, S_EMULSION, S_FILTER2, S_GLOWDOWN2, S_GLOWROW2, S_GLOW2, S_EMULSION2, S_INHIBIT, S_INHIBIT2, S_PRINT, S_PRINTN, S_DCT, S_HALF, S_BIN, S_LINEAR, S_FINE, S_FINEN, S_PROBE, S_COUNT };
static const char *STEP[S_COUNT] = { "raw", "green", "redblue", "expose", "calmfind", "calmwide", "calmwide", "calmwide", "calmwide", "calm", "survey", "filter", "glowdown", "glowrow", "glow", "emulsion", "filter", "glowdown", "glowrow", "glow", "emulsion", "inhibit", "inhibit", "print", "printn", "dct", "raw", "bin", "linear", "print", "printn", "print" };
typedef struct { int32_t waves[4]; float from[4], over[4], couple[12][4], grain[4], cloud[3][4], shift[4], lost[4], light[2][MAKER_NODES / 4][9][4]; } MixHead;      // must match shaders/printn.comp
#define RING 24                   // reach of the glow, in cells of 8 sensor pixels; RING and PAIRS must match shaders/params.glsl
#define PAIRS 5                   // the glow pattern as a sum of this many products "across times down"
#define RAINBOW 768               // entries of the plastic's table, delays of 0 to 4800 nm; must match film/optics.py and shaders/filter.comp
#define TINT 16                   // sensor pixels per cell of the map of light colours beside burnt-out areas; must match shaders/repair.glsl
#define WORKERS 5                 // the S23 Ultra has 1 + 4 fast cores, the S22 has 1 + 3; more threads only add waiting

typedef struct {
    Vk v; char dir[400]; void *spv[S_COUNT]; size_t spn[S_COUNT]; Pass pass[S_COUNT]; VkCommandBuffer cb; int w, h, bin, rebuilt, tile; float cleaned; double ring_pix; const FilmStock *bound, *ring_of, *ring2_of;
    Buf par2, ring2, film2, inhib2, mix, par, raw, light, front, cells, map, film, small, rows, halo, inhib, px, coef, quant, ring, aid, tint; Img shade; Dng own; const Dng *dng; double noise[6], missed[3]; float cam2xyz[9], ae[2], kelvin, neutral[3], spot[4]; uint8_t *icc; size_t icc_n; Bind guide, by, gd, ot;
    int tint_grey; int live, filtered, map_ok, keep_map, map_where, map_grid[2], map_cell, map_kind; float map_at[2], map_base[2], map_white[3], sky; signed char *brush; int brush_size[2], map_old_n; float *map_old; int8_t *measured; int measured_size[2]; float measured_turn[2];      // live = viewfinder; is a filter in the chain now; the map of polarised light: valid, made for, cells, 1 = measured, its corner in the photo, angle of the base picture
} Film;

static void mat3(const double *a, const double *b, double *o) { double t[9]; for (int i = 0; i < 9; i++) t[i] = a[i / 3 * 3] * b[i % 3] + a[i / 3 * 3 + 1] * b[i % 3 + 3] + a[i / 3 * 3 + 2] * b[i % 3 + 6]; memcpy(o, t, sizeof t); }
static void vec3m(const double *m, const double *v, double *o) { double t[3]; for (int i = 0; i < 3; i++) t[i] = m[3 * i] * v[0] + m[3 * i + 1] * v[1] + m[3 * i + 2] * v[2]; memcpy(o, t, sizeof t); }
static void inv3(const double *m, double *o) {
    double a = m[4] * m[8] - m[5] * m[7], b = m[5] * m[6] - m[3] * m[8], c = m[3] * m[7] - m[4] * m[6], d = 1 / (m[0] * a + m[1] * b + m[2] * c);
    double t[9] = { a * d, (m[2] * m[7] - m[1] * m[8]) * d, (m[1] * m[5] - m[2] * m[4]) * d, b * d, (m[0] * m[8] - m[2] * m[6]) * d, (m[2] * m[3] - m[0] * m[5]) * d, c * d, (m[1] * m[6] - m[0] * m[7]) * d, (m[0] * m[4] - m[1] * m[3]) * d }; memcpy(o, t, sizeof t);
}
static double lamp_kelvin(int code) { switch (code) { case 17: case 3: return 2856; case 24: return 3200; case 21: return 6504; case 23: return 5003; case 20: case 1: case 9: return 5503; case 2: return 4200; case 22: return 7504; } return 6504; }
static void kelvin_xyz(double T, double *w) {                               // white point of light with colour temperature T (blackbody below 4000 K, daylight above)
    double x, y; if (T < 4000) { x = -0.2661239e9 / (T * T * T) - 0.2343589e6 / (T * T) + 0.8776956e3 / T + 0.179910; y = T < 2222 ? -1.1063814 * x * x * x - 1.34811020 * x * x + 2.18555832 * x - 0.20219683 : -0.9549476 * x * x * x - 1.37418593 * x * x + 2.09137015 * x - 0.16748867; }
    else { x = T <= 7000 ? -4.6070e9 / (T * T * T) + 2.9678e6 / (T * T) + 0.09911e3 / T + 0.244063 : -2.0064e9 / (T * T * T) + 1.9018e6 / (T * T) + 0.24748e3 / T + 0.237040; y = -3 * x * x + 2.87 * x - 0.275; }
    w[0] = x / y; w[1] = 1; w[2] = (1 - x - y) / y;
}

// White balance and camera -> XYZ (D50) after the DNG specification, chapter 6. Faulty calibration tags are detected and ignored.
static void film_colour(Film *f, const FilmSettings *o, const FilmStock *s) {      // s = 0 while no film is chosen yet
    double film_kelvin = s ? s->light : 0;
    double want_kelvin = o->kelvin;
    const Dng *g = f->dng; double t1 = lamp_kelvin(g->ill1), t2 = lamp_kelvin(g->ill2), I[9] = { 1,0,0,0,1,0,0,0,1 }, AB[9] = { g->ab[0],0,0,0,g->ab[1],0,0,0,g->ab[2] }, c1[9], c2[9], n[3] = { g->neutral[0], g->neutral[1], g->neutral[2] }; memcpy(c1, g->cc1, sizeof c1); memcpy(c2, g->cc2, sizeof c2);
    double miss[2]; for (int k = 0; k < 2; k++) {                           // distance of the photo's white point from the line between both reference lights
        double w1[3], w2[3], m[9], a[3], b[3], q[3]; kelvin_xyz(t1, w1); kelvin_xyz(t2, w2); mat3(k ? I : c1, g->cm1, m); vec3m(m, w1, a); mat3(k ? I : c2, g->cm2, m); vec3m(m, w2, b); double num = 0, den = 0, s = 0;
        double a1 = a[1], b1 = b[1]; for (int i = 0; i < 3; i++) { a[i] = log(fmax(g->ab[i] * a[i] / a1, 1e-3)); b[i] = log(fmax(g->ab[i] * b[i] / b1, 1e-3)); q[i] = log(fmax(n[i] / n[1], 1e-3)); num += (q[i] - a[i]) * (b[i] - a[i]); den += (b[i] - a[i]) * (b[i] - a[i]); }
        double u = den > 1e-9 ? fmin(1, fmax(0, num / den)) : 0; for (int i = 0; i < 3; i++) { double e = q[i] - a[i] - u * (b[i] - a[i]); s += e * e; } miss[k] = sqrt(s);
    }
    if (miss[0] > miss[1] + .05) { memcpy(c1, I, sizeof I); memcpy(c2, I, sizeof I); }
    double T = want_kelvin > 0 ? want_kelvin : 5000, CM[9], CC[9], X[3], M[9], t[9]; if (want_kelvin > 0) kelvin_xyz(T, X);
    for (int k = 0; k < 40; k++) {
        double u = fabs(1 / t1 - 1 / t2) < 1e-9 ? 1 : fmin(1, fmax(0, (1 / T - 1 / t2) / (1 / t1 - 1 / t2))); for (int i = 0; i < 9; i++) { CM[i] = u * g->cm1[i] + (1 - u) * g->cm2[i]; CC[i] = u * c1[i] + (1 - u) * c2[i]; } mat3(AB, CC, CC); mat3(CC, CM, M);
        if (want_kelvin > 0) { vec3m(M, X, n); double m = fmax(n[0], fmax(n[1], n[2])); for (int i = 0; i < 3; i++) n[i] = fmax(n[i] / m, .02); break; }
        inv3(M, t); vec3m(t, n, X); double s = X[0] + X[1] + X[2], x = X[0] / s, y = X[1] / s, c = (x - .3320) / (.1858 - y), N = fmin(15000, fmax(1800, 449 * c * c * c + 3525 * c * c + 6823.3 * c + 5520.33)); if (fabs(N - T) < .5) { T = N; break; } T = N;
    }
    if (want_kelvin <= 0 && o->mood > 0 && film_kelvin > 0) {               // film has no automatic white balance: let part of the light's colour through. The photo's own green or pink tint is still removed, unless the film is meant for uncorrected neon light (tinted): then as much of it stays
        double K = 1 / (1 / T + o->mood * (1 / film_kelvin - 1 / T)), a[3], b[3], x[3], m = 0, n1 = n[1]; kelvin_xyz(T, x); vec3m(M, x, a); kelvin_xyz(K, x); vec3m(M, x, b); for (int i = 0; i < 3; i++) { double tint = s->tinted ? pow(a[i] / a[1] / (n[i] / n1), o->mood) : 1; n[i] *= b[i] / a[i] * tint; m = fmax(m, n[i]); } for (int i = 0; i < 3; i++) n[i] = fmax(n[i] / m, .02); inv3(M, t); vec3m(t, n, X);
    }
    if (g->has_fm && !(s && s->plain)) {
        double u = fabs(1 / t1 - 1 / t2) < 1e-9 ? 1 : fmin(1, fmax(0, (1 / T - 1 / t2) / (1 / t1 - 1 / t2))), F[9], ref[3]; for (int i = 0; i < 9; i++) F[i] = u * g->fm1[i] + (1 - u) * g->fm2[i];
        inv3(CC, t); vec3m(t, n, ref); double D[9] = { 1 / ref[0],0,0,0,1 / ref[1],0,0,0,1 / ref[2] }; mat3(F, D, F); mat3(F, t, M);
    } else {
        static const double BR[9] = { .8951,.2664,-.1614,-.7502,1.7135,.0367,.0389,-.0685,1.0296 }, D50[3] = { .9642, 1, .8251 }; double a[3], b[3], bi[9], w[3] = { X[0] / X[1], 1, X[2] / X[1] }; vec3m(BR, w, a); vec3m(BR, D50, b);
        double D[9] = { b[0] / a[0],0,0,0,b[1] / a[1],0,0,0,b[2] / a[2] }; inv3(BR, bi); mat3(bi, D, M); mat3(M, BR, M); mat3(CC, CM, t); inv3(t, t); mat3(M, t, M);
    }
    // The GPU already divided by the photo's own neutral, so include that here; white must give Y = 1.
    double W[9] = { g->neutral[0],0,0,0,g->neutral[1],0,0,0,g->neutral[2] }, y; mat3(M, W, M); vec3m(M, (double[3]){ n[0] / g->neutral[0], n[1] / g->neutral[1], n[2] / g->neutral[2] }, X); y = X[1]; for (int i = 0; i < 9; i++) f->cam2xyz[i] = (float)(M[i] / y);
    f->kelvin = (float)T; for (int i = 0; i < 3; i++) f->neutral[i] = (float)n[i];
}

// Reinhard's key estimate from a 1-in-256 sample: how far to open up so that this scene's middle lands on middle grey.
static void film_meter(Film *f) {                                           // f->spot limits it to a part of the picture (x, y, width, height from 0 to 1). A negative height: centre-weighted, that part counts 75 %, all the rest together 25 %, as in Nikon's cameras
    const Dng *g = f->dng; double hist[512] = { 0 }, n = 0, sum = 0, inside = 1, outside = 1; int x0 = 0, y0 = 0, x1 = g->w - 1, y1 = g->h - 1, st = 32;
    if (f->spot[2] > 0 && f->spot[3] < 0) { const double a = -f->spot[2] * f->spot[3]; inside = .75 / a; outside = .25 / (1 - a); }
    else if (f->spot[2] > 0) { x0 = (int)(f->spot[0] * g->w) & ~1; y0 = (int)(f->spot[1] * g->h) & ~1; int a = x0 + (int)(f->spot[2] * g->w), b = y0 + (int)(f->spot[3] * g->h); x0 = x0 < 0 ? 0 : x0; y0 = y0 < 0 ? 0 : y0; if (a < x1) x1 = a; if (b < y1) y1 = b; st = ((x1 - x0) / 64 + 1) * 2; if (st > 32) st = 32; if (x1 <= x0 || y1 <= y0) { x0 = y0 = 0; x1 = g->w - 1; y1 = g->h - 1; st = 32; } }
    for (int y = y0; y < y1; y += st) for (int x = x0; x < x1; x += st) {
        double s[3] = { 0 }, c[3] = { 0 }; int k = -1;
        if (g->gm_w) { int a = (int)(((double)y / g->h - g->gm_org[0]) / g->gm_step[0] + .5), b = (int)(((double)x / g->w - g->gm_org[1]) / g->gm_step[1] + .5); a = a < 0 ? 0 : a >= g->gm_h ? g->gm_h - 1 : a; b = b < 0 ? 0 : b >= g->gm_w ? g->gm_w - 1 : b; k = a * g->gm_w + b; }
        for (int i = 0; i < 4; i++) { double v = (g->px[g->linear ? (size_t)y * g->stride + x * 3 + g->cfa[i] : (size_t)(y + (i >> 1)) * g->stride + x + (i & 1)] - g->black[i]) / (g->white - g->black[i]); if (k >= 0 && g->gain[i]) v *= g->gain[i][k]; s[g->cfa[i]] += v; c[g->cfa[i]]++; }
        double Y = 0; for (int i = 0; i < 3; i++) Y += f->cam2xyz[3 + i] * s[i] / c[i] / g->neutral[i]; double L = log2(fmax(Y, 1.0 / 4096)), u = (double)x / g->w - f->spot[0], v = (double)y / g->h - f->spot[1], w = u >= 0 && u < f->spot[2] && v >= 0 && v < -f->spot[3] ? inside : outside; sum += w * L; n += w; int b = (int)((L + 12) * 32); hist[b < 0 ? 0 : b > 511 ? 511 : b] += w;
    }
    double lo = -12, hi = 0, av = sum / n, k = 0; for (int i = 0; i < 512; i++) { const double a = k; k += hist[i]; if (a <= floor(n / 100) && k > floor(n / 100)) lo = i / 32.0 - 12; if (a <= floor(n * 99 / 100) && k > floor(n * 99 / 100)) hi = i / 32.0 - 12; }
    double spread = fmax(hi - lo, 1); double ae = .18 * pow(4, fmax(-1, fmin(1, (2 * av - lo - hi) / spread))) / pow(2, av);
    double over = hi + log2(ae / .18) - 3.2; if (over > 0) ae *= pow(2, -fmin(.6, .5 * over));   // the print holds detail up to about 3 stops above middle grey: back off when highlights exceed that, by 0.6 stops at most
    f->ae[0] = (float)ae; f->ae[1] = (float)av;
}

static int cmp_f(const void *a, const void *b) { float x = *(const float *)a, y = *(const float *)b; return (x > y) - (x < y); }
// ---- sensors that cut off everything below black ----
// In a dark place half of the noise lies below black. A phone that stores 0 for all of it (dng_cut) leaves the other half: the mean is 0.4 times the noise instead of 0, and white
// balance makes blue three times and red one and a half times as strong. So nights had a purple veil. How mean and spread of such noise follow from the true value, t times
// the noise, is exact (a normal distribution cut at 0), so both can be turned back.
static double cut_mean(double t) { return .39894228 * exp(-t * t / 2) + t * .5 * erfc(-t * M_SQRT1_2); }
static double cut_spread(double t) { double h = cut_mean(t); return (1 + t * t) * .5 * erfc(-t * M_SQRT1_2) + t * .39894228 * exp(-t * t / 2) - h * h; }
// From mean m and variance v of a dark spot to its true value, and v to the variance of the whole noise.
static double film_uncut(double m, double *v) { double lo = -4, hi = 6, r = m * m / fmax(*v, 1e-30); if (m > 5 * sqrt(*v)) return m; for (int i = 0; i < 40; i++) { double t = (lo + hi) / 2, h = cut_mean(t); if (h * h / cut_spread(t) > r) hi = t; else lo = t; } *v /= cut_spread(lo); return lo * sqrt(*v); }
// What has to be taken off a mean of r times the noise: r - t, to 0.013. The noise itself depends on the true value, so it is found in two steps (cut_off). The same formula stands in shaders/common.glsl.
static inline float cut_excess(float r) { float s = sqrtf(r > .02f ? r : .02f); return expf(.96483f + s * (-3.3484f + s * (1.3446f + s * (-1.145f - s * .10987f)))); }
static inline float cut_off(float mean, float S, float O) { float sd = sqrtf(O), x = mean - sd * cut_excess(mean / sd); sd = sqrtf(S * (x > 0 ? x : 0) + O); return sd * cut_excess(mean / sd); }
// The read noise of such a sensor. Its phone states 0. Measured on the S22's three back cameras at seven ISOs each: 1.5 steps plus 1.4 electrons, right to 15 %; the strength of the
// light noise says how many steps an electron makes.
static double cut_read(double S, double steps) { double a = (1.5 + 1.4 * S * steps) / steps; return a * a; }

// Sensor noise = S * light + O (black = 0, full = 1), as far as the photo itself shows it. In small blocks, second differences between pixels of one colour hold
// nothing but noise where the picture is smooth, so for every brightness the calmest tenth of the blocks counts. Texture can only make the result too high.
// Returns 0 if the photo offers too little, 2 if the read noise comes from places so dark that a sensor cut them off, which is as good as a measurement. Twin of `measure` in tests/evidence_noise_measure.py.
static int film_see_noise(const Dng *g, double *S, double *O, double each[3]) {      // each: read noise of red, green and blue where the dark tells it; the S22's green is up to 15 % noisier
    if (g->linear) return 0; const int cut = dng_cut(g->black, g->white);
    enum { CLS = 26, MAX = 1200 }; float (*var)[MAX] = malloc(2 * (CLS + 1) * MAX * sizeof(float)), (*lev)[MAX] = var + CLS + 1; if (!var) return 0; int n[CLS + 1] = { 0 }, seen[CLS + 1] = { 0 }; uint8_t hue[MAX]; int bw = g->w / 20, bh = g->h / 16; float k = 1.f / (g->white - g->black[0]);
    for (int i = 0; i < bw * bh; i++) {                                     // blocks of 8 x 10 pixels of one colour; every one has a turn for one of the four colour positions
        int by = i / bw, bx = i % bw, c = (bx + 2 * by + by / 2) & 3; if ((bx + by) % 3) continue; const uint16_t *p = g->px + ((size_t)by * 16 + (c >> 1)) * g->stride + bx * 20 + (c & 1); float m = 0, v = 0; int none = 0;
        for (int y = 0; y < 8; y++, p += 2 * g->stride) { for (int x = 0; x < 10; x++) { m += p[2 * x]; none += p[2 * x] == 0; } for (int x = 0; x < 8; x++) { float d = (float)p[2 * x] - 2.f * p[2 * x + 2] + p[2 * x + 4]; v += d * d; } }
        m = (m / 80 - g->black[c]) * k; if (m > .85f) continue; int q = (int)floorf(log2f(fmaxf(m, 1 / 4096.f)) * 2) + CLS - 1; if (cut && none >= 20) { q = CLS; v = 0; p -= 16 * g->stride; float mean = m / k + g->black[c]; for (int y = 0; y < 8; y++, p += 2 * g->stride) for (int x = 0; x < 10; x++) v += (p[2 * x] - mean) * (p[2 * x] - mean); v *= 64 * 6 / 79.f; }      // spread around the mean: neighbours are alike on some sensors, so differences between them show 15 % too little
        if (q < 0 || q > CLS) continue; int at = n[q] < MAX ? n[q]++ : (int)((seen[q] * 2654435761u) % MAX); seen[q]++; var[q][at] = v * k * k / (64 * 6); lev[q][at] = m; if (q == CLS) hue[at] = (uint8_t)g->cfa[c];
    }
    double L[CLS + 1], V[CLS + 1], best = 1e30; int m = 0, dark = cut && n[CLS] >= 100;
    // the dark places of a sensor that cut off everything below black: a quarter or more of their pixels are 0. All of them together tell the read noise, right to 10 % on the S22 (tests/check_black.py)
    double at3[3] = { 0 }; each[0] = each[1] = each[2] = 0;
    if (dark) { int k = n[CLS]; for (int i = 0; i < k; i++) { double v = var[CLS][i], l = film_uncut(lev[CLS][i], &v); var[CLS][i] = (float)v; lev[CLS][i] = (float)l; }
        for (int c = 0; c < 3; c++) { float one[MAX], two[MAX]; int z = 0; for (int i = 0; i < k; i++) if (hue[i] == c) { one[z] = var[CLS][i]; two[z++] = lev[CLS][i]; } if (z >= 25) { qsort(one, z, 4, cmp_f); qsort(two, z, 4, cmp_f); each[c] = one[z / 2]; at3[c] = fmax(two[z / 2], 0); } }
        qsort(var[CLS], k, 4, cmp_f); qsort(lev[CLS], k, 4, cmp_f); V[0] = var[CLS][k / 2]; L[0] = fmax(lev[CLS][k / 2], 0); m = 1; }
    for (int q = 0; q < CLS; q++) if (n[q] >= 100) { qsort(var[q], n[q], 4, cmp_f); qsort(lev[q], n[q], 4, cmp_f); double l = lev[q][n[q] / 2], v = var[q][n[q] / 10] / .711; if (cut) l = film_uncut(l, &v); if (dark && (v < V[0] || l < 2 * sqrt(V[0]))) continue; L[m] = l; V[m++] = v; }      // .711: what the calmest tenth of pure noise shows
    free(var); if (m < 3) { if (dark) { *S = 1; *O = V[0]; for (int c = 0; c < 3; c++) if (each[c] <= 0) each[c] = V[0]; } return dark * 2; }      // nothing but darkness: no word about light noise
    for (int i = 0; i < (dark ? 1 : m); i++) for (int j = i + 1; j < m; j++) {           // the line through two classes that the others lie on or above
        double s = (V[j] - V[i]) / (L[j] - L[i]), o = V[i] - s * L[i], cost = 0; if (s <= 0) { s = 0; o = fmin(V[i], V[j]); } else if (o < 0) { s = V[i] / L[i]; o = 0; }
        for (int q = 0; q < m; q++) { double e = log(V[q] / (s * L[q] + o + 1e-15)); cost += e > 0 ? fmin(e, 1) : -6 * e; } if (cost < best) { best = cost; *S = s; *O = o; }
    }
    for (int c = 0; c < 3; c++) each[c] = dark && each[c] > 0 ? fmax(each[c] - *S * at3[c], each[c] / 2) : *O;      // without the little light there is
    return dark ? 2 : 1;
}
// What the lenses of the two phones really do, measured from equal frames of a scene that holds still (results/evidence/phones.txt): light noise per ISO (0: what the phone states is right)
// and read noise, base + slope x ISO in steps of the sensor. Beyond ISO "top" a RAW frame does not change any more, whatever the phone states. The S23 Ultra's own figures are wrong
// in both directions: for its main lens 1.7e-4 too much, at ISO 50 that is 20 times the truth, for its tele lenses 3 times too little, and hardly any read noise. Front lens: from one photo.
static int film_known(const char *model, double focal, double iso, double steps, double *S, double *O) {
    static const struct { const char *model; double focal, top, S, base, slope; } LENS[] = {
        { "SM-S918", 6.3, 6475, 1.77e-7, .48, 3.73e-4 }, { "SM-S918", 2.2, 400, 2.6e-6, .43, 4.65e-3 }, { "SM-S918", 7.9, 400, 4.6e-6, .42, 6.33e-3 }, { "SM-S918", 27.2, 400, 3.7e-6, .40, 5.5e-3 }, { "SM-S918", 3.3, 800, 1.9e-6, .4, 4e-3 },
        { "SM-S901", 5.4, 3200, 0, 1.6, 3.5e-3 }, { "SM-S901", 7.0, 3200, 0, 1.1, 9.8e-3 }, { "SM-S901", 2.2, 3200, 0, 1.1, 4.6e-3 } };
    for (size_t i = 0; i < sizeof LENS / sizeof *LENS; i++) if (!strncmp(model, LENS[i].model, strlen(LENS[i].model)) && fabs(focal - LENS[i].focal) < .2) { double z = fmin(iso, LENS[i].top), r = (LENS[i].base + LENS[i].slope * z) / steps; if (LENS[i].S > 0) *S = LENS[i].S * z; *O = r * r; return 1; }
    return 0;
}
// Phones that cut off black also miss it a little, each colour differently: the S22 takes off up to 0.9 steps too much with its 3x lens, and up to 0.2 steps too little of red with the main
// lens. That is far below the noise, but it colours large dark areas, in photos merged from many frames most of all. The darkest places of a photo tell: nothing is darker than black, and
// light that is nearly black should have no colour of its own. Of 16 x 12 places the darkest twelfth of the dark ones counts. In a single frame the share of zeros and the mean tell the light there (every value
// below half a step became 0), in a merged photo the mean alone. The more light there is after all, the more likely its colour is real (colours
// commonly differ from grey by 40 %) and the less is corrected; never more than was ever measured (results/evidence/phones.txt).
// The darkest places are picked by one half of the pixels and measured by the other, and the other way round: measured by the same ones, chance would always make them too dark.
// rows: every how many rows two are read. miss: what has to be added, in the file's own units, for red, green and blue.
typedef struct { float all, v[2][3]; } DarkPlace;
static int dark_order(const void *a, const void *b) { float x = ((const DarkPlace *)a)->all, y = ((const DarkPlace *)b)->all; return (x > y) - (x < y); }
static void film_black(const Dng *g, int rows, double miss[3]) {
    enum { TX = 16, TY = 12 }; DarkPlace d[TX * TY]; int n = 0; double doubt[3] = { 0 }; miss[0] = miss[1] = miss[2] = 0; const int many = dng_ours(g), tw = g->w / TX & ~1, th = g->h / TY & ~1; const double unit = many ? 16 : 1, amp = fmax(1, g->iso / 640.);
    for (int t = 0; t < TX * TY; t++) { DarkPlace q = { 0 }; int ok = 1;
        for (int half = 0; half < 2 && ok; half++) { long sum[3] = { 0 }, zero[3] = { 0 }, all[3] = { 0 };
            for (int y = half * rows; y + 1 < th; y += 2 * rows) for (int b = 0; b < 2; b++) for (int a = 0; a < 2; a++) { const uint16_t *p = g->px + (size_t)(t / TX * th + y + b) * g->stride + t % TX * tw + a; const int c = g->cfa[b * 2 + a]; long s = 0, z = 0; for (int x = 0; x < tw; x += 2) { s += p[x]; z += p[x] == 0; } sum[c] += s; zero[c] += z; all[c] += tw / 2; }
            for (int c = 0; c < 3 && ok; c++) { if (!all[c]) return; double m = (double)sum[c] / all[c]; if (many) { q.v[half][c] = (float)((m - g->black[0]) / unit); continue; } double p0 = (double)zero[c] / all[c], lo = -4, hi = 4; if (p0 < .2 || p0 > .95) { ok = 0; break; }
                for (int i = 0; i < 24; i++) { double z = (lo + hi) / 2; if (.5 * erfc(-z * M_SQRT1_2) < p0) lo = z; else hi = z; } const double sd = (m - .5 * (1 - p0)) / (.39894228 * exp(-lo * lo / 2) - lo * (1 - p0)); q.v[half][c] = (float)(.5 - lo * sd); doubt[c] = fmax(doubt[c], 1.4 * sd / sqrt(all[c])); } }
        if (ok) d[n++] = q; }
    if (n < 5) return; const int few = n < 60 ? 5 : n / 12; double v[3] = { 0 }, up = 0, down = 0;
    for (int half = 0; half < 2; half++) { for (int i = 0; i < n; i++) d[i].all = d[i].v[half][0] + 2 * d[i].v[half][1] + d[i].v[half][2]; qsort(d, n, sizeof *d, dark_order); for (int i = 0; i < few; i++) for (int c = 0; c < 3; c++) v[c] += d[i].v[1 - half][c] / (2 * few); }
    for (int c = 0; c < 3; c++) { up += v[c] * g->neutral[c]; down += g->neutral[c] * g->neutral[c]; } const double light = fmax(up / down, 0), off = .15 * amp;      // the grey that fits these places best; black is missed by this much, usually
    for (int c = 0; c < 3; c++) { double e = light * g->neutral[c] - v[c], real = .4 * light * g->neutral[c], blur = doubt[c] / sqrt(2 * few); e *= off * off / (off * off + real * real + blur * blur); e = fmax(e, -.35 * amp); e = fmin(e, .35 * amp); miss[c] = fmin(fmax(e, -v[c] - blur), 1.2 * amp) * unit; }
}
// Phones describe their noise in the file, but not always truthfully, and too much noise filter costs texture. So: the file's numbers, corrected where we measured
// the phone, and never more noise than the photo shows.
static void film_noise(Film *f) {
    const Dng *g = f->dng; double iso = g->iso > 0 ? g->iso : 100, q = 1 / (g->white - g->black[0]), s, o, each[3]; int seen = f->bin <= 2 || (!f->live && iso >= 400) ? film_see_noise(g, &s, &o, each) : 0;      // for small sizes of quiet photos the stated noise will do; at high ISO it may be far off
    for (int c = 0; c < 3; c++) {
        double S = 1e-6 * iso, O = 2.4e-12 * iso * iso; if (g->has_noise) { S = g->noise[2 * c]; O = g->white < 5000 ? fmax(g->noise[2 * c + 1], 1.1e-12 * iso * iso) : g->noise[2 * c + 1]; }      // no numbers in the file: a typical phone sensor at this ISO. Finer values than a sensor gives: merged from many frames (merge.h), the numbers are ours
        const int known = g->white < 5000 && film_known(g->model, g->focal, iso, 1 / q, &S, &O); if (!known && !g->linear && dng_cut(g->black, g->white)) O = fmax(O, cut_read(S, 1 / q));
        O += q * q / 12;                                                    // whole numbers alone cause this much
        if (seen == 2) { S = fmin(S, s); O = fmax(each[c], q * q / 12); } else if (seen) { double a = fmin(S * .01 + O, s * .01 + o), b = fmin(S * .3 + O, s * .3 + o); S = fmax((b - a) / .29, 0); O = fmax(a - .01 * S, q * q / 12); }
        f->noise[2 * c] = S; f->noise[2 * c + 1] = O;
    }
}

static int up(int a, int b) { return (a + b - 1) / b; }
// cell sizes of the glow and inhibitor maps in picture pixels; must match shaders/params.glsl
static int GLOW_CELL(const Film *f) { return f->bin < 8 ? 8 / f->bin : 1; }
static int INHIB_CELL(const Film *f) { return f->bin < 4 ? 4 / f->bin : 1; }

// Splits a round pattern into its strongest products "across times down": the eigenvectors with the largest eigenvalues, found by Jacobi rotations.
// q holds one quarter of it, the centre at [0][0]. Writes PAIRS lists of weights by distance for across and for down, each value 4 floats apart.
static void film_pairs(double (*q)[RING + 1], float *across, float *down) {
    enum { N = RING + 1 }; double e[N][N] = { { 0 } }, root = sqrt(2), all_ = 0, sum = 0;       // left and right are the same, so a list of distances is enough; the factor keeps lengths right
    for (int i = 0; i < N; i++) { e[i][i] = 1; for (int j = 0; j < N; j++) { q[i][j] *= (i ? root : 1) * (j ? root : 1); all_ += q[i][j] * q[i][j]; } }
    for (int turn = 0; turn < 40; turn++) {
        double off = 0; for (int i = 0; i < N; i++) for (int j = 0; j < i; j++) off += q[i][j] * q[i][j]; if (off <= 1e-20 * all_) break;
        for (int a = 0; a < N; a++) for (int b = a + 1; b < N; b++) {
            if (q[a][b] == 0) continue; double z = (q[b][b] - q[a][a]) / (2 * q[a][b]), t = (z < 0 ? -1 : 1) / (fabs(z) + sqrt(z * z + 1)), c = 1 / sqrt(t * t + 1), s = t * c;
            for (int k = 0; k < N; k++) { double x = q[k][a], y = q[k][b]; q[k][a] = c * x - s * y; q[k][b] = s * x + c * y; }
            for (int k = 0; k < N; k++) { double x = q[a][k], y = q[b][k]; q[a][k] = c * x - s * y; q[b][k] = s * x + c * y; x = e[k][a]; y = e[k][b]; e[k][a] = c * x - s * y; e[k][b] = s * x + c * y; }
        }
    }
    int used[N] = { 0 }; for (int p = 0; p < PAIRS; p++) {
        int m = -1; for (int i = 0; i < N; i++) if (!used[i] && (m < 0 || fabs(q[i][i]) > fabs(q[m][m]))) m = i;
        used[m] = 1; double w = 0; for (int d = 0; d < N; d++) { double u = e[d][m] / (d ? root : 1); w += d ? 2 * u : u; across[4 * (p * N + d)] = (float)u; down[4 * (p * N + d)] = (float)(u * q[m][m]); } sum += w * w * q[m][m];
    }
    if (sum > 0) for (int i = 0; i < PAIRS * N; i++) down[4 * i] /= (float)sum;               // flat areas keep their brightness exactly
}
// The film's glow pattern averaged over cells of 8x8 sensor pixels, each layer adding up to 1. Only needed again for another film or picture size.
static void film_ring(Film *f, const FilmStock *s, double pix) {
    const int second = s->recipe == 2; Buf *to = second ? &f->ring2 : &f->ring; if ((second ? f->ring2_of : f->ring_of) == s && f->ring_pix == pix) return; if (f->ring_pix != pix) f->ring_of = f->ring2_of = 0;
    static __thread double r[4][RING + 1][RING + 1]; double sum[3] = { 0 }; *(second ? &f->ring2_of : &f->ring_of) = s; f->ring_pix = pix;
    for (int y = 0; y <= RING; y++) for (int x = y; x <= RING; x++) {           // the pattern is round, so one eighth is enough
        double v[3] = { 0 }; for (int a = 0; a < 8; a++) for (int b = 0; b < 8; b++) { double u = hypot(x + (b + .5) / 8 - .5, y + (a + .5) / 8 - .5) * pix * GLOW_CELL(f) / GLOW_STEP; int i = (int)u; if (i < GLOW_N - 1) for (int c = 0; c < 3; c++) v[c] += s->glow[i][c] + (s->glow[i + 1][c] - s->glow[i][c]) * (u - i); }
        for (int c = 0; c < 3; c++) { r[c][y][x] = r[c][x][y] = v[c]; sum[c] += v[c] * (x == y ? 1 : 2) * (x ? 2 : 1) * (y ? 2 : 1); }
    }
    for (int y = 0; y <= RING; y++) for (int x = 0; x <= RING; x++) { r[3][y][x] = 0; for (int c = 0; c < 3; c++) { r[c][y][x] = sum[c] > 0 ? r[c][y][x] / sum[c] : 0; r[3][y][x] += r[c][y][x] / 3; } }      // the fourth pattern is their average
    for (int c = 0; c < 4; c++) film_pairs(r[c], (float *)to->p + c, (float *)to->p + 4 * PAIRS * (RING + 1) + c); vk_sync(&f->v, to, 0);
}

// A film made by maker.h (version 7). Layers 4 to 6 become a second film that only knows the steps up to the densities.
static uint8_t *stock_group(Film *f, FilmStock *s, uint8_t *p) {
    #define TAKE(dst, k) memcpy(dst, p, (k) * 4), p += (k) * 4
    TAKE(s->xyz2exp, 9); TAKE(s->halation, 3); TAKE(s->cloud, 3); TAKE(s->per_stop, 3); TAKE(s->glow, GLOW_N * 3); s->pitch = malloc(s->np * 4 * 61); TAKE(s->pitch, s->np * 61); s->across = s->pitch + s->np; s->down = s->across + s->np * 30;
    #undef TAKE
    for (int i = 0; i < 3; i++) s->overlap[4 * i] = 1; s->burnt[3] = 1;      // the film gate is black, so nothing outside the picture glows into it
    s->range[2] = (float)(-4 * log2(10)); s->range[3] = -s->range[2]; s->curve16 = (uint16_t *)p; s->curves = vk_table16(&f->v, s->nt, 3, 1, s->curve16); p += s->nt * 3 * 8; memcpy(s->two, p, sizeof s->two); p += sizeof s->two; s->rainbow = vk_table16(&f->v, RAINBOW, 1, 1, (uint16_t *)p); return p + RAINBOW * 8;
}
static FilmStock *stock_recipe(Film *f, uint8_t *d, size_t n) {
    uint32_t h[8]; memcpy(h, d, 32); FilmStock *s = calloc(1, sizeof *s); const int more = h[7] > 3; const size_t group = 36 + 12 * 3 + GLOW_N * 12 + (size_t)h[4] * 244 + (size_t)h[2] * 24 + sizeof s->two + RAINBOW * 8, look = (size_t)h[3] * h[3] * h[3] * 16; int32_t waves = 0; const size_t light = 32 + 40 + 40 + 24 + 144 + group * (more ? 2 : 1);
    if (h[7] < 1 || h[7] > 6 || n < light + (more ? 4 : 0) + look) { free(s); return 0; } if (more) memcpy(&waves, d + light, 4); if (waves != (more ? MAKER_NODES : 0) || n != light + (more ? 4 + (size_t)waves * 96 : 0) + look) { free(s); return 0; }
    s->recipe = 1; s->file = d; s->nt = h[2]; s->ln = h[3]; s->np = h[4]; s->mono = h[5]; s->light = h[6]; s->layers = h[7]; memcpy(s->name, d + 32, 40); s->name[39] = 0; float e[10]; memcpy(e, d + 72, 40); memcpy(s->to, d + 112, 24); memcpy(s->couple, d + 136, 144); uint8_t *p = stock_group(f, s, d + 280);
    s->lamp = e[0]; s->sky = e[1]; s->plain = (int)e[2] & 1; s->tinted = (int)e[2] >> 1 & 1; s->width = e[9]; s->defaults = (FilmSettings){ .kelvin = e[3], .mood = e[4], .grain = e[5], .punch = e[6], .auto_exposure = e[7] > 0, .rebuild = e[8] > 0, .halation = 1, .clean = 1, .quality = 92, .seed = 1 }; for (int i = 0; i < 9; i++) s->coupler[i] = s->mono ? (i % 4 ? 0 : s->couple[0]) : s->couple[i / 3 * 6 + i % 3]; s->range[0] = s->to[0]; s->range[1] = s->to[3];
    if (more) { FilmStock *m = s->more = calloc(1, sizeof *m); m->recipe = 2; m->nt = s->nt; m->ln = s->ln; m->np = s->np; m->light = s->light; m->plain = s->plain; m->tinted = s->tinted; m->lamp = s->lamp; m->sky = s->sky; m->width = s->width; m->defaults = s->defaults; memcpy(m->range, s->range, sizeof m->range); p = stock_group(f, m, p); s->waves = waves; s->spec = (const float *)(p + 4); p += 4 + (size_t)waves * 96; }
    s->look16 = (uint16_t *)p; s->look = vk_table16(&f->v, s->ln, s->ln, 2 * s->ln, s->look16); return s;
}
static FilmStock *stock_load(Film *f, const char *path) {
    size_t n; uint8_t *d = read_file(path, &n), *p = d; FilmStock *s = calloc(1, sizeof *s); uint32_t h[7]; if (n < 100) { free(d); free(s); return 0; } memcpy(h, p, 28); if (!memcmp(p, "FILM", 4) && h[1] == 7) { free(s); s = stock_recipe(f, d, n); if (!s) free(d); return s; } if (memcmp(p, "FILM", 4) || h[1] != 6) { free(d); free(s); return 0; }
    p += 28; s->nt = h[2]; s->ln = h[3]; s->np = h[4]; s->mono = h[5]; s->light = h[6]; memcpy(s->name, p, 40); s->name[39] = 0; p += 40;
    #define TAKE(dst, k) memcpy(dst, p, (k) * 4), p += (k) * 4
    TAKE(s->xyz2exp, 9); TAKE(s->coupler, 9); TAKE(s->halation, 3); TAKE(s->cloud, 3); TAKE(s->per_stop, 3); TAKE(s->range, 4); TAKE(s->overlap, 9); TAKE(s->fog, 3); TAKE(s->burnt, 4); float d_[9]; TAKE(d_, 9); TAKE(s->glow, GLOW_N * 3);
    s->lamp = d_[0]; s->sky = d_[1]; s->plain = d_[2] > 0; s->defaults = (FilmSettings){ .kelvin = d_[3], .mood = d_[4], .grain = d_[5], .punch = d_[6], .auto_exposure = d_[7] > 0, .rebuild = d_[8] > 0, .halation = 1, .clean = 1, .quality = 92, .seed = 1 }; s->pitch = malloc(s->np * 4 * 61); TAKE(s->pitch, s->np); s->across = s->pitch + s->np; TAKE(s->across, s->np * 30); s->down = s->across + s->np * 30; TAKE(s->down, s->np * 30);
    #undef TAKE
    s->curve16 = (uint16_t *)p; s->curves = vk_table16(&f->v, s->nt, 3, 1, s->curve16); p += s->nt * 3 * 8; s->look16 = (uint16_t *)p; s->look = vk_table16(&f->v, s->ln, s->ln, 2 * s->ln, s->look16); p += (size_t)s->ln * s->ln * s->ln * 16; memcpy(s->two, p, sizeof s->two); p += sizeof s->two; s->rainbow = vk_table16(&f->v, RAINBOW, 1, 1, (uint16_t *)p); s->file = d; return s;      // d stays: 0.6 MB per film in use
}

// Three steps work in blocks of up to 32 x 32 pixels. That is fastest, but not every graphics chip allows blocks that large, and a faulty driver may stumble over them.
// So they exist in a careful version with 16 x 16 as well. Which one is right for a phone, the self-check finds out (studio_check) and writes down.
static int film_verdict(const char *dir) { char p[512]; snprintf(p, sizeof p, "%s/verdict", dir); FILE *f = fopen(p, "rb"); int v = 0; if (f) { if (fscanf(f, "%d", &v) != 1) v = 0; fclose(f); } return v; }
// Gives a film back that was loaded for another way of calculating, or a film of the user's own that has been changed since.
static void stock_free(Film *f, FilmStock *s) { if (s->more) stock_free(f, s->more); vk_free_img(&f->v, &s->curves); if (s->recipe < 2) vk_free_img(&f->v, &s->look); vk_free_img(&f->v, &s->rainbow); free(s->pitch); free(s->file); free(s); }
// The way this phone calculates right: tile = 32 or 16 pixels per block, plain = tables without textures. Films already loaded have to be loaded again afterwards.
static void film_tile(Film *f, int tile, int plain) {
    static const char *const TABLES = " raw bin expose calmfind linear filter inhibit print printn "; char p[512], name[24]; const int all_ = plain != f->v.plain; if (all_) { vk_free_img(&f->v, &f->shade); f->bound = 0; } f->tile = tile; f->v.plain = plain;
    for (int i = 0; i < S_COUNT; i++) { int two = !strcmp(STEP[i], "green") || !strcmp(STEP[i], "redblue") || !strncmp(STEP[i], "print", 5); snprintf(name, sizeof name, " %s ", STEP[i]); const int table = strstr(TABLES, name) != 0; if (f->spv[i] && !two && !(table && all_)) continue; free(f->spv[i]); snprintf(p, sizeof p, "%s/%s/%s%s%s.spv", f->dir, f->v.old ? "spv11" : "spv", STEP[i], two && tile == 16 ? "16" : "", table && plain ? "t" : ""); f->spv[i] = read_file(p, &f->spn[i]); memset(&f->pass[i], 0, sizeof f->pass[i]); }
}
static Film *film_open(const char *dir) {                                   // dir holds spv/, stocks/ and p3.icc
    Film *f = calloc(1, sizeof *f); char p[512]; snprintf(f->dir, sizeof f->dir, "%s", dir); size_t cn = 0; void *c = 0; snprintf(p, sizeof p, "%s/pipelines.cache", dir); FILE *t = fopen(p, "rb"); if (t) { fseek(t, 0, SEEK_END); long k = ftell(t); fclose(t); if (k > 32) c = read_file(p, &cn); }
    f->v = vk_open(c, cn); free(c); { const int known = film_verdict(dir); film_tile(f, vk_small(&f->v) || known % 100 == 16 ? 16 : 32, known > 100); }
    snprintf(p, sizeof p, "%s/p3.icc", dir); f->icc = read_file(p, &f->icc_n); f->par = vk_buffer(&f->v, sizeof(Params), MEM_CONSTANT); f->quant = vk_buffer(&f->v, 512, MEM_UPLOAD); f->ring = vk_buffer(&f->v, 2 * PAIRS * (RING + 1) * 16, MEM_CONSTANT); f->ring2 = vk_buffer(&f->v, 2 * PAIRS * (RING + 1) * 16, MEM_CONSTANT); f->par2 = vk_buffer(&f->v, sizeof(Params), MEM_CONSTANT); f->mix = vk_buffer(&f->v, sizeof(MixHead), MEM_UPLOAD); f->cb = vk_cmd(&f->v); return f;
}
static void film_save_cache(Film *f) { size_t n = 0; char p[512]; vkGetPipelineCacheData(f->v.dev, f->v.cache, &n, 0); void *d = malloc(n); if (vkGetPipelineCacheData(f->v.dev, f->v.cache, &n, d) == VK_SUCCESS) { char q[560]; snprintf(p, sizeof p, "%s/pipelines.cache", f->dir); snprintf(q, sizeof q, "%s.%d.%zx", p, (int)getpid(), (size_t)f); FILE *o = fopen(q, "wb"); if (o) { size_t k = fwrite(d, 1, n, o); if (fclose(o) || k != n || rename(q, p)) remove(q); } } free(d); }      // written beside it and then put in its place: two engines may save at once, and an app can be closed at any moment

static void film_step(Film *f, int s, const Bind *b, int nb, const int32_t *spec, int ns) { if (f->pass[s].p) vk_bind(&f->v, f->pass[s].s, b, nb); else f->pass[s] = vk_pass(&f->v, f->spv[s], f->spn[s], b, nb, spec, ns, 0); }      // compile once, re-point afterwards

// Buffers and pipelines depend only on the picture size, so photos of the same size reuse everything.
// The three mosaic buffers of steps 1-4 live inside `film`, which is not needed until step 7.
// Gives back all memory that depends on the picture size, for example when the app goes to the background. The next photo gets it again.
static void film_free(Film *f) { Buf *all_[] = { &f->front, &f->cells, &f->map, &f->light, &f->film, &f->small, &f->rows, &f->halo, &f->inhib, &f->px, &f->coef, &f->aid, &f->film2, &f->inhib2 }; for (int i = 0; i < 14; i++) vk_free(&f->v, all_[i]); f->bound = 0; f->w = f->h = f->bin = 0; f->filtered = -1; f->map_ok = 0; }
static void film_resize(Film *f, int w, int h, int bin) {
    if (f->w == w && f->h == h && f->bin == bin) return;
    VkDeviceSize n = (VkDeviceSize)w * h, al = 256, o1 = (n * 2 + al - 1) / al * al, o2 = o1 + (n * 4 + al - 1) / al * al; Buf map = f->map; if (f->keep_map) memset(&f->map, 0, sizeof f->map); film_free(f); if (f->keep_map) { f->map = map; f->map_ok = 1; }      // a part of the photo uses the map of the whole
    f->w = w; f->h = h; f->bin = bin; int gc = GLOW_CELL(f), ic = INHIB_CELL(f); VkDeviceSize ng = (VkDeviceSize)up(w, gc) * up(h, gc), n4 = (VkDeviceSize)up(w, ic) * up(h, ic);
    f->light = vk_buffer(&f->v, n * 8, MEM_GPU); f->film = vk_buffer(&f->v, n * 8 + 4 * al, MEM_GPU); f->small = vk_buffer(&f->v, ng * 16, MEM_GPU); f->rows = vk_buffer(&f->v, ng * 16 * PAIRS, MEM_GPU); f->halo = vk_buffer(&f->v, ng * 16, MEM_GPU);
    f->inhib = vk_buffer(&f->v, n4 * 8, MEM_GPU); f->px = vk_buffer(&f->v, n * 4, MEM_READBACK); f->coef = vk_buffer(&f->v, (VkDeviceSize)up(w, 8) * up(h, 8) * 384, MEM_READBACK); if (bin > 2) f->aid = vk_buffer(&f->v, n * 4, MEM_READBACK);
    Bind P = { &f->par }, by = { &f->film, 0, 0, n * 2 }, gd = { &f->film, 0, o1, n * 4 }, ot = { &f->film, 0, o2, n * 2 };
    if (bin == 1) { film_step(f, S_GREEN, (Bind[]){ P, by, gd }, 3, 0, 0); film_step(f, S_REDBLUE, (Bind[]){ P, by, gd, ot }, 4, 0, 0); }
    if (bin <= 2) {      // the colour filter against noise; at half size only for photos with high ISO
        const VkDeviceSize n4 = (VkDeviceSize)up(w, 4) * up(h, 4), g1 = (n4 * 16 + al - 1) / al * al, g2 = g1 + (n4 * 8 + al - 1) / al * al; union { float f; int32_t i; } tol[] = { { .15f }, { .15f }, { .02f }, { .005f } };      // guide and two scratch maps also live inside `film`
        Bind st_ = { &f->inhib }, gu = { &f->film, 0, 0, n4 * 16 }, a1 = { &f->film, 0, g1, n4 * 8 }, a2 = { &f->film, 0, g2, n4 * 8 }; f->guide = gu; f->by = by; f->gd = gd; f->ot = ot;
        for (int i = 0; i < 4; i++) film_step(f, S_CALMWIDE1 + i, (Bind[]){ P, i == 0 ? st_ : i & 1 ? a1 : a2, gu, i & 1 ? a2 : a1 }, 4, (int32_t[]){ 1 << i, tol[i].i }, 2);
        film_step(f, S_CALM, (Bind[]){ P, { &f->light }, st_, a2 }, 4, 0, 0);
    }
    film_step(f, S_GLOWROW, (Bind[]){ P, { &f->small }, { &f->ring }, { &f->rows } }, 4, 0, 0); film_step(f, S_GLOW, (Bind[]){ P, { &f->rows }, { &f->ring }, { &f->halo } }, 4, 0, 0);
    film_step(f, S_DCT, (Bind[]){ P, { &f->px }, { &f->quant }, { &f->coef } }, 4, 0, 0);
}
// With a filter in front of the lens the film steps read `front`, what the filter lets through, instead of the photo. It takes 8 bytes per pixel, so it only exists
// while a filter is on.
static void film_chain(Film *f, int on) {
    if (f->filtered == on) return;
    if (on) f->front = vk_buffer(&f->v, (VkDeviceSize)f->w * f->h * 8, MEM_GPU); else vk_free(&f->v, &f->front);
    Bind P = { &f->par }, in = { on ? &f->front : &f->light }; film_step(f, S_GLOWDOWN, (Bind[]){ P, in, { &f->small } }, 3, 0, 0); film_step(f, S_EMULSION, (Bind[]){ P, in, { &f->halo }, { &f->film } }, 4, 0, 0); f->filtered = on;
}
static void film_bind_stock(Film *f, const FilmStock *s) {
    if (f->bound == s) return;
    Bind P = { &f->par }, cu = { 0, &s->curves }, lo = { 0, &s->look }; film_step(f, S_INHIBIT, (Bind[]){ P, { &f->film }, cu, { &f->inhib } }, 4, 0, 0); film_step(f, S_PRINT, (Bind[]){ P, { &f->film }, { &f->inhib }, cu, lo, { &f->px } }, 6, 0, 0); f->bound = s;
}
// Layers 4 to 6 go the same way as the first three, after them, and use the same memory where nothing is needed any more. Only their light on the film and their inhibitor stay beside the others.
static void film_second(Film *f, const FilmStock *s, int on) {
    const FilmStock *m = s->more; const int ic = INHIB_CELL(f); VkDeviceSize n = (VkDeviceSize)f->w * f->h * 8, n4 = (VkDeviceSize)up(f->w, ic) * up(f->h, ic) * 8; if (f->film2.n < n) { vk_free(&f->v, &f->film2); f->film2 = vk_buffer(&f->v, n, MEM_GPU); } if (f->inhib2.n < n4) { vk_free(&f->v, &f->inhib2); f->inhib2 = vk_buffer(&f->v, n4, MEM_GPU); }
    Bind P = { &f->par2 }, in = { on ? &f->front : &f->light }, cu = { 0, &m->curves }; if (on) film_step(f, S_FILTER2, (Bind[]){ P, { &f->light }, { &f->map }, { 0, &m->rainbow }, { &f->front } }, 5, 0, 0);
    film_step(f, S_GLOWDOWN2, (Bind[]){ P, in, { &f->small } }, 3, 0, 0); film_step(f, S_GLOWROW2, (Bind[]){ P, { &f->small }, { &f->ring2 }, { &f->rows } }, 4, 0, 0); film_step(f, S_GLOW2, (Bind[]){ P, { &f->rows }, { &f->ring2 }, { &f->halo } }, 4, 0, 0); film_step(f, S_EMULSION2, (Bind[]){ P, in, { &f->halo }, { &f->film2 } }, 4, 0, 0); film_step(f, S_INHIBIT2, (Bind[]){ P, { &f->film2 }, cu, { &f->inhib2 } }, 4, 0, 0);
}
static void film_printn(Film *f, const FilmStock *s, int step, const Buf *out, const int32_t *spec, int ns) { film_step(f, step, (Bind[]){ { &f->par }, { &f->film }, { &f->inhib }, { 0, &s->curves }, { 0, &s->look }, { out }, { &f->film2 }, { &f->inhib2 }, { 0, &s->more->curves }, { &f->mix } }, 10, spec, ns); }
static void film_go(Film *f, int first, int last, const int size[][2]) { while (last > first && !size[last][0]) last--; vk_begin(f->cb); for (int s = first; s <= last; s++) { if (!size[s][0]) continue; vk_dispatch(f->cb, &f->pass[s], 0, 0, size[s][0], size[s][1], 1); vk_barrier(f->cb, s == last); } vk_run(&f->v, f->cb); }

// Up to 1: real film as Kodak measured it. Beyond that red and green grow faster than blue, until all three are equally strong:
// blue is so coarse on real film that growing with the others would end in colour noise. For the same reason the colour share (o[3]) drops to 75 %. Black-and-white
// film has a single layer that nothing averages out, so its grain grows about half as fast.
static void grain_layers(double g, int mono, double *o) { static const double K[3] = { 1.10, 1, .16 }; for (int i = 0; i < 3; i++) o[i] = g <= 1 ? g : 1 + (g - 1) * (mono ? .55 : K[i]); o[3] = 1 - .25 * fmax(0, fmin(1, (g - 1) / 1.8)); }

// The filter in front of the lens (film/optics.py has the rule). e = exposure, as in film_params.
static void film_filter_params(Film *f, const FilmStock *s, const FilmSettings *o, double e, Params *p) {
    static const double WHITE[3] = { .9642, 1, .8251 }, BRIGHT[3] = { .35, .53, .12 }; const Dng *g = f->dng; double a = o->turn * (M_PI / 180), W = g->at[2] ? g->at[2] : g->w, H = g->at[2] ? g->at[3] : g->h; p->size[2] |= 512;
    for (int i = 0; i < 3; i++) for (int k = 0; k < 3; k++) p->filter_all[i][k] = p->filter_part[i][k] = p->cam[i][k];
    if (o->filter >= F_RED_GREEN) {                                         // as much of the filter's tint is balanced away as wanted, then the brightness of grey is restored
        const float (*m)[9] = s->two[o->filter - F_RED_GREEN]; double grey[3], k[3], sum = 0, mix = fmin(1, o->amount), cam[9]; for (int i = 0; i < 9; i++) cam[i] = f->cam2xyz[i];
        for (int i = 0; i < 3; i++) { grey[i] = 0; for (int j = 0; j < 3; j++) grey[i] += m[0][3 * i + j] * WHITE[j]; grey[i] = fmax(grey[i], .02); k[i] = pow(grey[i], fmin(1, fmax(0, o->body)) - 1); sum += BRIGHT[i] * grey[i] * k[i]; }
        for (int i = 0; i < 3; i++) for (int q = 0; q < 3; q++) { double all_ = 0, part = 0; for (int j = 0; j < 3; j++) { all_ += m[0][3 * i + j] * cam[3 * j + q]; part += m[1][3 * i + j] * cam[3 * j + q]; } k[i] = q ? k[i] : k[i] / sum * e; p->filter_all[i][q] = (float)(p->cam[i][q] * (1 - mix) + all_ * k[i] * mix); p->filter_part[i][q] = (float)(part * k[i] * mix); }
    }
    p->filter_place[0] = (float)(g->at[0] / W); p->filter_place[1] = (float)(g->at[1] / H); p->filter_place[2] = (float)(f->bin / W); p->filter_place[3] = (float)(f->bin / H);
    if (polar_plastic(o->filter)) { double d[6]; polar_plate(o->filter, a, o->move, o->body, g->orient, W, H, d); for (int i = 0; i < 4; i++) p->filter_delay[0][i] = (float)d[i]; p->filter_delay[1][0] = (float)d[4]; p->filter_delay[1][1] = (float)d[5]; }
    p->filter_turn[0] = (float)cos(2 * a); p->filter_turn[1] = (float)sin(2 * a); p->filter_turn[2] = o->filter == F_NONE ? 0 : o->filter >= F_RED_GREEN ? fmaxf(1, o->amount) : o->amount; p->filter_turn[3] = (float)polar_plastic(o->filter); p->filter_base[0] = f->map_base[0]; p->filter_base[1] = f->map_base[1];
    for (int i = 0; i < 2; i++) { p->filter_map[i] = (g->at[i] - f->map_at[i]) / f->map_cell; p->filter_map[2 + i] = f->bin / (float)f->map_cell; p->filter_grid[i] = f->map_grid[i]; } for (int i = 0; i < 3; i++) p->filter_white[i] = f->map_white[i]; p->filter_grid[2] = f->map_kind;
}
static void film_params(Film *f, const FilmStock *s, const FilmSettings *o, Params *p) {
    const Dng *g = f->dng; memset(p, 0, sizeof *p); double pix = (s && s->recipe ? s->width : 36) * 1000.0 / g->frame * f->bin; p->size[0] = f->w; p->size[1] = f->h; p->source[0] = g->w; p->source[1] = g->h; p->source[2] = f->bin; p->source[3] = (g->exposure >= .3) | (!g->linear && dng_cut(g->black, g->white)) << 1 | (g->iso >= 400) << 2 | dng_ours(g) << 3; p->size[2] = g->cfa[0] | g->cfa[1] << 2 | g->cfa[2] << 4 | g->cfa[3] << 6 | (o->rebuild ? 256 : 0); p->size[3] = o->seed;
    for (int i = 0; i < 4; i++) { int c = g->cfa[i]; double n = g->neutral[c]; p->black[i] = g->black[i]; p->scale[i] = (float)(1 / (g->white - g->black[i]) / n); p->clip[i] = (float)(1 / n); p->ns[i] = (float)(f->noise[2 * c] / n); p->no[i] = (float)(f->noise[2 * c + 1] / (n * n)); p->missed[i] = (float)(f->missed[c] * p->scale[i]); }
    if (g->gm_w) { p->gain[0] = (float)((-g->gm_org[1] / g->gm_step[1] + .5) / g->gm_w); p->gain[1] = (float)((-g->gm_org[0] / g->gm_step[0] + .5) / g->gm_h); p->gain[2] = (float)(1 / g->gm_step[1] / g->gm_w); p->gain[3] = (float)(1 / g->gm_step[0] / g->gm_h); } else p->gain[0] = p->gain[1] = .5f;
    p->cloud[0][3] = o->clean; if (f->bin == 1) { float top = 0; for (int i = 0; i < 4; i++) if (p->no[i] > top) top = p->no[i]; p->cam[0][3] = 3 * sqrtf(top); p->cam[1][3] = !g->linear && dng_cut(g->black, g->white) ? (float)fmin(fmax(.45 * g->iso / 640, 1), 2.25) : 1; }      // room for noise below black; after the noise filter a third of it is left
    if (!s) return;
    double e = (o->auto_exposure ? (o->auto_exposure == 2 ? pow(2, o->meter) : f->ae[0]) * pow(2, s->recipe ? 0 : -.3 * o->punch) :      // the punchy print is meant a little darker; a recipe says itself how dark its paper is printed
                pow(2, fmax(-3, fmin(3, g->baseline_ev)))) * pow(2, o->exposure) / .18; /* without the meter, follow the brightness hint in the file */ for (int i = 0; i < 3; i++) for (int k = 0; k < 3; k++) { double m = 0; for (int j = 0; j < 3; j++) m += s->xyz2exp[3 * i + j] * f->cam2xyz[3 * j + k]; p->cam[i][k] = (float)(m * e); p->coupler[i][k] = s->coupler[3 * i + k]; }
    p->glow[3] = s->lamp; p->cloud[2][3] = s->sky; for (int i = 0; i < 3; i++) { for (int k = 0; k < 3; k++) p->overlap[i][k] = s->overlap[3 * i + k]; p->overlap[i][3] = s->fog[i]; p->burnt[i] = log2f(1 + s->burnt[i]); } p->burnt[3] = s->burnt[3];
    for (int i = 0; i < 3; i++) { p->glow[i] = s->halation[i] * o->halation; p->shift[i] = s->per_stop[i] * o->scan; double u = s->cloud[i] / pix, a = exp(-.5 / (u * u + .09)), c = 1 / (1 + 2 * a); p->cloud[0][i] = (float)(c * c); p->cloud[1][i] = (float)(c * c * a); p->cloud[2][i] = (float)(c * c * a * a); }      // .09: scanner optics, sigma 0.3 pixel
    p->curve[0] = s->range[2]; p->curve[1] = 1 / (s->range[3] - s->range[2]); p->curve[2] = (float)s->nt; p->curve[3] = (float)pow(2, -pix * pix / (8.82 * 8.82));      // colour grain is about 7.5 um soft
    /* p->lost: a full-size pixel's grain after its dye clouds, less what a large pixel still has */ double g3[4] = { o->grain, o->grain, o->grain, 1 }; if (!s->recipe) grain_layers(o->grain, s->mono, g3); p->cloud[1][3] = (float)g3[3]; for (int i = 0; i < 3; i++) p->grain[i] = (float)(g3[i] / pix); p->grain[3] = o->punch; if (s->recipe && f->bin > 1) for (int i = 0; i < 3; i++) { double full = pix / f->bin, e[2]; for (int k = 0; k < 2; k++) { double u = s->cloud[i] / (k ? pix : full), a = exp(-.5 / (u * u + .09)); e[k] = (1 + 2 * a * a) / ((1 + 2 * a) * (1 + 2 * a)); } p->lost[i] = (float)(o->grain / full * sqrt(fmax(0, e[0] * e[0] - e[1] * e[1] / (f->bin * f->bin)))); } p->look[0] = s->range[0]; p->look[1] = 1 / (s->range[1] - s->range[0]); p->look[2] = (float)s->ln; p->look[3] = (float)(s->mono + (s->recipe ? 2 : 0));
    int i = 0; while (i < s->np - 2 && s->pitch[i + 1] < pix) i++; float u = (float)fmin(1, fmax(0, log(pix / s->pitch[i]) / log(s->pitch[i + 1] / s->pitch[i]))); for (int k = 0; k < 10; k++) for (int c = 0; c < 3; c++) { int q = i * 30 + k * 3 + c; p->across[k][c] = s->across[q] * (1 - u) + s->across[q + 30] * u; p->down[k][c] = s->down[q] * (1 - u) + s->down[q + 30] * u; }
    film_ring(f, s, pix); if (f->filtered > 0) film_filter_params(f, s, o, e, p);
}

// ---- the colour of the light beside burnt-out areas ----
// Where the sensor's limit cuts off one colour, the true light has to be rebuilt. The best witness is the light right beside it, which is bright but still recorded. So for every
// 16 x 16 pixels: the colour of what reaches 65 to 97 % of the limit. Cells without any take it from ever larger surroundings (sums over 2 x 2 cells, up to the whole
// photo, then back down, each level filling the gaps of the next). repair.glsl continues clipped colours in these proportions. tests/evidence_highlights.py compares it.
typedef struct { const Dng *g; float *sum; int w, h, part, parts, step, lit; } TintJob;
typedef float Four __attribute__((vector_size(16)));      // red, green, blue and their weight, calculated in one go
static double shading_at(const Dng *g, int i, double x, double y) {      // x, y: 0 .. 1 in the photo
    if (!g->gm_w || !g->gain[i]) return 1; double u = fmax(0, fmin(g->gm_w - 1, (x - g->gm_org[1]) / g->gm_step[1])), v = fmax(0, fmin(g->gm_h - 1, (y - g->gm_org[0]) / g->gm_step[0])); int a = (int)u, b = (int)v, c = a + 1 < g->gm_w ? a + 1 : a, d = b + 1 < g->gm_h ? b + 1 : b; const float *q = g->gain[i];
    return (q[b * g->gm_w + a] * (1 - u + a) + q[b * g->gm_w + c] * (u - a)) * (1 - v + b) + (q[d * g->gm_w + a] * (1 - u + a) + q[d * g->gm_w + c] * (u - a)) * (v - b);
}
static void *tint_rows(void *a_) {
    TintJob *j = a_; const Dng *g = j->g; const int full = g->linear != 0, S = full ? 3 : 1; float black[4], inv[4]; int low[4]; for (int i = 0; i < 4; i++) { black[i] = (float)g->black[i]; inv[i] = (float)(1 / (g->white - g->black[i])); low[i] = (int)ceilf(black[i] + .65f / inv[i]); } j->lit = 0;
    static const int at[3] = { 0, 1, 3 };      // full-colour files keep red, green and blue at these places of the settings
    int ga = 0, gb = 3; while (ga < 3 && g->cfa[ga] != 1) ga++; while (gb > 0 && g->cfa[gb] != 1) gb--;      // the two green pixels of a group. On an edge they differ; there the four pixels see different things, and their mix is no colour of any light
    for (int cy = j->h * j->part / j->parts; cy < j->h * (j->part + 1) / j->parts; cy++) for (int cx = 0; cx < j->w; cx++) {
        float s[4] = { 0, 0, 0, 0 }, k[4] = { 0, 0, 0, 0 }; int known = 0; for (int y = cy * TINT; y < (cy + 1) * TINT && y + 1 < g->h; y += j->step) { const uint16_t *p = g->px + (size_t)y * g->stride + (size_t)cx * TINT * S, *q = p + g->stride; for (int x = 0; x < TINT && cx * TINT + x + 1 < g->w; x += j->step) {
            float v[4]; int n = full ? 3 : 4; if (full) { const uint16_t *z = p + x * 3; if (z[0] < low[0] && z[1] < low[1] && z[2] < low[3]) continue; for (int i = 0; i < 3; i++) v[i] = z[i]; } else { if (p[x] < low[0] && p[x + 1] < low[1] && q[x] < low[2] && q[x + 1] < low[3]) continue; v[0] = p[x]; v[1] = p[x + 1]; v[2] = q[x]; v[3] = q[x + 1]; }      // most of a photo is darker and ends here
            float r = 0; for (int i = 0; i < n; i++) { int o = full ? at[i] : i; float e = (v[i] - black[o]) * inv[o]; if (e > r) r = e; } if (r > .92f) j->lit = 1; if (r >= .97f) continue;
            if (!known) { known = 1; for (int i = 0; i < n; i++) { int o = full ? at[i] : i; k[i] = (float)(shading_at(g, o, (cx + .5) * TINT / g->w, (cy + .5) * TINT / g->h) * inv[o] / g->neutral[full ? i : g->cfa[i]]); } }
            float c[3] = { 0, 0, 0 }, m[3] = { 0, 0, 0 }; for (int i = 0; i < n; i++) { int o = full ? at[i] : i, t = full ? i : g->cfa[i]; float e = v[i] - black[o]; c[t] += e > 0 ? e * k[i] : 0; m[t]++; } for (int i = 0; i < 3; i++) c[i] /= m[i]; float t = (r - .65f) / .3f; t = t > 1 ? 1 : t < 0 ? 0 : t; t = t * t * (3 - 2 * t) / (c[0] + c[1] + c[2] + 1e-9f); if (!full && fabsf(v[ga] - v[gb]) * inv[ga] > .08f) t *= .01f; for (int i = 0; i < 3; i++) s[i] += t * c[i]; s[3] += t * (c[0] + c[1] + c[2]); } }
        memcpy(j->sum + 4 * ((size_t)cy * j->w + cx), s, sizeof s);
    }
    return 0;
}
static void film_tint(Film *f) {
    const Dng *g = f->dng; int w = (g->w + TINT - 1) / TINT, h = (g->h + TINT - 1) / TINT, W[16], H[16], L = 0; size_t at[17] = { 0 }; do { W[L] = L ? (W[L - 1] + 1) / 2 : w; H[L] = L ? (H[L - 1] + 1) / 2 : h; at[L + 1] = at[L] + (size_t)W[L] * H[L] * 4; L++; } while ((W[L - 1] > 1 || H[L - 1] > 1) && L < 16);
    if (f->tint.n < (VkDeviceSize)w * h * 16) { vk_free(&f->v, &f->tint); f->tint = vk_buffer(&f->v, (VkDeviceSize)w * h * 16, MEM_UPLOAD); f->tint_grey = 0; } float *s = aligned_alloc(16, at[L] * 4), *out = f->tint.p; pthread_t t[WORKERS]; TintJob j[WORKERS]; int ok[WORKERS], lit = 0, quick = f->bin > 2, n = quick ? 1 : WORKERS, step = quick ? 8 : 4; const float trust = 4.f / (step * step);      // every second group of 2 x 2 pixels in both directions, every fourth in the viewfinder; there starting threads would cost more than they save
    for (int i = 0; i < n; i++) { j[i] = (TintJob){ g, s, w, h, i, n, step, 0 }; ok[i] = i && !pthread_create(&t[i], 0, tint_rows, &j[i]); } for (int i = 0; i < n; i++) if (ok[i]) pthread_join(t[i], 0); else tint_rows(&j[i]); for (int i = 0; i < n; i++) lit |= j[i].lit;
    if (!lit) { if (f->tint_grey != w * h) { for (int i = 0; i < 4 * w * h; i++) out[i] = 1 / 3.f; vk_sync(&f->v, &f->tint, 0); f->tint_grey = w * h; } free(s); return; }      // nothing burnt out, as in most photos
    Four *z = (Four *)s; for (int l = 0; l < L; l++) at[l] /= 4;                 // from here on in cells
    for (int l = 1; l < L; l++) for (int y = 0; y < H[l]; y++) { int mw = W[l - 1]; const Four *p = z + at[l - 1] + (size_t)2 * y * mw, *q = 2 * y + 1 < H[l - 1] ? p + mw : 0; Four *o = z + at[l] + (size_t)y * W[l]; for (int x = 0; x < W[l]; x++) { int two = 2 * x + 1 < mw; Four c = p[2 * x]; if (two) c += p[2 * x + 1]; if (q) { c += q[2 * x]; if (two) c += q[2 * x + 1]; } o[x] = c; } }
    for (int l = L - 1; l >= 0; l--) for (int y = 0; y < H[l]; y++) {             // from the whole photo down to single cells
        Four *o = z + at[l] + (size_t)y * W[l], k = { 1 / 3.f, 1 / 3.f, 1 / 3.f, 0 }; const Four *p = 0, *q = 0; int mw = 0; float v = 0; if (l < L - 1) { int mh = H[l + 1]; mw = W[l + 1]; v = y * .5f - .25f; v = v < 0 ? 0 : v > mh - 1 ? mh - 1 : v; int b = (int)v; v -= b; p = z + at[l + 1] + (size_t)b * mw; q = b + 1 < mh ? p + mw : p; }
        for (int x = 0; x < W[l]; x++) { if (p) { float u = x * .5f - .25f; u = u < 0 ? 0 : u > mw - 1 ? mw - 1 : u; int a = (int)u, c = a + 1 < mw ? a + 1 : a; u -= a; k = (p[a] * (1 - u) + p[c] * u) * (1 - v) + (q[a] * (1 - u) + q[c] * u) * v; } o[x] = (o[x] + trust * k) / (o[x][3] + trust); } }
    memcpy(out, s, (size_t)w * h * 16); vk_sync(&f->v, &f->tint, 0); f->tint_grey = 0; free(s);
}
// Steps 1 to 5, or their quick replacement. They run once per photo, and again only when one of their two settings changes.
static void film_front(Film *f, const FilmSettings *o) {
    int w = f->w, h = f->h, q = up(up(w, 4), 8), r = up(up(h, 4), 8), size[S_COUNT][2] = { [S_RAW] = { up(w / 2, 16), up(h / 2, 16) }, [S_GREEN] = { up(w, f->tile), up(h, f->tile) }, [S_REDBLUE] = { up(w, f->tile), up(h, f->tile) }, [S_EXPOSE] = { up(w, 16), up(h, 16) }, [S_CALMFIND] = { q, r }, [S_CALMWIDE1] = { q, r }, [S_CALMWIDE2] = { q, r }, [S_CALMWIDE3] = { q, r }, [S_CALMWIDE4] = { q, r }, [S_CALM] = { up(w, 16), up(h, 16) }, [S_HALF] = { up(w, 16), up(h, 16) }, [S_BIN] = { up(w, 8), up(h, 8) }, [S_LINEAR] = { up(w, 8), up(h, 8) } }, quick = f->bin == 2 ? S_HALF : S_BIN;
    film_params(f, 0, o, f->par.p); vk_sync(&f->v, &f->par, 0); if (f->dng->linear) film_go(f, S_LINEAR, S_LINEAR, size); else if (f->bin == 1) film_go(f, S_RAW, S_CALM, size); else { film_go(f, quick, quick, size); if (f->bin == 2 && f->dng->iso >= 400) film_go(f, S_CALMFIND, S_CALM, size); } f->rebuilt = o->rebuild; f->cleaned = o->clean; if (!f->keep_map) f->map_ok = 0;
}

// Puts the photo f->dng points at on the GPU and runs the RAW steps. bin = 1: full quality. 2, 4 or 8: that many sensor pixels averaged
// along each side; the film steps scale with it, so the result looks like the finished photo seen from further away.
static void film_use(Film *f, int bin, const FilmSettings *o, FilmTimes *t) {
    const Dng *g = f->dng; double b = now_ms(); size_t line = (size_t)g->w * (g->linear ? 6 : 2); VkDeviceSize need = (line * g->h + 3) / 4 * 4; if (f->raw.n < need) { vk_free(&f->v, &f->raw); f->raw = vk_buffer(&f->v, need, MEM_UPLOAD); }
    film_resize(f, g->w / bin, g->h / bin, bin); uint8_t *to = f->raw.p; if ((size_t)g->stride * 2 == line) memcpy(to, g->px, line * g->h); else for (int y = 0; y < g->h; y++) memcpy(to + y * line, g->px + (size_t)y * g->stride, line); vk_sync(&f->v, &f->raw, 0);
    vk_free_img(&f->v, &f->shade); if (g->gm_w) { float *m = malloc((size_t)g->gm_w * g->gm_h * 16); for (int i = 0; i < g->gm_w * g->gm_h; i++) for (int c = 0; c < 4; c++) m[4 * i + c] = g->gain[c] ? g->gain[c][i] : 1; f->shade = vk_table(&f->v, g->gm_w, g->gm_h, 1, m); free(m); } else f->shade = vk_table(&f->v, 1, 1, 1, (float[]){ 1, 1, 1, 1 });
    film_tint(f); Bind P = { &f->par }, ra = { &f->raw }, sh = { 0, &f->shade }, li = { &f->light }, ti = { &f->tint };
    if (g->linear) film_step(f, S_LINEAR, (Bind[]){ P, ra, li, sh, ti }, 5, 0, 0);
    else if (bin == 1) { film_step(f, S_RAW, (Bind[]){ P, ra, f->by, sh, ti }, 5, 0, 0); film_step(f, S_EXPOSE, (Bind[]){ P, f->by, f->gd, f->ot, li, sh }, 6, 0, 0); film_step(f, S_CALMFIND, (Bind[]){ P, li, { &f->inhib }, f->guide, sh }, 5, 0, 0); }
    else if (bin == 2) { film_step(f, S_HALF, (Bind[]){ P, ra, li, sh, ti }, 5, (int32_t[]){ 1 }, 1); film_step(f, S_CALMFIND, (Bind[]){ P, li, { &f->inhib }, f->guide, sh }, 5, 0, 0); } else film_step(f, S_BIN, (Bind[]){ P, ra, li, sh, { &f->aid }, ti }, 6, 0, 0);
    // black is followed slowly in the viewfinder, so that dark places do not flicker
    film_colour(f, o, 0); film_meter(f); film_noise(f); { double miss[3] = { 0 }; if (!f->dng->linear && (dng_cut(f->dng->black, f->dng->white) || (dng_ours(f->dng) && f->dng->white == 17392))) film_black(f->dng, f->live ? 16 : 4, miss); for (int i = 0; i < 3; i++) f->missed[i] += (f->live ? .15 : 1) * (miss[i] - f->missed[i]); } double c = now_ms(); film_front(f, o); if (t) { t->upload = c - b; t->front = now_ms() - c; }
}
// Returns 0 and leaves a reason in f->own.err when the file cannot be used.
static int film_load(Film *f, const uint8_t *file, size_t n, const FilmSettings *o, FilmTimes *t) {
    double a = now_ms(); dng_free(&f->own); f->dng = &f->own; if (!dng_parse(file, n, &f->own, WORKERS)) return 0; if (t) t->read = now_ms() - a; film_use(f, 1, o, t); return 1;
}
// EXIF block: orientation, camera, time, exposure and place, so galleries show the photo like any other. e holds 1024 bytes; returns how many are used.
static int film_exif(const Dng *g, int w, int h, uint8_t *e) {
    enum { MAIN = 8, SUB = 160, GPS = 320, DATA = 480 }; int data = DATA, at, cnt; memset(e, 0, 1024); memcpy(e, "II*\0\10\0\0\0", 8);
    #define E16(p, v) (e[p] = (v) & 255, e[(p) + 1] = (v) >> 8 & 255)
    #define E32(p, v) (E16(p, v), E16((p) + 2, (unsigned)(v) >> 16))
    #define OPEN(where) (at = (where) + 2, cnt = 0)
    #define CLOSE(where) (E16(where, cnt), E32(at, 0))
    #define TAG(id, ty, n, v) (E16(at, id), E16(at + 2, ty), E32(at + 4, n), E32(at + 8, v), at += 12, cnt++)
    #define TXT(id, str) do { int l_ = (int)strlen(str) + 1; if (l_ > 40) l_ = 40; if (l_ > 4) { TAG(id, 2, l_, data); memcpy(e + data, str, l_ - 1); data += (l_ + 1) & ~1; } } while (0)
    #define NUM(x, d) (E32(data, (unsigned)((x) * (d) + .5)), E32(data + 4, d), data += 8)
    #define RAT(id, x) do { double x_ = (x); if (x_ > 0) { TAG(id, 5, 1, data); NUM(x_, x_ < 1 ? 1000000 : 1000); } } while (0)
    OPEN(MAIN); TXT(271, g->make); TXT(272, g->model); TAG(274, 3, 1, g->orient ? g->orient : 1); TXT(305, "Film engine"); TXT(306, g->datetime); TAG(34665, 4, 1, SUB); if (g->has_gps) TAG(34853, 4, 1, GPS); CLOSE(MAIN);
    OPEN(SUB); RAT(33434, g->exposure); RAT(33437, g->fnumber); if (g->iso) TAG(34855, 3, 1, g->iso); TXT(36867, g->datetime); RAT(37386, g->focal); TAG(40961, 3, 1, 65535); TAG(40962, 4, 1, w); TAG(40963, 4, 1, h); CLOSE(SUB);
    if (g->has_gps) {
        OPEN(GPS); TAG(0, 1, 4, 0x302);
        for (int k = 0; k < 2; k++) { double v = fabs(g->gps[k]); int d = (int)v, m = (int)((v - d) * 60); TAG(1 + 2 * k, 2, 2, (k ? "EW" : "NS")[g->gps[k] < 0]); TAG(2 + 2 * k, 5, 3, data); NUM(d, 1); NUM(m, 1); NUM(((v - d) * 60 - m) * 60, 10000); }
        if (g->has_gps > 1) { TAG(5, 1, 1, g->gps[2] < 0); TAG(6, 5, 1, data); NUM(fabs(g->gps[2]), 100); } CLOSE(GPS);
    }
    #undef E16
    #undef E32
    #undef OPEN
    #undef CLOSE
    #undef TAG
    #undef TXT
    #undef NUM
    #undef RAT
    return data;
}
// What the user painted over the whole photo, -127 (never) .. 127 (always), or 0 for nothing. Takes a copy.
static void film_brush(Film *f, const signed char *p, int w, int h) { free(f->brush); f->brush = 0; if (p) { f->brush = malloc((size_t)w * h); memcpy(f->brush, p, (size_t)w * h); f->brush_size[0] = w; f->brush_size[1] = h; } f->map_where = -1; }
// The polarisation that measure.h found for the photo that is loaded: 8 bytes per cell of 4 x 4 sensor pixels, or 0 for none. Takes a copy.
static void film_measured(Film *f, const int8_t *p, int w, int h, const float *turn) { free(f->measured); f->measured = 0; if (p) { f->measured = malloc((size_t)w * h * 8); memcpy(f->measured, p, (size_t)w * h * 8); f->measured_size[0] = w; f->measured_size[1] = h; f->measured_turn[0] = turn[0]; f->measured_turn[1] = turn[1]; } f->map_ok = 0; }
// Is something in front of the film? A photo that was measured looks through the polariser it was taken with; that has to be undone even without a filter.
static int film_filtered(const Film *f, const FilmSettings *o) { return (o->filter > F_NONE && o->filter < F_COUNT && o->amount > 0) || (f->measured && !f->live); }
// Before a filter: the cells of the picture go to the processor, which finds out where the light is polarised (polar.h). Once per photo, about 10 ms; in the
// viewfinder for every picture, with cells twice as large, and half of the last result stays so that nothing flickers.
static void film_map(Film *f, const FilmSettings *o) {
    if (f->map_ok && (f->map_where == o->where || f->keep_map || f->map_kind)) return;
    if (f->measured && !f->live) {
        VkDeviceSize n = (VkDeviceSize)f->measured_size[0] * f->measured_size[1] * 8; if (f->map.n < n) { vk_free(&f->v, &f->map); f->map = vk_buffer(&f->v, n, MEM_UPLOAD); } memcpy(f->map.p, f->measured, n); vk_sync(&f->v, &f->map, 0);
        f->map_ok = f->map_kind = 1; f->map_cell = MEASURE_CELL; f->map_at[0] = f->map_at[1] = 0; f->map_grid[0] = f->measured_size[0]; f->map_grid[1] = f->measured_size[1]; f->map_base[0] = f->measured_turn[0]; f->map_base[1] = f->measured_turn[1]; f->sky = 1; return;
    }
    if (!f->map_ok) f->map_cell = f->live ? 32 : 16;
    int cell = f->map_cell / f->bin > 1 ? f->map_cell / f->bin : 1, w = up(f->w, cell), h = up(f->h, cell), n = w * h, size[S_COUNT][2] = { [S_SURVEY] = { up(w, 8), up(h, 8) } };
    if (f->map_ok) { w = f->map_grid[0]; h = f->map_grid[1]; n = w * h; }      // only `where` or the brush changed: the cells are still there
    if (f->cells.n < (VkDeviceSize)n * 16) { vk_free(&f->v, &f->cells); f->cells = vk_buffer(&f->v, (VkDeviceSize)n * 16, MEM_READBACK); } if (f->map.n < (VkDeviceSize)n * 48) { vk_free(&f->v, &f->map); f->map = vk_buffer(&f->v, (VkDeviceSize)n * 48, MEM_UPLOAD); }
    if (!f->map_ok) { film_params(f, 0, o, f->par.p); ((Params *)f->par.p)->filter_grid[3] = f->map_cell; vk_sync(&f->v, &f->par, 0); film_step(f, S_SURVEY, (Bind[]){ { &f->par }, { &f->light }, { &f->cells } }, 3, 0, 0); film_go(f, S_SURVEY, S_SURVEY, size); vk_sync(&f->v, &f->cells, 1); f->map_at[0] = (float)f->dng->at[0]; f->map_at[1] = (float)f->dng->at[1]; }
    signed char *paint = 0; if (f->brush && !f->live) { double W = f->dng->at[2] ? f->dng->at[2] : f->dng->w, H = f->dng->at[2] ? f->dng->at[3] : f->dng->h; paint = malloc((size_t)n); for (int i = 0; i < n; i++) { int x = (int)((f->map_at[0] + (i % w + .5) * f->map_cell) / W * f->brush_size[0]), y = (int)((f->map_at[1] + (i / w + .5) * f->map_cell) / H * f->brush_size[1]); x = x < 0 ? 0 : x >= f->brush_size[0] ? f->brush_size[0] - 1 : x; y = y < 0 ? 0 : y >= f->brush_size[1] ? f->brush_size[1] - 1 : y; paint[i] = f->brush[y * f->brush_size[0] + x]; } }
    float *m = malloc((size_t)n * 48), white[3]; float sky = polar_estimate(f->cells.p, w, h, f->dng->orient, o->where, paint, m, white); free(paint);      // calculated in ordinary memory: reading the graphics chip's is a hundred times slower
    if (f->live && f->map_old && f->map_old_n == n) { float *old = f->map_old, d = 0; for (int i = 0; i < n; i++) d += fabsf(m[12 * i + 3] - old[12 * i + 3]); if (d < .15f * n) { for (int i = 0; i < 12 * n; i++) m[i] = .5f * (m[i] + old[i]); for (int i = 0; i < 3; i++) white[i] = .5f * (white[i] + f->map_white[i]); } }      // another view: start afresh
    memcpy(f->map.p, m, (size_t)n * 48); vk_sync(&f->v, &f->map, 0); memcpy(f->map_white, white, sizeof white); f->sky = sky; if (f->live) { free(f->map_old); f->map_old = m; f->map_old_n = n; } else free(m);
    f->map_ok = 1; f->map_kind = 0; f->map_where = o->where; f->map_grid[0] = w; f->map_grid[1] = h;
}
static void film_filter(Film *f, const FilmStock *s, const FilmSettings *o) { film_map(f, o); film_step(f, S_FILTER, (Bind[]){ { &f->par }, { &f->light }, { &f->map }, { 0, &s->rainbow }, { &f->front } }, 5, 0, 0); }
// Settings of layers 4 to 6, and what the print needs to know about all six.
static void film_more(Film *f, const FilmStock *s, const FilmSettings *o) {
    film_params(f, s->more, o, f->par2.p); vk_sync(&f->v, &f->par2, 0); const Params *q = f->par2.p; MixHead *m = f->mix.p; m->waves[0] = s->waves; for (int c = 0; c < 3; c++) { m->from[c] = s->to[c]; m->over[c] = 1 / (s->to[3 + c] - s->to[c]); } for (int i = 0; i < 6; i++) for (int k = 0; k < 6; k++) m->couple[2 * i + k / 3][k % 3] = s->couple[6 * i + k];
    memcpy(m->grain, q->grain, 16); memcpy(m->cloud, q->cloud, 48); memcpy(m->shift, q->shift, 16); memcpy(m->lost, q->lost, 16); for (int p = 0; p < 2; p++) for (int g = 0; g < MAKER_NODES / 4; g++) for (int k = 0; k < 4; k++) { const float *z = s->spec + 12 * (MAKER_NODES * p + 4 * g + k); for (int i = 0; i < 9; i++) m->light[p][g][i][k] = z[i < 3 ? i : i < 6 ? i + 1 : i + 2]; } vk_sync(&f->v, &f->mix, 0);
}
// Leaves RGBA pixels in f->px. With jpeg_n, also returns a finished JPEG file (malloc'd).
static uint8_t *film_develop(Film *f, const FilmStock *s, const FilmSettings *o, size_t *jpeg_n, FilmTimes *t) {
    double a = now_ms(); int w = f->w, h = f->h; if (o->rebuild != f->rebuilt || o->clean != f->cleaned) film_front(f, o); int on = film_filtered(f, o); film_chain(f, on); if (on) film_filter(f, s, o); film_bind_stock(f, s); film_colour(f, o, s); film_params(f, s, o, f->par.p); vk_sync(&f->v, &f->par, 0); if (s->more) { film_more(f, s, o); film_second(f, s, on); film_printn(f, s, S_PRINTN, &f->px, 0, 0); } uint8_t q[128]; jpeg_quant(o->quality, q); for (int i = 0; i < 128; i++) ((float *)f->quant.p)[i] = 1.f / q[i]; vk_sync(&f->v, &f->quant, 0);
    int gc = GLOW_CELL(f), ic = INHIB_CELL(f), size[S_COUNT][2] = { [S_FILTER] = { up(w, 16), up(h, 16) }, [S_GLOWDOWN] = { up(up(w, gc), 8), up(up(h, gc), 8) }, [S_GLOWROW] = { up(up(w, gc), 64), up(h, gc) }, [S_GLOW] = { up(w, gc), up(up(h, gc), 64) }, [S_EMULSION] = { up(w, 16), up(h, 16) }, [S_INHIBIT] = { up(up(w, ic), 8), up(up(h, ic), 8) }, [S_PRINT] = { up(w, f->tile), up(h, 16) }, [S_DCT] = { up(w, 8), up(h, 8) } };
    if (s->more) { static const int again[][2] = { { S_FILTER, S_FILTER2 }, { S_GLOWDOWN, S_GLOWDOWN2 }, { S_GLOWROW, S_GLOWROW2 }, { S_GLOW, S_GLOW2 }, { S_EMULSION, S_EMULSION2 }, { S_INHIBIT, S_INHIBIT2 }, { S_PRINT, S_PRINTN } }; for (int i = on ? 0 : 1; i < 7; i++) memcpy(size[again[i][1]], size[again[i][0]], sizeof size[0]); size[S_PRINT][0] = 0; }
    film_go(f, on ? S_FILTER : S_GLOWDOWN, jpeg_n ? S_DCT : S_PRINTN, size); double b = now_ms(); if (t) t->film = b - a; if (!jpeg_n) { vk_sync(&f->v, &f->px, 1); return 0; }
    vk_sync(&f->v, &f->coef, 1); uint8_t ex[1024]; int en = film_exif(f->dng, w, h, ex);
    uint8_t *j = jpeg_encode(f->coef.p, w, h, q, ex, en, f->icc, (int)f->icc_n, WORKERS, jpeg_n); if (t) t->pack = now_ms() - b; return j;
}

static double from_half(uint16_t h) { int e = h >> 10 & 31, m = h & 1023; double v = e ? ldexp(1024 + m, e - 25) : ldexp(m, -24); return h & 0x8000 ? -v : v; }
static double to_light(double c) { return c <= .04045 ? c / 12.92 : pow((c + .055) / 1.055, 2.4); }      // screen value to linear light
// Brightness of the finished picture, linear with 1 = white, for an evenly lit grey area that gives the film 2^L times the light of middle grey: the sums of
// inhibit.comp and print.comp for a single colour, without grain.
static double film_greyn(const FilmStock *s, const FilmSettings *o, double L);
static double film_grey(const FilmStock *s, const FilmSettings *o, double L) {
    if (s->more) return film_greyn(s, o, L); const int N = s->nt, M = s->ln; double D[3], c[3] = { 0 }, t[3]; int a[3];
    for (int row = 0; row < 2; row++) { double n[3]; for (int k = 0; k < 3; k++) {
        double e = row ? log2(exp2(L) + s->fog[k]) : L; if (row) for (int j = 0; j < 3; j++) e -= s->coupler[3 * k + j] * D[j];
        double u = fmin(1, fmax(0, (e - s->range[2]) / (s->range[3] - s->range[2]))) * (N - 1); int i = (int)u; if (i > N - 2) i = N - 2; const uint16_t *q = s->curve16 + ((size_t)row * N + i) * 4 + k; n[k] = from_half(q[0]) + (from_half(q[4]) - from_half(q[0])) * (u - i); }
        memcpy(D, n, sizeof D); }
    for (int k = 0; k < 3; k++) { t[k] = fmin(1, fmax(0, (D[k] + s->per_stop[k] * o->scan - s->range[0]) / (s->range[1] - s->range[0]))) * (M - 1); a[k] = (int)t[k]; if (a[k] > M - 2) a[k] = M - 2; t[k] -= a[k]; }
    for (int q = 0; q < 16; q++) { double w = q & 8 ? o->punch : 1 - o->punch; for (int k = 0; k < 3; k++) w *= q >> k & 1 ? t[k] : 1 - t[k]; const uint16_t *p = s->look16 + ((((size_t)(q >> 3) * M + a[2] + (q >> 2 & 1)) * M + a[1] + (q >> 1 & 1)) * M + a[0] + (q & 1)) * 4; for (int k = 0; k < 3; k++) c[k] += w * from_half(p[k]); }
    return .2290 * to_light(c[0]) + .6917 * to_light(c[1]) + .0793 * to_light(c[2]);
}
// The same for a film with four to six layers: the sums of printn.comp.
static double film_greyn(const FilmStock *s, const FilmSettings *o, double L) {
    const int N = s->nt, M = s->ln; double D[6], c[3] = { 0 }; for (int row = 0; row < 2; row++) { double n[6]; for (int k = 0; k < 6; k++) { const FilmStock *g = k < 3 ? s : s->more; double e = L; if (row) for (int j = 0; j < 6; j++) e -= s->couple[6 * k + j] * D[j]; double u = fmin(1, fmax(0, (e - s->range[2]) / (s->range[3] - s->range[2]))) * (N - 1); int i = (int)u; if (i > N - 2) i = N - 2; const uint16_t *q = g->curve16 + ((size_t)row * N + i) * 4 + k % 3; n[k] = from_half(q[0]) + (from_half(q[4]) - from_half(q[0])) * (u - i); } memcpy(D, n, sizeof D); }
    double w[2][3] = { { 0 } }; for (int i = 0; i < 2 * s->waves; i++) { const float *q = s->spec + 12 * i; double a = 0; for (int k = 0; k < 6; k++) { const FilmStock *g = k < 3 ? s : s->more; a += q[4 + k + (k > 2)] * (D[k] + g->per_stop[k % 3] * o->scan); } a = exp(-a); for (int k = 0; k < 3; k++) w[i / s->waves][k] += a * q[k]; }
    for (int p = 0; p < 2; p++) { double t[3], much = p ? o->punch : 1 - o->punch; int a[3]; for (int k = 0; k < 3; k++) { t[k] = fmin(1, fmax(0, (log10(fmax(w[p][k], 1e-30)) - s->to[k]) / (s->to[3 + k] - s->to[k]))) * (M - 1); a[k] = (int)t[k]; if (a[k] > M - 2) a[k] = M - 2; t[k] -= a[k]; }
        for (int q = 0; q < 8; q++) { double v = much; for (int k = 0; k < 3; k++) v *= q >> k & 1 ? t[k] : 1 - t[k]; const uint16_t *z = s->look16 + ((((size_t)p * M + a[2] + (q >> 2 & 1)) * M + a[1] + (q >> 1 & 1)) * M + a[0] + (q & 1)) * 4; for (int k = 0; k < 3; k++) c[k] += v * from_half(z[k]); } }
    return .2290 * to_light(c[0]) + .6917 * to_light(c[1]) + .0793 * to_light(c[2]);
}
// How much brighter than the print an HDR picture is, for film light 2^L. A print squeezes everything above its white into the last few shades, although the
// negative holds it. So the print is followed up to a point, and within the next stop the brightness passes over to rising in proportion to the light. The
// point is chosen so that a perfectly white surface (2.47 stops above middle grey) lands exactly at 1, as HDR standards want it: lamps, sun and sky come above.
enum { HDR_LOW = -16, HDR_HIGH = 16, HDR_STEPS = 256, HDR_ROUGH = 16 };     // table: light from 2^-16 to 2^16, 256 steps per stop, calculated at every 16th
static double film_hdr(const FilmStock *s, const FilmSettings *o, float *gain) {
    enum { N = (HDR_HIGH - HDR_LOW) * HDR_ROUGH + 1 }; const double d = 1. / HDR_ROUGH, WHITE = 2.47; double p[N], h[N], lo = -2, hi = 2.4; for (int i = 0; i < N; i++) p[i] = log2(film_grey(s, o, HDR_LOW + i * d) + 1e-6);
    for (int turn = 0; turn < 24; turn++) {
        double from = (lo + hi) / 2; h[0] = p[0]; for (int i = 1; i < N; i++) { double x = fmin(1, fmax(0, HDR_LOW + (i - .5) * d - from)), k = x * x * (3 - 2 * x), rise = p[i] - p[i - 1]; h[i] = h[i - 1] + rise + k * (d - rise); }
        double q = (WHITE - HDR_LOW) * HDR_ROUGH; int i = (int)q; if (h[i] + (h[i + 1] - h[i]) * (q - i) > 0) lo = from; else hi = from;
    }
    for (int i = 0; i < (HDR_HIGH - HDR_LOW) * HDR_STEPS; i++) { int m = HDR_STEPS / HDR_ROUGH, k = i / m; double u = (i % m) / (double)m, x = h[k] - p[k], y = h[k + 1] - p[k + 1]; gain[i] = (float)exp2(fmax(0, x + (y - x) * u)); } return lo;
}
// The finished picture as a 32-bit HDR TIFF file for further editing: linear light, Display P3, upright, nothing rounded or dithered. 1 is the white of the
// JPEG; up to there both look the same, brighter light goes on above it (film_hdr). The graphics chip delivers half precision, finer than 11 bits everywhere.
// `put` receives the file piece by piece and returns 0 when it cannot take more.
static int film_tiff(Film *f, const FilmStock *s, const FilmSettings *o, int (*put)(void *, const void *, size_t), void *to) {
    film_develop(f, s, o, 0, 0); const Dng *g = f->dng; int w = f->w, h = f->h, turn = g->orient, W = turn == 6 || turn == 8 ? h : w, H = turn == 6 || turn == 8 ? w : h, size[S_COUNT][2] = { [S_FINE] = { up(w, f->tile), up(h, 16) }, [S_FINEN] = { up(w, f->tile), up(h, 16) } };
    Buf fine = vk_buffer(&f->v, (VkDeviceSize)w * h * 8, MEM_READBACK); if (s->more) film_printn(f, s, S_FINEN, &fine, (int32_t[]){ 2 }, 1); else film_step(f, S_FINE, (Bind[]){ { &f->par }, { &f->film }, { &f->inhib }, { 0, &s->curves }, { 0, &s->look }, { &fine } }, 6, (int32_t[]){ 2 }, 1); film_go(f, s->more ? S_FINEN : S_FINE, s->more ? S_FINEN : S_FINE, size); vk_sync(&f->v, &fine, 1);
    enum { ONE = 0x3c00, ROWS = 16 }; float *lin = malloc((ONE + 1) * 4), *row = malloc((size_t)W * 12 * ROWS); for (int i = 0; i <= ONE; i++) lin[i] = (float)to_light(from_half((uint16_t)i));
    float *gain = malloc((HDR_HIGH - HDR_LOW) * HDR_STEPS * 4); film_hdr(s, o, gain);
    char p[512]; snprintf(p, sizeof p, "%s/p3linear.icc", f->dir); size_t in; uint8_t *icc = read_file(p, &in); int strips = up(H, ROWS), base = 8, n = 18, data = base + 2 + 12 * n + 4, at = base + 2, cnt = 0; size_t head = data + 64 + 128 + strips * 8 + in; uint8_t *e = calloc(1, head + 64);
    #define T16(p, v) (e[p] = (v) & 255, e[(p) + 1] = (v) >> 8 & 255)
    #define T32(p, v) (T16(p, v), T16((p) + 2, (unsigned)(v) >> 16))
    #define TAG(id, ty, k, v) (T16(at, id), T16(at + 2, ty), T32(at + 4, k), T32(at + 8, v), at += 12, cnt++)
    #define TXT(id, str) do { int l_ = (int)strlen(str) + 1; memcpy(e + data, str, l_); if (l_ < 5) l_ = 5; TAG(id, 2, l_, data); data += (l_ + 1) & ~1; } while (0)      // up to four bytes would have to stand in the tag itself
    memcpy(e, "II*\0\10\0\0\0", 8); TAG(254, 4, 1, 0); TAG(256, 4, 1, W); TAG(257, 4, 1, H); TAG(258, 3, 3, data); for (int i = 0; i < 3; i++) T16(data + 2 * i, 32); data += 6; TAG(259, 3, 1, 1); TAG(262, 3, 1, 2); TXT(271, g->make); TXT(272, g->model);
    if (data & 2) data += 2; int offs = data; TAG(273, 4, strips, offs); data += 4 * strips; TAG(274, 3, 1, 1); TAG(277, 3, 1, 3); TAG(278, 4, 1, ROWS); int lens = data; TAG(279, 4, strips, lens); data += 4 * strips; TAG(284, 3, 1, 1); TXT(305, "Film engine"); TXT(306, g->datetime);
    TAG(339, 3, 3, data); for (int i = 0; i < 3; i++) T16(data + 2 * i, 3); data += 6; if (data & 2) data += 2; TAG(34675, 7, (unsigned)in, data); memcpy(e + data, icc, in); data += (int)in; T16(base, cnt); T32(at, 0); while (data & 15) data++;
    for (int i = 0; i < strips; i++) { int k = (H - i * ROWS < ROWS ? H - i * ROWS : ROWS); T32(offs + 4 * i, data + (unsigned)i * ROWS * W * 12); T32(lens + 4 * i, (unsigned)k * W * 12); }
    #undef T16
    #undef T32
    #undef TAG
    #undef TXT
    int ok = put(to, e, data); const uint16_t *q = fine.p;
    for (int y = 0; y < H && ok; y += ROWS) {
        int k = H - y < ROWS ? H - y : ROWS;
        for (int r = 0; r < k; r++) for (int x = 0; x < W; x++) { int Y = y + r, sx = turn == 6 ? Y : turn == 8 ? w - 1 - Y : turn == 3 ? w - 1 - x : x, sy = turn == 6 ? h - 1 - x : turn == 8 ? x : turn == 3 ? h - 1 - Y : Y; const uint16_t *c = q + ((size_t)sy * w + sx) * 4; float *t = row + ((size_t)r * W + x) * 3; int l = (int)((from_half(c[3]) - HDR_LOW) * HDR_STEPS); float b = gain[l < 0 ? 0 : l >= (HDR_HIGH - HDR_LOW) * HDR_STEPS ? (HDR_HIGH - HDR_LOW) * HDR_STEPS - 1 : l]; for (int i = 0; i < 3; i++) t[i] = b * lin[c[i] <= ONE ? c[i] : c[i] & 0x8000 ? 0 : ONE]; }
        ok = put(to, row, (size_t)k * W * 12);
    }
    free(icc); free(e); free(lin); free(gain); free(row); vk_free(&f->v, &fine); return ok;
}
