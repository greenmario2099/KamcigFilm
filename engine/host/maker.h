// Films people make themselves, and the built-in ones as well: from physical properties to the finished tables of a .film file (stock_load in film.h reads it). film/maker.py is the exact
// version this is compared with (tests/check_recipes.py). Everything a film can be made of lies in library.bin: what real layers see, their curves, dyes, grain, and the papers.
//
// Up to three layers: the print is one table over the densities of the layers. With four to six that would need 33^6 entries, so the graphics chip adds up the light through all dyes itself
// (shaders/printn.comp) and the table starts at the exposure of the paper.
#pragma once
#include <math.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
enum { WLN = 81, LIB_CURVE = 1024, LIB_GRAIN = 96, LIB_EXPOSE = 128, MAKER_MOST = 6, MAKER_FINE = 4096, MAKER_NT = 256, MAKER_LN = 33, MAKER_LN_SLIDE = 49, MAKER_NP = 28, MAKER_RAINBOW = 768, MAKER_GLOW = 64, MAKER_NODES = 16 };
typedef struct { char name[32]; float v[WLN]; } LibSpectrum;
typedef struct { char name[32]; float v[LIB_CURVE]; } LibCurve;                  // density by light, log10 -4 .. 4 around middle grey
typedef struct { char name[32]; int32_t n; float d[LIB_GRAIN], s[LIB_GRAIN]; } LibGrain;      // spread of density through a 48 um hole, by density
typedef struct { char name[32]; int32_t kind, n; float lamp, e[LIB_EXPOSE], d[LIB_EXPOSE][3], base[WLN], sens[WLN][3], dye[WLN][3]; } LibPaper;      // kind: 0 photo paper, 1 cinema print film, 2 black-and-white paper; slides are looked at without paper: 3 projected in the dark, 4 on a light table; 5 a film scanner
// A recipe is a plain list of numbers, so that it can be stored, copied and handed over as it is. Order as in Recipe.kt and film/library.py.
enum { R_LAYERS, R_PAPER0, R_PAPER1, R_LIGHT, R_MID0, R_MID1, R_BASE_UM, R_PLATE, R_WIDTH, R_LAMP_SET, R_LAMP0, R_LAMP1, R_LAMP2, R_TURNED, R_ABSORB, R_YELLOW, R_BLUE, R_BASE, R_GRAIN, R_PUNCH, R_AUTO, R_REBUILD, R_BOOST, R_SKY, R_PLAIN, R_MOOD, R_LAMP_MID, R_PRINTED, R_PRINTED_MID, R_HEAD = 32 };
enum { L_SENS, L_PEAK, L_WIDTH, L_SHIFT, L_CURVE, L_SPEED, L_CONTRAST, L_DENSITY, L_DYE, L_DYE_PEAK, L_DYE_WIDTH, L_DYE_SHIFT, L_DYE_AMOUNT, L_GRAIN, L_CRYSTAL, L_CRYSTAL0, L_COVERAGE, L_SPREAD, L_CLOUD, L_CORE, L_TAIL, L_TAIL_SHARE, L_HALATION, L_SIZE = 32 };
enum { R_COUPLE = R_HEAD + MAKER_MOST * L_SIZE, R_SCAN = R_COUPLE + MAKER_MOST * MAKER_MOST, R_SCAN_MID = R_SCAN, R_SCAN_FILTER, R_SCAN_TOP = R_SCAN_FILTER + 3, R_SCAN_BLACK, R_SCAN_WIDE, R_SCAN_NEUTRAL, R_SIZE };      // from there: how strongly layer i (row) holds back layer j (column)
typedef struct { char id[24], name[40], note[72]; float r[R_SIZE]; } LibFilm;
typedef struct { uint8_t *file; const float (*basis)[3], (*eye)[3]; const LibSpectrum *sens, *dye, *base; const LibCurve *curve; const LibGrain *grain; const LibPaper *paper; const LibFilm *film; int32_t n[8]; } Library;

static Library *library_of(uint8_t *d, size_t size) {      // takes over d; 0 if it is no such file
    Library *l = calloc(1, sizeof *l); l->file = d; if (size < 36 || memcmp(d, "LIB1", 4)) { free(d); free(l); return 0; } memcpy(l->n, d + 4, 32); uint8_t *p = d + 36; const size_t part[] = { sizeof(LibSpectrum), sizeof(LibSpectrum), sizeof(LibSpectrum), sizeof(LibCurve), sizeof(LibGrain), sizeof(LibPaper), sizeof(LibFilm) }; const void *at[7];
    l->basis = (void *)p; p += WLN * 12; l->eye = (void *)p; p += WLN * 12; for (int i = 0; i < 7; i++) { if (l->n[i] < 0 || l->n[i] > 200) { free(d); free(l); return 0; } at[i] = p; p += part[i] * l->n[i]; }
    if ((size_t)(p - d) != size) { free(d); free(l); return 0; } l->sens = at[0]; l->dye = at[1]; l->base = at[2]; l->curve = at[3]; l->grain = at[4]; l->paper = at[5]; l->film = at[6]; return l;
}
static double wave(int i) { return 380 + 5. * i; }
static double planck(double T, double w) { double k = 1.438777e7 / T; return pow(w, -5) / (exp(k / w) - 1) / (pow(560, -5) / (exp(k / 560) - 1)); }      // 1 at 560 nm
static double bell(double w, double peak, double width) { double x = (w - peak) / width; return exp(-4 * M_LN2 * x * x); }
static double even(const double *v, int n, double x) { if (x <= 0) return v[0]; if (x >= n - 1) return v[n - 1]; int i = (int)x; return v[i] + (v[i + 1] - v[i]) * (x - i); }      // evenly spaced table
static double evenf(const float *v, int n, double x) { if (x <= 0) return v[0]; if (x >= n - 1) return v[n - 1]; int i = (int)x; return v[i] + ((double)v[i + 1] - v[i]) * (x - i); }
static double uneven(const float *x, const float *y, int step, int n, double q) { if (q <= x[0]) return y[0]; if (q >= x[n - 1]) return y[(n - 1) * step]; int a = 0, b = n - 1; while (b - a > 1) { int m = (a + b) / 2; if (x[m] <= q) a = m; else b = m; } return y[a * step] + ((double)y[b * step] - y[a * step]) * (q - x[a]) / ((double)x[b] - x[a]); }

static const double MAKER_P3[9] = { 2.4934969, -.9313836, -.4027108, -.8294890, 1.7626641, .0236247, .0358458, -.0761724, .9568845 }, MAKER_WHITE[3] = { .95047, 1, 1.08883 }, SCAN_P3[9] = { .8224621, .177538, 0, .0331941, .9668058, 0, .0170827, .0723974, .9105199 }, MAKER_LUMA[3] = { .2289746, .6917385, .0792869 };
typedef struct { const LibPaper *p; double pb[WLN], cm[WLN][3], w[WLN][3], middle[3], lamp[3], black, whole[3], gain[3], top, k, c, keep; int wide; } MakerPrint;      // gain .. wide: only the scanner. top, k, c: its curve; keep: share of the film's own black that stays; wide: its colours are Display P3
static int is_slide(const LibPaper *p) { return p->kind == 3 || p->kind == 4; }      // whole: exposure through clear film, log10; only films with more than three layers count from there
static void print_look(const MakerPrint *q, const double *le, double *xyz) {      // exposure of the paper's layers -> colour of the print, XYZ
    if (is_slide(q->p)) { for (int c = 0; c < 3; c++) xyz[c] = exp(M_LN10 * le[c]); return; }      // a slide: this is already the light that reaches the eye
    double d[3]; for (int c = 0; c < 3; c++) d[c] = uneven(q->p->e, &q->p->d[0][c], 3, q->p->n, le[c]); xyz[0] = xyz[1] = xyz[2] = 0;
    for (int i = 0; i < WLN; i++) { double t = q->pb[i] * exp(-M_LN10 * (d[0] * q->p->dye[i][0] + d[1] * q->p->dye[i][1] + d[2] * q->p->dye[i][2])); for (int c = 0; c < 3; c++) xyz[c] += t * q->cm[i][c]; }
}
static double maker_encode(double v) { v = v < 0 ? 0 : v > 1 ? 1 : v; return v <= .0031308 ? 12.92 * v : 1.055 * pow(v, 1 / 2.4) - .055; }
static void print_show(const MakerPrint *q, const double *le, double *rgb) {      // linear Display P3; a cinema print seen in the dark is adapted to a screen in a normal room (for_screen in stock.py)
    if (q->p->kind == 5) { double v[3]; for (int c = 0; c < 3; c++) v[c] = exp(-M_LN10 * q->top / (1 + exp(q->c - q->k * le[c] / q->gain[c]))); if (q->wide) { memcpy(rgb, v, sizeof v); return; } for (int c = 0; c < 3; c++) rgb[c] = SCAN_P3[3 * c] * v[0] + SCAN_P3[3 * c + 1] * v[1] + SCAN_P3[3 * c + 2] * v[2]; return; }      // the scanner gives sRGB
    double x[3]; print_look(q, le, x); for (int c = 0; c < 3; c++) rgb[c] = MAKER_P3[3 * c] * x[0] + MAKER_P3[3 * c + 1] * x[1] + MAKER_P3[3 * c + 2] * x[2]; if (q->p->kind != 1 && q->p->kind != 3) return;
    const double S = .525 / .69, keep = .6; double y = 0; for (int c = 0; c < 3; c++) y += rgb[c] * MAKER_LUMA[c]; y = fmax(y, 1e-7); double k = pow(y, S - 1); for (int c = 0; c < 3; c++) rgb[c] = keep * rgb[c] * k + (1 - keep) * (rgb[c] < 0 ? -1 : 1) * pow(fabs(rgb[c]), S);
}
static void print_screen(const MakerPrint *q, const double *le, double *out) {      // finished colour, 0 .. 1; what the display cannot show loses colour smoothly, not brightness (soft_gamut in stock.py)
    double v[3], Y = 0, lo = 0, hi = 0; print_show(q, le, v); for (int c = 0; c < 3; c++) { v[c] = (v[c] - q->black) / (1 - q->black); Y += v[c] * MAKER_LUMA[c]; }
    for (int c = 0; c < 3; c++) { double d = v[c] - Y; if (d < 0) lo = fmax(lo, -d / fmax(Y, 1e-6)); if (d > 0) hi = fmax(hi, d / fmax(1 - Y, 1e-6)); } double m = fmax(lo, hi), t = .8, k = (m > t ? t + (1 - t) * (1 - exp(-(m - t) / (1 - t))) : m) / fmax(m, 1e-9);
    for (int c = 0; c < 3; c++) out[c] = maker_encode(Y + (v[c] - Y) * k);
}
// Solves f(x) = 0 for three numbers by damped Newton steps.
static void solve3(void (*f)(const void *, const double *, double *), const void *with, double *x) {
    double r[3], e = 0, lam = 1e-3; f(with, x, r); for (int i = 0; i < 3; i++) e += r[i] * r[i];
    for (int turn = 0; turn < 200 && e > 1e-18; turn++) {
        double J[3][3], H[3][4], q[3], y[3], s[3], z = 0; for (int k = 0; k < 3; k++) { memcpy(y, x, 24); double h = 1e-6 * fmax(fabs(x[k]), 1e-3); y[k] += h; f(with, y, q); for (int i = 0; i < 3; i++) J[i][k] = (q[i] - r[i]) / h; }
        for (int i = 0; i < 3; i++) { H[i][3] = 0; for (int j = 0; j < 3; j++) { H[i][j] = 0; for (int k = 0; k < 3; k++) H[i][j] += J[k][i] * J[k][j]; H[i][3] -= J[j][i] * r[j]; } } for (int i = 0; i < 3; i++) H[i][i] += lam * (H[i][i] + 1e-12);
        for (int i = 0; i < 3; i++) for (int j = i + 1; j < 3; j++) { double m = H[j][i] / H[i][i]; for (int k = i; k < 4; k++) H[j][k] -= m * H[i][k]; } for (int i = 2; i >= 0; i--) { s[i] = H[i][3]; for (int k = i + 1; k < 3; k++) s[i] -= H[i][k] * s[k]; s[i] /= H[i][i]; }
        for (int i = 0; i < 3; i++) y[i] = x[i] + s[i]; f(with, y, q); for (int i = 0; i < 3; i++) z += q[i] * q[i]; if (z < e) { memcpy(x, y, 24); memcpy(r, q, 24); e = z; lam = fmax(lam / 3, 1e-12); } else { lam *= 4; if (!(lam < 1e12)) break; }
    }
}
typedef struct { const MakerPrint *q; const double *want; } GreyJob;
static void grey_off(const void *a, const double *le, double *r) { const GreyJob *j = a; double x[3]; print_look(j->q, le, x); for (int c = 0; c < 3; c++) r[c] = (x[c] - j->want[c]) / j->want[c]; }

typedef struct {      // everything between the recipe and the file
    int n; double sees[MAKER_MOST][WLN], dye[MAKER_MOST][WLN], xyz2exp[MAKER_MOST][3], couple[MAKER_MOST][MAKER_MOST], D[MAKER_MOST][MAKER_NT], before[MAKER_MOST][MAKER_NT], sigma[MAKER_MOST][MAKER_NT], top[MAKER_MOST], middle[MAKER_MOST]; MakerPrint print[2];
} Made;
static void paper_light(const Made *m, const MakerPrint *q, const double *d, double *le) {      // densities of all layers -> exposure of the paper, log10, before the lamp's filters
    double s[3] = { 0 }; for (int i = 0; i < WLN; i++) { double a = 0; for (int k = 0; k < m->n; k++) a += d[k] * m->dye[k][i]; a = exp((is_slide(q->p) ? M_LN10 : -M_LN10) * a); for (int c = 0; c < 3; c++) s[c] += a * q->w[i][c]; } for (int c = 0; c < 3; c++) le[c] = log10(fmax(s[c], 1e-30));
}
static int pick(double v, int n) { int i = (int)(v + .5); return i < 0 ? 0 : i >= n ? n - 1 : i; }
static void made_layers(Made *m, const Library *l, const float *r) {
    const int n = m->n = r[R_LAYERS] < 1 ? 1 : r[R_LAYERS] > MAKER_MOST ? MAKER_MOST : (int)r[R_LAYERS]; const float *base = l->base[pick(r[R_BASE], l->n[2])].v; double low = 1e9, own[MAKER_MOST][WLN], most[MAKER_MOST]; for (int i = 0; i < WLN; i++) low = fmin(low, base[i]);
    for (int k = 0; k < n; k++) { const float *q = r + R_HEAD + k * L_SIZE, *raw = l->sens[pick(q[L_SENS], l->n[0])].v; most[k] = 0; for (int i = 0; i < WLN; i++) { own[k][i] = raw[i]; most[k] = fmax(most[k], raw[i]); } }
    for (int k = 0; k < n; k++) {
        const float *q = r + R_HEAD + k * L_SIZE; double sum = 0, blue[WLN], all_blue = 0, all_own = 0; for (int i = 0; i < WLN; i++) { blue[i] = 1 / (1 + exp((wave(i) - 495) / 10)); all_blue += blue[i]; all_own += own[k][i]; }
        for (int i = 0; i < WLN; i++) { double s = q[L_PEAK] > 0 ? bell(wave(i), q[L_PEAK], q[L_WIDTH]) : even(own[k], WLN, i - q[L_SHIFT] / 5.); sum += m->sees[k][i] = s * planck(r[R_LIGHT], wave(i)); }
        if (r[R_TURNED] > 0) for (int i = 0; i < WLN; i++) {      // loaded back to front: light first passes the orange base and the layers that otherwise come last (turned, through in maker.py)
            double d = base[i] - low; for (int j = 0; j < k; j++) d += r[R_ABSORB] * fmax(own[j][i] / most[j], blue[i]); if (k >= 2) d += r[R_YELLOW] * blue[i]; m->sees[k][i] *= exp(-M_LN10 * d) * (1 + (k < 2 ? r[R_BLUE] * blue[i] * all_own / all_blue / fmax(own[k][i], 1e-9) : 0)); }
        for (int c = 0; c < 3; c++) m->xyz2exp[k][c] = 0; for (int i = 0; i < WLN; i++) { m->sees[k][i] /= sum; for (int c = 0; c < 3; c++) m->xyz2exp[k][c] += m->sees[k][i] * l->basis[i][c]; }
        const float *dye = l->dye[pick(q[L_DYE], l->n[1])].v; double top = 0; for (int i = 0; i < WLN; i++) top = fmax(top, dye[i]); for (int i = 0; i < WLN; i++) m->dye[k][i] = q[L_DYE_AMOUNT] * (q[L_DYE_PEAK] > 0 ? top * bell(wave(i), q[L_DYE_PEAK], q[L_DYE_WIDTH]) : evenf(dye, WLN, i - q[L_DYE_SHIFT] / 5.));
        for (int j = 0; j < n; j++) m->couple[k][j] = r[R_COUPLE + k * MAKER_MOST + j];
    }
    // Curves. A crystal twice as wide catches four times the light, so its layer is two stops faster (flat crystals all have about the same thickness: 0.12 um in Kodak's films).
    double (*f)[MAKER_FINE] = malloc(sizeof(double) * MAKER_MOST * MAKER_FINE), *x0 = malloc(MAKER_FINE * 8);
    for (int k = 0; k < n; k++) { const float *q = r + R_HEAD + k * L_SIZE, *v = l->curve[pick(q[L_CURVE], l->n[3])].v; const double fast = (q[L_SPEED] + 2 * log2(q[L_CRYSTAL] / q[L_CRYSTAL0])) * log10(2); m->top[k] = 0; for (int i = 0; i < MAKER_FINE; i++) { double x = -4 + 8. * i / (MAKER_FINE - 1); f[k][i] = q[L_DENSITY] * evenf(v, LIB_CURVE, ((x + fast) * q[L_CONTRAST] + 4) / 8 * (LIB_CURVE - 1)); } m->top[k] = f[k][MAKER_FINE - 1]; m->middle[k] = even(f[k], MAKER_FINE, .5 * (MAKER_FINE - 1)); }
    for (int k = 0; k < n; k++) {
        const float *q = r + R_HEAD + k * L_SIZE; const LibGrain *g = &l->grain[pick(q[L_GRAIN], l->n[4])]; double far = -1e9; for (int i = 0; i < MAKER_FINE; i++) { double x = -4 + 8. * i / (MAKER_FINE - 1); for (int j = 0; j < n; j++) x -= f[j][i] * m->couple[j][k]; x0[i] = far = fmax(x, far + 1e-9); }
        // Graininess: a density made of N equal grains varies by 1 / sqrt(N), and N per area = coverage / width^2. A wider spread of sizes means fewer, larger grains do the work.
        const double rough = sqrt(q[L_DENSITY]) * q[L_CRYSTAL] / q[L_CRYSTAL0] / sqrt(q[L_COVERAGE]) * sqrt((1 + q[L_SPREAD]) / 1.35);
        for (int i = 0, a = 0; i < MAKER_NT; i++) { double x = -4 + 8. * i / (MAKER_NT - 1), u = (double)i / (MAKER_NT - 1) * (MAKER_FINE - 1); m->D[k][i] = even(f[k], MAKER_FINE, u); while (a < MAKER_FINE - 2 && x0[a + 1] < x) a++; double t = (x - x0[a]) / (x0[a + 1] - x0[a]); t = t < 0 ? 0 : t > 1 ? 1 : t; m->before[k][i] = f[k][a] + (f[k][a + 1] - f[k][a]) * t; m->sigma[k][i] = rough * uneven(g->d, g->s, 1, g->n, m->before[k][i] / fmax(q[L_DENSITY], 1e-6)); }
    }
    free(f); free(x0);
}
// The exposure with which this paper shows a neutral grey of brightness mid.
static void paper_middle(const MakerPrint *q, double mid, double *to) {
    double want[3]; for (int c = 0; c < 3; c++) want[c] = MAKER_WHITE[c] * mid; if (is_slide(q->p)) for (int c = 0; c < 3; c++) to[c] = log10(want[c]); else if (q->p->kind == 2) { int i = 0; while (i < q->p->n - 2 && q->p->d[i + 1][0] < -log10(mid)) i++; to[0] = to[1] = to[2] = q->p->e[i] + (-log10(mid) - q->p->d[i][0]) / fmax(1e-9, q->p->d[i + 1][0] - q->p->d[i][0]) * (q->p->e[i + 1] - q->p->e[i]); }
    else { for (int c = 0; c < 3; c++) { int i = 0; while (i < q->p->n - 2 && q->p->d[i + 1][c] < .75) i++; to[c] = q->p->e[i]; } solve3(grey_off, &(GreyJob){ q, want }, to); }
}
static void made_print(Made *m, const Library *l, const float *r, int which);
static double scan_at(const MakerPrint *q, double v) { return (q->c - log(q->top / fmin(-log10(v), .995 * q->top) - 1)) / q->k; }      // exposure for which the scanner gives v
static void print_black(const Made *m, MakerPrint *q) { double none[MAKER_MOST], v[3], le[3]; for (int k = 0; k < m->n; k++) none[k] = -.05; paper_light(m, q, none, le); for (int c = 0; c < 3; c++) le[c] += q->lamp[c]; print_show(q, le, v); q->black = v[0] * MAKER_LUMA[0] + v[1] * MAKER_LUMA[1] + v[2] * MAKER_LUMA[2]; }      // the print's own black becomes the screen's black
// The scanner (scan_balance in maker.py): each colour is stretched by its own steepness around middle grey, so greys stay grey. A film whose print is coloured on purpose (R_PRINTED: that paper) keeps the tint of its middle grey.
static void made_scan(Made *m, const Library *l, const float *r, int which) {
    MakerPrint *q = &m->print[which]; double le[3], d[2][MAKER_MOST], a[3], b[3], want[3]; for (int k = 0; k < m->n; k++) for (int s = 0; s < 2; s++) d[s][k] = even(m->D[k], MAKER_NT, ((s ? .45 : -.45) + 4) / 8 * (MAKER_NT - 1));
    // the curve (scanner in maker.py): slope 1.4 or 1.7 at middle grey, deepest black at density `top`
    const double grey = -log10(.184), slope = strstr(q->p->name, "hard") ? 1.7 : 1.4; q->top = r[R_SCAN_TOP] > 0 ? fmin(5, fmax(1, r[R_SCAN_TOP])) : 2.2; q->k = slope / (grey * (1 - grey / q->top)); q->c = log(q->top / grey - 1); q->keep = fmin(1, fmax(0, r[R_SCAN_BLACK])); q->wide = r[R_SCAN_WIDE] > 0;
    paper_light(m, q, d[0], a); paper_light(m, q, d[1], b); const int printed = r[R_PRINTED] > 0; for (int c = 0; c < 3; c++) { q->gain[c] = (a[c] - b[c]) / .9; want[c] = r[R_MID0 + which]; } for (int c = 0; c < 3; c++) q->gain[c] = fmax(q->gain[c], .02);
    if (printed && r[R_LAMP_SET] > 0) {
        const MakerPrint keep = m->print[0]; float p[R_SIZE]; memcpy(p, r, sizeof p); p[R_PAPER0] = r[R_PRINTED] - 1; p[R_MID0] = r[R_PRINTED_MID]; p[R_PRINTED] = 0; made_print(m, l, p, 0); double v[3], y = 0; paper_light(m, &m->print[0], m->middle, le); for (int c = 0; c < 3; c++) le[c] += m->print[0].lamp[c]; print_show(&m->print[0], le, v); m->print[0] = keep;
        for (int c = 0; c < 3; c++) y += v[c] * MAKER_LUMA[c]; const double s[3] = { q->wide ? v[0] : 1.2249401 * v[0] - .2249402 * v[1], q->wide ? v[1] : -.0420569 * v[0] + 1.0420571 * v[1], q->wide ? v[2] : -.0196376 * v[0] - .0786361 * v[1] + 1.0982735 * v[2] }; for (int c = 0; c < 3; c++) want[c] = fmin(.9, fmax(.004, want[c] * s[c] / y)); }
    paper_light(m, q, m->middle, le);
    for (int turn = 0; turn < 4; turn++) {      // the film's own black is taken off at the end; middle grey must be right after that
        for (int c = 0; c < 3; c++) { q->middle[c] = q->gain[c] * scan_at(q, fmin(.9, fmax(.004, want[c] * (1 - q->black) + q->black))); q->lamp[c] = q->middle[c] - le[c] + (!printed && r[R_LAMP_SET] > 1 ? r[R_LAMP0 + c] : 0) + r[R_SCAN_FILTER + c]; }
        print_black(m, q); q->black *= 1 - q->keep; }
}
static void made_print(Made *m, const Library *l, const float *r, int which) {
    MakerPrint *q = &m->print[which]; const float *base = l->base[pick(r[R_BASE], l->n[2])].v; double sum[3] = { 0 }, le[3], want[3]; q->p = &l->paper[pick(r[R_PAPER0 + which], l->n[5])]; q->black = 0; const double mid = r[R_MID0 + which]; for (int c = 0; c < 3; c++) q->gain[c] = 1;
    for (int i = 0; i < WLN; i++) { q->pb[i] = exp(-M_LN10 * q->p->base[i]); for (int c = 0; c < 3; c++) { sum[c] += l->eye[i][c] * q->pb[i]; q->w[i][c] = exp(-M_LN10 * base[i]) * planck(q->p->lamp, wave(i)) * q->p->sens[i][c]; } } for (int i = 0; i < WLN; i++) for (int c = 0; c < 3; c++) q->cm[i][c] = l->eye[i][c] / sum[c] * MAKER_WHITE[c];
    // A slide: its layers count the silver of the first developer, dye forms where none was left. So the light first passes all the dye there can be, and every bit of silver takes some of it away (hence the + in paper_light)
    if (is_slide(q->p)) for (int i = 0; i < WLN; i++) { double veil = base[i]; for (int k = 0; k < m->n; k++) veil += m->top[k] * m->dye[k][i]; for (int c = 0; c < 3; c++) q->w[i][c] = exp(-M_LN10 * veil) * l->eye[i][c]; }
    if (is_slide(q->p)) for (int c = 0; c < 3; c++) { double clear = 0; for (int i = 0; i < WLN; i++) clear += l->eye[i][c] * exp(-M_LN10 * base[i]); for (int i = 0; i < WLN; i++) q->w[i][c] *= MAKER_WHITE[c] / clear; }
    if (q->p->kind == 5) { made_scan(m, l, r, which); return; }
    // the exposure that makes this paper's middle grey
    paper_middle(q, mid, q->middle);
    paper_light(m, q, m->middle, le);
    if (r[R_LAMP_SET] > 1) for (int c = 0; c < 3; c++) q->lamp[c] = q->middle[c] - le[c] + r[R_LAMP0 + c];      // neutral grey, and the filters added to that
    else if (r[R_LAMP_SET] > 0 && which == 0) { double was[3]; memcpy(was, q->middle, sizeof was); if (r[R_LAMP_MID] > 0 && r[R_LAMP_MID] != r[R_MID0]) paper_middle(q, r[R_LAMP_MID], was); for (int c = 0; c < 3; c++) q->lamp[c] = r[R_LAMP0 + c] + q->middle[c] - was[c]; }      // filters found for another brightness move along with it
    else if (r[R_LAMP_SET] > 0 && (m->print[0].p->kind == q->p->kind || (is_slide(m->print[0].p) && is_slide(q->p)))) {      // the harder paper gets the filters with which middle grey has the same tint
        double at[3], x[3], y0, y; const MakerPrint *a = &m->print[0]; paper_light(m, a, m->middle, at); for (int c = 0; c < 3; c++) at[c] += a->lamp[c]; print_look(a, at, x); y0 = x[1]; y = y0 * mid / r[R_MID0]; for (int c = 0; c < 3; c++) { want[c] = x[c] / y0 * y; at[c] = q->middle[c]; } solve3(grey_off, &(GreyJob){ q, want }, at); for (int c = 0; c < 3; c++) q->lamp[c] = at[c] - le[c];
    } else for (int c = 0; c < 3; c++) q->lamp[c] = q->middle[c] - le[c];
    print_black(m, q);
}
static uint16_t maker_half(double x) { if (!(x > 0)) { if (x < 0) return 0x8000 | maker_half(-x); return 0; } int e; double m = frexp(x, &e); e += 14; if (e >= 31) return 0x7bff; if (e <= 0) return (uint16_t)lrint(ldexp(x, 24)); return (uint16_t)((e << 10) + lrint((2 * m - 1) * 1024)); }

// The blur of the emulsion as two products "across times down" (split_scatter in pack.py): strongest eigenvectors of the 9 x 9 pattern, found by Jacobi rotations on distances 0 .. 4.
static void maker_blur(double share, double core, double tail, double pix, float *across, float *down) {
    enum { N = 5, O = 9 }; double q[N][N] = { { 0 } }, e[N][N] = { { 0 } }, all_ = 0, sum = 0; const double root = sqrt(2);
    for (int y = 0; y < N; y++) for (int x = y; x < N; x++) { double s = 0; for (int a = 0; a < O; a++) for (int b = 0; b < O; b++) { double u = (x + (b + .5) / O - .5) * pix, v = (y + (a + .5) / O - .5) * pix, r = sqrt(u * u + v * v); s += (1 - share) * exp(-r * r / (2 * core * core)) / (2 * M_PI * core * core) + share * exp(-r / tail) / (2 * M_PI * tail * tail); } q[y][x] = q[x][y] = s; }
    for (int y = 0; y < N; y++) for (int x = 0; x < N; x++) all_ += q[y][x] * (x ? 2 : 1) * (y ? 2 : 1); for (int y = 0; y < N; y++) for (int x = 0; x < N; x++) q[y][x] *= (x ? root : 1) * (y ? root : 1) / all_; for (int i = 0; i < N; i++) e[i][i] = 1;
    for (int turn = 0; turn < 30; turn++) { double off = 0; for (int i = 0; i < N; i++) for (int j = 0; j < i; j++) off += q[i][j] * q[i][j]; if (off < 1e-24) break;
        for (int a = 0; a < N; a++) for (int b = a + 1; b < N; b++) { if (q[a][b] == 0) continue; double z = (q[b][b] - q[a][a]) / (2 * q[a][b]), t = (z < 0 ? -1 : 1) / (fabs(z) + sqrt(z * z + 1)), c = 1 / sqrt(t * t + 1), s = t * c; for (int k = 0; k < N; k++) { double x = q[k][a], y = q[k][b]; q[k][a] = c * x - s * y; q[k][b] = s * x + c * y; } for (int k = 0; k < N; k++) { double x = q[a][k], y = q[b][k]; q[a][k] = c * x - s * y; q[b][k] = s * x + c * y; x = e[k][a]; y = e[k][b]; e[k][a] = c * x - s * y; e[k][b] = s * x + c * y; } } }
    int used[N] = { 0 }; for (int p = 0; p < 2; p++) { int m = -1; for (int i = 0; i < N; i++) if (!used[i] && (m < 0 || fabs(q[i][i]) > fabs(q[m][m]))) m = i; used[m] = 1; double w = 0; for (int d = 0; d < N; d++) { double u = e[d][m] / (d ? root : 1); w += d ? 2 * u : u; across[3 * (p * N + d)] = (float)u; down[3 * (p * N + d)] = (float)(u * q[m][m]); } sum += w * w * q[m][m]; }
    for (int i = 0; i < 2 * N; i++) down[3 * i] /= (float)sum;
}
// Light that comes back from the film base (halo in stock.py): reflected at its back surface, totally beyond 42.5 degrees, or by the camera's pressure plate behind it.
static double halo_once(double r, double base, double plate) { const double n = 1.48; double t = r / (2 * base), c = 1 / sqrt(1 + t * t), s2 = n * n * (1 - c * c), F = 1; if (s2 < 1) { double q = sqrt(1 - s2), a = (n * c - q) / (n * c + q), b = (n * q - c) / (n * q + c); F = (a * a + b * b) / 2; } return (F + (1 - F) * (1 - F) * plate) * c * c * c * c / (4 * M_PI * base * base); }
// Light that came back is reflected again and again, each time weaker and wider (AGAIN and EMULSION in stock.py).
#define MAKER_AGAIN .65
static double glow_total(double a) { return a * (1 + MAKER_AGAIN * a * (1 + MAKER_AGAIN * a * (1 + MAKER_AGAIN * a))); }
static void maker_halo(double share, double base, double plate, float (*glow)[3], int c) {
    base += 25; double sum = 0, v = 0; for (double r = 1; r < 3000; r += 2) { double h = halo_once(r, base, plate) * 2 * M_PI * r * 2; sum += h; v += h * r * r; } v /= sum;
    for (int i = 0; i < MAKER_GLOW; i++) { double r = i * 28., t = halo_once(r, base, plate) / sum, much = 1; for (int k = 2; k < 5; k++) { much *= MAKER_AGAIN * share; t += much * exp(-r * r / (k * v)) / (k * M_PI * v); } glow[i][c] = (float)(1e6 * t); }
}
static const double TWO_WAYS[5][2][3] = { { { .20, .62, .35 }, { .07, .05, .95 } }, { { .80, .25, .15 }, { .08, .12, .85 } }, { { .70, .25, .85 }, { .06, .40, .90 } }, { { .85, .45, .20 }, { .06, .75, .80 } }, { { .85, .40, .12 }, { .08, .80, .35 } } };      // two-colour filters, see optics.py
typedef struct { uint8_t *p; size_t n, room; } Bytes;
static void bytes_add(Bytes *b, const void *d, size_t n) { if (b->n + n > b->room) { b->room = (b->n + n) * 3 / 2; b->p = realloc(b->p, b->room); } memcpy(b->p + b->n, d, n); b->n += n; }
#define FLOATS(...) do { const float v_[] = { __VA_ARGS__ }; bytes_add(b, v_, sizeof v_); } while (0)
// What the layers from .. from + 2 need for the steps up to their densities. Missing layers see what the first one sees, and form no dye.
static void made_group(const Made *m, const Library *l, const float *r, int from, Bytes *b, float *per_stop) {
    float xyz[9], hal[3], cloud[3], glow[MAKER_GLOW][3], pitch[MAKER_NP], U[MAKER_NP][30], V[MAKER_NP][30], two[5][2][9]; const int one = m->n == 1; uint16_t *c16 = calloc(3 * MAKER_NT * 4, 2), *rain = calloc(MAKER_RAINBOW * 4, 2);
    for (int c = 0; c < 3; c++) {
        const int k = one ? 0 : from + c, on = k < m->n, s = on ? k : 0; const float *q = r + R_HEAD + s * L_SIZE; for (int i = 0; i < 3; i++) xyz[3 * c + i] = (float)m->xyz2exp[s][i];
        hal[c] = on ? (float)glow_total(q[L_HALATION]) : 0; cloud[c] = q[L_CLOUD]; maker_halo(q[L_HALATION], r[R_BASE_UM], r[R_PLATE], glow, c);
        for (int p = 0; p < MAKER_NP; p++) { pitch[p] = (float)(2 * pow(40, p / (MAKER_NP - 1.))); maker_blur(q[L_TAIL_SHARE], q[L_CORE], q[L_TAIL], pitch[p], U[p] + c, V[p] + c); }
        if (on) for (int i = 0; i < MAKER_NT; i++) { c16[4 * i + c] = maker_half(m->D[k][i]); c16[4 * (MAKER_NT + i) + c] = maker_half(m->before[k][i]); c16[4 * (2 * MAKER_NT + i) + c] = maker_half(m->sigma[k][i] * sqrt(M_PI * 24 * 24)); }
        const double h = log10(2) / 2; per_stop[c] = on ? (float)(even(m->D[k], MAKER_NT, (h + 4) / 8 * (MAKER_NT - 1)) - even(m->D[k], MAKER_NT, (4 - h) / 8 * (MAKER_NT - 1))) : 0;
        for (int f = 0; f < 5; f++) for (int w = 0; w < 2; w++) for (int j = 0; j < 3; j++) { double t = 0; for (int i = 0; i < WLN; i++) { double a = 1 / (1 + exp(-(wave(i) - 492) / 12)), e = 1 / (1 + exp(-(wave(i) - 585) / 12)), A = 0, B = 0; const double z[3] = { 1 - a, a * (1 - e), e }; for (int x = 0; x < 3; x++) { A += TWO_WAYS[f][0][x] * z[x]; B += TWO_WAYS[f][1][x] * z[x]; } t += m->sees[s][i] * (w ? (A - B) / 2 : (A + B) / 2) * l->basis[i][j]; } two[f][w][3 * c + j] = (float)t; }
        double all_ = 0; for (int i = 0; i < WLN; i++) all_ += m->sees[s][i]; for (int i = 0; i < MAKER_RAINBOW; i++) { double d = 4800. * i / (MAKER_RAINBOW - 1), x = fmin(1, fmax(0, (d / 4800 - .75) * 4)), t = 0; for (int w = 0; w < WLN; w++) t += cos(2 * M_PI * d / wave(w)) * m->sees[s][w]; rain[4 * i + c] = maker_half(t / all_ * (1 - x * x * (3 - 2 * x))); rain[4 * i + 3] = 0x3c00; }
    }
    bytes_add(b, xyz, 36); bytes_add(b, hal, 12); bytes_add(b, cloud, 12); bytes_add(b, per_stop, 12); bytes_add(b, glow, sizeof glow); bytes_add(b, pitch, sizeof pitch); bytes_add(b, U, sizeof U); bytes_add(b, V, sizeof V); bytes_add(b, c16, 3 * MAKER_NT * 8); bytes_add(b, two, sizeof two); bytes_add(b, rain, MAKER_RAINBOW * 8); free(c16); free(rain);
}
// Which wavelengths are enough to tell how much light reaches the paper? Each of its layers sees a narrow band, and through smooth dyes a few points of it, weighted right, say as much as all
// of them. The weights are fitted to densities as photos have them and are never negative; the point whose loss costs least is dropped until five are left for each layer of each paper.
// A phone's graphics chip needs 380 ms for all 60 wavelengths of 12 million pixels, and 15 are off by 0.003 to 0.007 (log exposure, 95 %; results/evidence/film_physics.txt).
enum { NODES_K = 5, NODES_C = 41, NODES_S = 500 };
static double nodes_fit(const double (*G)[NODES_C], const double *h, double all_, const char *on, double *w, int turns) {      // non-negative least squares; returns the squared error
    int id[NODES_C], n = 0; for (int i = 0; i < NODES_C; i++) if (on[i]) id[n++] = i; else w[i] = 0; double M[NODES_C][NODES_C + 1]; for (int i = 0; i < n; i++) { for (int j = 0; j < n; j++) M[i][j] = G[id[i]][id[j]]; M[i][i] *= 1 + 1e-9; M[i][n] = h[id[i]]; }
    for (int i = 0; i < n; i++) for (int j = i + 1; j < n; j++) { double m = M[j][i] / M[i][i]; for (int k = i; k <= n; k++) M[j][k] -= m * M[i][k]; } for (int i = n - 1; i >= 0; i--) { double v = M[i][n]; for (int k = i + 1; k < n; k++) v -= M[i][k] * w[id[k]]; w[id[i]] = v / M[i][i]; } int ok = 1; for (int i = 0; i < n; i++) ok &= w[id[i]] >= 0;
    if (!ok) { for (int i = 0; i < n; i++) w[id[i]] = fmax(0, w[id[i]]); for (int t = 0; t < turns; t++) for (int i = 0; i < n; i++) { double g = h[id[i]]; for (int k = 0; k < n; k++) g -= G[id[i]][id[k]] * w[id[k]]; w[id[i]] = fmax(0, w[id[i]] + g / G[id[i]][id[i]]); } }
    double e = all_; for (int i = 0; i < n; i++) { double g = 0; for (int k = 0; k < n; k++) g += G[id[i]][id[k]] * w[id[k]]; e += w[id[i]] * (g - 2 * h[id[i]]); } return e;
}
static void made_nodes(const Made *m, int paper, float (*node)[12]) {
    const MakerPrint *q = &m->print[paper]; memset(node, 0, MAKER_NODES * 48); double (*T)[WLN] = malloc(NODES_S * sizeof *T); uint32_t seed = 7; const int way = is_slide(q->p) ? 1 : -1;
    #define RANDOM (((seed = seed * 1664525u + 1013904223u) >> 8) / 16777216.)
    for (int s = 0; s < NODES_S; s++) { double e = -3 + 5. * (s / 2 + .5) / (NODES_S / 2), d[MAKER_MOST]; for (int k = 0; k < m->n; k++) { double z = 0; for (int i = 0; i < 6; i++) z += RANDOM - .5; d[k] = even(m->before[k], MAKER_NT, (e + (s & 1 ? .42 : 1.) * z + 4) / 8 * (MAKER_NT - 1)); } for (int i = 0; i < WLN; i++) { double a = 0; for (int k = 0; k < m->n; k++) a += d[k] * m->dye[k][i]; T[s][i] = exp(way * M_LN10 * a); } }
    #undef RANDOM
    for (int c = 0; c < 3; c++) {      // every second wavelength is tried
        double G[NODES_C][NODES_C] = { { 0 } }, h[NODES_C] = { 0 }, w[NODES_C] = { 0 }, most = 0; char on[NODES_C]; int left = 0; for (int i = 0; i < WLN; i++) most = fmax(most, q->w[i][c]); for (int i = 0; i < NODES_C; i++) left += on[i] = q->w[2 * i][c] > 1e-3 * most;
        for (int s = 0; s < NODES_S; s++) { double F = 0, a[NODES_C]; for (int i = 0; i < WLN; i++) F += T[s][i] * q->w[i][c]; for (int i = 0; i < NODES_C; i++) { a[i] = on[i] ? T[s][2 * i] / F : 0; h[i] += a[i]; for (int j = 0; j <= i; j++) G[i][j] += a[i] * a[j]; } } for (int i = 0; i < NODES_C; i++) for (int j = 0; j < i; j++) G[j][i] = G[i][j];      // relative errors count: the paper answers to the logarithm of light
        while (left > NODES_K) {
            nodes_fit(G, h, NODES_S, on, w, 60); int out = -1; double least = 1e300; for (int i = 0; i < NODES_C; i++) if (on[i]) { double v; if (left > 9) v = w[i] * w[i] * G[i][i]; else { double u[NODES_C]; on[i] = 0; v = nodes_fit(G, h, NODES_S, on, u, 80); on[i] = 1; } if (v < least) { least = v; out = i; } } on[out] = 0; left--; }
        nodes_fit(G, h, NODES_S, on, w, 2000); const double whole = exp(M_LN10 * q->whole[c]); for (int i = 0, k = NODES_K * c; i < NODES_C; i++) if (on[i]) { node[k][c] = (float)(w[i] / whole); for (int j = 0; j < m->n; j++) node[k][4 + j + (j > 2)] = (float)(-way * M_LN10 * m->dye[j][2 * i]); k++; }
    }
    free(T);
}
typedef struct { const Made *m; uint16_t *out; int N, from, to; const double *lo, *hi; } LookJob;
static void look_slices(LookJob *j) {      // the print as a table: over the densities of up to three layers, or over the exposure of the paper; first on the soft paper, then on the hard one
    const Made *m = j->m; const int N = j->N; for (int s = j->from; s < j->to; s++) { const MakerPrint *q = &m->print[s / N]; const int z = s % N; for (int y = 0; y < N; y++) for (int x = 0; x < N; x++) {
        const int at[3] = { x, y, z }; double v[3], le[3], c[3]; for (int i = 0; i < 3; i++) v[i] = j->lo[i] + (j->hi[i] - j->lo[i]) * at[i] / (N - 1); if (m->n > 3) for (int i = 0; i < 3; i++) le[i] = v[i] + q->whole[i]; else { if (m->n == 1) v[0] = (v[0] + v[1] + v[2]) / 3; paper_light(m, q, v, le); }
        for (int i = 0; i < 3; i++) le[i] += q->lamp[i]; print_screen(q, le, c); uint16_t *o = j->out + 4 * (((size_t)s * N + y) * N + x); for (int i = 0; i < 3; i++) o[i] = maker_half(c[i]); o[3] = 0x3c00; } }
}
#include <pthread.h>
static void *look_run(void *j) { look_slices(j); return 0; }
// The finished film file. Returns its bytes (free them) and their number, or 0 if the recipe makes no sense.
static uint8_t *maker_film(const Library *l, const float *r, const char *name, size_t *size) {
    for (int i = 0; i < R_SIZE; i++) if (!isfinite(r[i])) return 0; for (int k = 0; k < (int)r[R_LAYERS] && k < MAKER_MOST; k++) { const float *q = r + R_HEAD + k * L_SIZE; if (q[L_CRYSTAL] <= 0 || q[L_CRYSTAL0] <= 0 || q[L_COVERAGE] <= 0 || q[L_CORE] <= 0 || q[L_TAIL] <= 0 || q[L_CONTRAST] <= 0 || q[L_DENSITY] < 0 || q[L_SPREAD] < 0) return 0; } if (r[R_LAYERS] < 1 || r[R_BASE_UM] < 1 || r[R_LIGHT] < 1000 || r[R_MID0] <= 0 || r[R_MID1] <= 0) return 0;
    Made *m = calloc(1, sizeof *m); made_layers(m, l, r); made_print(m, l, r, 0); made_print(m, l, r, 1); const int n = m->n, more = n > 3; Bytes out = { 0 }, *b = &out; char title[40] = { 0 }; snprintf(title, sizeof title, "%s", name);
    const int N = is_slide(m->print[0].p) || is_slide(m->print[1].p) ? MAKER_LN_SLIDE : MAKER_LN;      // slides span twice the densities of a negative; 33 steps are 5 of 255 off in strong colours, 49 are 2.7
    const uint32_t head[8] = { 0, 7, MAKER_NT, N, MAKER_NP, n == 1, (uint32_t)r[R_LIGHT], (uint32_t)n }; bytes_add(b, "FILM", 4); bytes_add(b, head + 1, 28); bytes_add(b, title, 40); float shift[3], couple[36] = { 0 }; for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) couple[6 * i + j] = (float)(m->couple[j][i] * log2(10));      // rows: the layer that is held back
    double lo[3], hi[3]; if (!more) { double top = 2.25; for (int k = 0; k < n; k++) top = fmax(top, m->top[k] + .15); for (int c = 0; c < 3; c++) { lo[c] = -.15; hi[c] = top; } }
    else { const double none[MAKER_MOST] = { 0 }; for (int w = 0; w < 2; w++) paper_light(m, &m->print[w], none, m->print[w].whole); } if (more) for (int c = 0; c < 3; c++) { lo[c] = 1e9; hi[c] = -1e9; for (int w = 0; w < 2; w++) { const MakerPrint *q = &m->print[w]; const LibPaper *p = q->p; if (p->kind == 5) { const double e = log(999.); lo[c] = fmin(lo[c], (q->c - e) / q->k * q->gain[c] - q->lamp[c] - q->whole[c] - .02); hi[c] = fmax(hi[c], (q->c + e) / q->k * q->gain[c] - q->lamp[c] - q->whole[c] + .02); continue; } if (is_slide(p)) { lo[c] = fmin(lo[c], -.1); hi[c] = fmax(hi[c], .1 - q->whole[c]); continue; } const double a = p->d[0][c], z = p->d[p->n - 1][c]; int i = 0, j = p->n - 1; while (i < p->n - 1 && p->d[i][c] < a + .001 * (z - a)) i++; while (j > 0 && p->d[j][c] > z - .001 * (z - a)) j--; lo[c] = fmin(lo[c], p->e[i] - q->lamp[c] - q->whole[c] - .02); hi[c] = fmax(hi[c], p->e[j] - q->lamp[c] - q->whole[c] + .02); } }
    FLOATS(r[R_BOOST], r[R_SKY], r[R_PLAIN], 0, r[R_MOOD], r[R_GRAIN], r[R_PUNCH], r[R_AUTO], r[R_REBUILD], r[R_WIDTH]); FLOATS((float)lo[0], (float)lo[1], (float)lo[2], (float)hi[0], (float)hi[1], (float)hi[2]); bytes_add(b, couple, sizeof couple); made_group(m, l, r, 0, b, shift); if (more) made_group(m, l, r, 3, b, shift);
    if (more) {      // light through the dyes, at a few wavelengths for each paper
        float node[MAKER_NODES][12]; const int32_t count = MAKER_NODES; bytes_add(b, &count, 4); for (int w = 0; w < 2; w++) { made_nodes(m, w, node); bytes_add(b, node, sizeof node); } }
    const size_t look = (size_t)N * N * N * 2 * 8; uint16_t *t = malloc(look); enum { W = 4 }; LookJob j[W]; pthread_t th[W]; int on[W] = { 0 }; for (int i = 0; i < W; i++) { j[i] = (LookJob){ m, t, N, 2 * N * i / W, 2 * N * (i + 1) / W, lo, hi }; if (i) on[i] = !pthread_create(&th[i], 0, look_run, &j[i]); } look_slices(&j[0]); for (int i = 1; i < W; i++) if (on[i]) pthread_join(th[i], 0); else look_slices(&j[i]);
    bytes_add(b, t, look); free(t); free(m); *size = out.n; return out.p;
}
#undef FLOATS
