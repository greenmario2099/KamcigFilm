// Measures the polarisation of a scene with a real polariser (or polarised sunglasses) that is held in front of the lens and turned by hand while RAW frames come in.
// Behind a polariser at the angle a, every spot has the brightness 1/2 (S0 + S1 cos 2a + S2 sin 2a). Three angles would be enough, but nobody knows the angles:
// they are read from the pictures themselves. Whatever the scene, the frames lie on an ellipse in the plane of their three strongest components, and their places on it
// are the angles (tests: at most 0.5 degrees off). Where the angle is zero and which way it runs stays unknown; that only shifts the app's own Turn dial.
// If all polarised light in the scene has the same direction, as on a shiny floor, there are only two components. Then the brightest and the darkest moment of the turn
// give the scale: they are the two ends of the cosine.
//   measure_new, measure_add for every frame until `cover` reaches 1, measure_solve, measure_free
// One frame stays the photo: the one that is brightest and sharpest at once, because a hand that turns a filter shakes the phone. The others only supply a map at a
// quarter of its size, so the photo is as sharp as any other. Plain C, nothing to draw.
#pragma once
#include <math.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

enum { MEASURE_MOST = 24, MEASURE_ROOM = MEASURE_MOST + 1, MEASURE_CELL = 4, SIG_W = 48, SIG_H = 36, SIG_N = SIG_W * SIG_H, MEASURE_THREADS = 5 };
typedef struct {
    int W, H, w, h, n, cfa[4]; float black[4], white;            // sensor; cells of the map; frames kept
    uint16_t *f[MEASURE_ROOM]; float *sig[MEASURE_ROOM];         // small frames: red, green, blue per cell, 60000 = as bright as the sensor can record. Tiny ones to find angles on the way. The last place belongs to the photo, whether or not it is in the list
    struct Plane { int w, h; float *v; } plane[MEASURE_ROOM][3]; double at[MEASURE_ROOM][3];      // edges at three sizes, and how the frame lies compared with the first one: shift x, y in cells, turn
    double cs[MEASURE_ROOM * 2], when[MEASURE_ROOM], score; float cover; int seen; uint16_t *photo; char msg[200];      // cs: cosine and sine of twice the filter's angle, as far as known; when: order of arrival; photo: its full RAW picture; score: how good it is
} Measure;
typedef struct Plane Plane;

static void measure_free(Measure *m) { if (!m) return; for (int i = 0; i < MEASURE_ROOM; i++) { free(m->f[i]); free(m->sig[i]); for (int l = 0; l < 3; l++) free(m->plane[i][l].v); } free(m->photo); free(m); }
static Measure *measure_new(int W, int H, const int *cfa, const float *black, float white) {      // 0 if there is not enough memory
    Measure *m = calloc(1, sizeof *m); if (!m) return 0; m->W = W; m->H = H; m->w = W / MEASURE_CELL; m->h = H / MEASURE_CELL; memcpy(m->cfa, cfa, sizeof m->cfa); memcpy(m->black, black, sizeof m->black); m->white = white;
    m->photo = malloc((size_t)W * H * 2); m->f[MEASURE_MOST] = malloc((size_t)m->w * m->h * 6); m->sig[MEASURE_MOST] = malloc(SIG_N * 4); if (m->photo && m->f[MEASURE_MOST] && m->sig[MEASURE_MOST]) return m; measure_free(m); return 0;
}

// Eigenvalues (largest first) and eigenvectors (columns of v) of a small symmetric table, by Jacobi rotations.
static void measure_eigen(double *a, int n, double *l, double *v) {
    for (int i = 0; i < n * n; i++) v[i] = i % (n + 1) == 0;
    for (int turn = 0; turn < 60; turn++) {
        double off = 0, all_ = 0; for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) { all_ += a[i * n + j] * a[i * n + j]; if (i != j) off += a[i * n + j] * a[i * n + j]; } if (off <= 1e-24 * all_) break;
        for (int p = 0; p < n; p++) for (int q = p + 1; q < n; q++) { double g = a[p * n + q]; if (g == 0) continue; double z = (a[q * n + q] - a[p * n + p]) / (2 * g), t = (z < 0 ? -1 : 1) / (fabs(z) + sqrt(z * z + 1)), c = 1 / sqrt(t * t + 1), s = t * c;
            for (int k = 0; k < n; k++) { double x = a[k * n + p], y = a[k * n + q]; a[k * n + p] = c * x - s * y; a[k * n + q] = s * x + c * y; }
            for (int k = 0; k < n; k++) { double x = a[p * n + k], y = a[q * n + k]; a[p * n + k] = c * x - s * y; a[q * n + k] = s * x + c * y; x = v[k * n + p]; y = v[k * n + q]; v[k * n + p] = c * x - s * y; v[k * n + q] = s * x + c * y; } }
    }
    for (int i = 0; i < n; i++) l[i] = a[i * n + i];
    for (int i = 0; i < n; i++) { int b = i; for (int j = i + 1; j < n; j++) if (l[j] > l[b]) b = j; if (b != i) { double t = l[i]; l[i] = l[b]; l[b] = t; for (int k = 0; k < n; k++) { t = v[k * n + i]; v[k * n + i] = v[k * n + b]; v[k * n + b] = t; } } }
}
static int measure_solve_n(double *A, double *b, int n) {        // n equations, solution in b
    for (int c = 0; c < n; c++) { int m = c; for (int r = c + 1; r < n; r++) if (fabs(A[r * n + c]) > fabs(A[m * n + c])) m = r; if (fabs(A[m * n + c]) < 1e-14) return 0;
        if (m != c) { for (int k = 0; k < n; k++) { double t = A[c * n + k]; A[c * n + k] = A[m * n + k]; A[m * n + k] = t; } double t = b[c]; b[c] = b[m]; b[m] = t; }
        for (int r = 0; r < n; r++) if (r != c) { double q = A[r * n + c] / A[c * n + c]; for (int k = c; k < n; k++) A[r * n + k] -= q * A[c * n + k]; b[r] -= q * b[c]; } }
    for (int r = 0; r < n; r++) b[r] /= A[r * n + r]; return 1;
}
// How badly the angles b explain the frames: what is left of their three strongest components (n x 3, u) outside the space of 1, cos 2b, sin 2b.
static double measure_left(const double *u, int n, const double *b, double *left) {
    double q[3][MEASURE_ROOM], sum = 0; for (int i = 0; i < n; i++) { q[0][i] = 1; q[1][i] = cos(2 * b[i]); q[2][i] = sin(2 * b[i]); }
    for (int j = 0; j < 3; j++) { for (int k = 0; k < j; k++) { double d = 0; for (int i = 0; i < n; i++) d += q[j][i] * q[k][i]; for (int i = 0; i < n; i++) q[j][i] -= d * q[k][i]; } double d = 0; for (int i = 0; i < n; i++) d += q[j][i] * q[j][i]; d = 1 / sqrt(d + 1e-300); for (int i = 0; i < n; i++) q[j][i] *= d; }
    for (int c = 0; c < 3; c++) { double k[3] = { 0, 0, 0 }; for (int j = 0; j < 3; j++) for (int i = 0; i < n; i++) k[j] += q[j][i] * u[i * 3 + c]; for (int i = 0; i < n; i++) { double r = u[i * 3 + c] - k[0] * q[0][i] - k[1] * q[1][i] - k[2] * q[2][i]; left[i * 3 + c] = r; sum += r * r; } }
    return sum;
}
// All polarised light in one direction: x goes to and fro between two ends while the filter turns. `when` = order in time. Returns how much of the way was seen, 1 = both ends.
static double measure_ends(const double *x, const double *when, int n, double *cs) {
    int o[MEASURE_ROOM]; for (int i = 0; i < n; i++) o[i] = i; for (int i = 0; i < n; i++) for (int j = i + 1; j < n; j++) if (when[o[j]] < when[o[i]]) { int t = o[i]; o[i] = o[j]; o[j] = t; }
    int hi = 0, lo = 0; for (int i = 0; i < n; i++) { if (x[o[i]] > x[o[hi]]) hi = i; if (x[o[i]] < x[o[lo]]) lo = i; } double top = x[o[hi]], low = x[o[lo]], range = top - low; if (range <= 0) return 0; int ends = 0;
    for (int e = 0; e < 2; e++) { int p = e ? lo : hi; double v = x[o[p]], a = 0, b = 0; for (int i = 0; i < p; i++) a = fmax(a, fabs(v - x[o[i]])); for (int i = p + 1; i < n; i++) b = fmax(b, fabs(v - x[o[i]])); if (a < .04 * range || b < .04 * range) continue; ends++;      // a real turning point: clearly away from it both before and after
        if (p > 0 && p < n - 1) { double l = x[o[p - 1]] - v, r = x[o[p + 1]] - v, c = (l + r) / 2, d = (r - l) / 2, more = fabs(c) > 1e-12 ? d * d / (4 * fabs(c)) : 0; more = fmin(more, .03 * range); if (e) low -= more; else top += more; } }                        // the end itself lies between frames: a parabola through three of them
    for (int i = 0; i < n; i++) { cs[2 * i] = fmax(-1, fmin(1, (x[i] - (top + low) / 2) / ((top - low) / 2))); cs[2 * i + 1] = 0; } return ends / 2.;
}
// Cosine and sine of twice the filter's angle in n frames, from their products with each other (n x n: how alike two frames are). Returns how far the turn covers what is
// needed, 0 .. 1, and 0 if nothing can be told.
static double measure_gap(const double *b, int n);
static double measure_angles(const double *like, const double *when, int n, double *cs) {
    if (n < 5) return 0; double b[MEASURE_ROOM]; double a[MEASURE_ROOM * MEASURE_ROOM], v[MEASURE_ROOM * MEASURE_ROOM], l[MEASURE_ROOM], u[MEASURE_ROOM * 3]; memcpy(a, like, sizeof(double) * n * n); measure_eigen(a, n, l, v);
    double rest = 0; for (int i = 3; i < n; i++) rest += fmax(l[i], 0); rest /= n > 3 ? n - 3 : 1; if (l[1] < 3e-4 * l[0] || l[1] < 12 * rest) return 0;      // hardly any change: nothing polarised, or not turned
    // `one`: the mix of the three components that comes closest to "the same in every frame"; x and y: two more, at right angles to it
    double one[MEASURE_ROOM], e[2][MEASURE_ROOM], mean = 0; for (int i = 0; i < n; i++) one[i] = 0; for (int c = 0; c < 3; c++) { double s = 0; for (int i = 0; i < n; i++) s += v[i * n + c]; for (int i = 0; i < n; i++) one[i] += s * v[i * n + c]; } for (int i = 0; i < n; i++) mean += one[i] / n; for (int i = 0; i < n; i++) { one[i] /= mean; if (one[i] < .2) return 0; }
    int got = 0; for (int c = 0; c < 3 && got < 2; c++) { double t[MEASURE_ROOM], d; for (int i = 0; i < n; i++) t[i] = v[i * n + c]; for (int k = -1; k < got; k++) { const double *q = k < 0 ? one : e[k]; double p = 0, w = 0; for (int i = 0; i < n; i++) { p += t[i] * q[i]; w += q[i] * q[i]; } for (int i = 0; i < n; i++) t[i] -= p / w * q[i]; } d = 0; for (int i = 0; i < n; i++) d += t[i] * t[i]; if (d < 1e-8) continue; d = 1 / sqrt(d); for (int i = 0; i < n; i++) e[got][i] = t[i] * d; got++; } if (got < 2) return 0;
    if (l[2] < 12 * rest) { double x[MEASURE_ROOM]; for (int i = 0; i < n; i++) x[i] = e[0][i] / one[i]; return measure_ends(x, when, n, cs) * fmin(1, n / 8.); }      // no third component above the noise
    double A[25] = { 0 }, c[5] = { 0 }, size = 0; for (int i = 0; i < n; i++) size = fmax(size, fmax(fabs(e[0][i] / one[i]), fabs(e[1][i] / one[i])));
    for (int i = 0; i < n; i++) { double x = e[0][i] / one[i] / size, y = e[1][i] / one[i] / size, r[5] = { x * x, x * y, y * y, x, y }; for (int j = 0; j < 5; j++) { c[j] += r[j]; for (int k = 0; k < 5; k++) A[j * 5 + k] += r[j] * r[k]; } } for (int j = 0; j < 5; j++) A[j * 6] += 1e-10; if (!measure_solve_n(A, c, 5)) return 0;
    double q = c[1] / 2, det = c[0] * c[2] - q * q; if (det <= 0 || c[0] <= 0) return 0; double mx = -.5 * (c[2] * c[3] - q * c[4]) / det, my = -.5 * (c[0] * c[4] - q * c[3]) / det, k = 1 + c[0] * mx * mx + c[1] * mx * my + c[2] * my * my; if (k <= 0) return 0;
    double L11 = sqrt(c[0] / k), L21 = q / k / L11, L22 = sqrt(fmax(c[2] / k - L21 * L21, 1e-12)); for (int i = 0; i < n; i++) { double x = e[0][i] / one[i] / size - mx, y = e[1][i] / one[i] / size - my; b[i] = atan2(L22 * y, L11 * x + L21 * y) / 2; }      // the ellipse pressed back into a circle
    for (int i = 0; i < n; i++) for (int j = 0; j < 3; j++) u[i * 3 + j] = v[i * n + j] * sqrt(fmax(l[j], 0));
    double left[MEASURE_ROOM * 3], f = measure_left(u, n, b, left), lam = 1e-3;                            // refinement: all angles but the first may move
    for (int turn = 0; turn < 25; turn++) {
        double J[MEASURE_ROOM][MEASURE_ROOM * 3], N[MEASURE_ROOM * MEASURE_ROOM] = { 0 }, g[MEASURE_ROOM] = { 0 }, t[MEASURE_ROOM]; int m = n - 1; for (int j = 0; j < m; j++) { double s = b[j + 1]; b[j + 1] = s + 1e-5; measure_left(u, n, b, J[j]); b[j + 1] = s; for (int i = 0; i < 3 * n; i++) J[j][i] = (J[j][i] - left[i]) / 1e-5; }
        double tr = 0; for (int j = 0; j < m; j++) { for (int k2 = 0; k2 < m; k2++) for (int i = 0; i < 3 * n; i++) N[j * m + k2] += J[j][i] * J[k2][i]; for (int i = 0; i < 3 * n; i++) g[j] -= J[j][i] * left[i]; tr += N[j * m + j]; } for (int j = 0; j < m; j++) N[j * m + j] += lam * tr / m; if (!measure_solve_n(N, g, m)) break;
        memcpy(t, b, sizeof(double) * n); for (int j = 0; j < m; j++) t[j + 1] += fmax(-.15, fmin(.15, g[j])); double l2[MEASURE_ROOM * 3], h = measure_left(u, n, t, l2); if (h < f) { int done = f - h < 1e-10 * f; memcpy(b, t, sizeof(double) * n); memcpy(left, l2, sizeof(double) * 3 * n); f = h; lam = fmax(lam / 4, 1e-9); if (done) break; } else if ((lam *= 8) > 1e3) break;
    }
    for (int i = 0; i < n; i++) { cs[2 * i] = cos(2 * b[i]); cs[2 * i + 1] = sin(2 * b[i]); } return fmax(.05, fmin(1, (180 - measure_gap(b, n)) / 145) * fmin(1, n / 8.));      // enough when no gap is wider than 35 degrees
}
// The widest gap between the angles, in degrees of the filter (it looks the same again after 180).
static double measure_gap(const double *b, int n) { double s[MEASURE_ROOM], gap = 0; for (int i = 0; i < n; i++) { s[i] = fmod(b[i], M_PI); if (s[i] < 0) s[i] += M_PI; } for (int i = 0; i < n; i++) for (int j = i + 1; j < n; j++) if (s[j] < s[i]) { double t = s[i]; s[i] = s[j]; s[j] = t; } for (int i = 0; i < n; i++) gap = fmax(gap, (i ? s[i] - s[i - 1] : s[0] + M_PI - s[n - 1])); return gap * 180 / M_PI; }

typedef struct { const Measure *m; const uint16_t *raw; uint16_t *out; int stride, part; } ShrinkJob;
static void *measure_rows(void *a_) {
    const ShrinkJob *j = a_; const Measure *m = j->m; int w = m->w, from = m->h * j->part / MEASURE_THREADS, to = m->h * (j->part + 1) / MEASURE_THREADS; float k[4]; for (int i = 0; i < 4; i++) k[i] = 60000 / (m->white - m->black[i]); int num[3] = { 0, 0, 0 }; for (int i = 0; i < 4; i++) num[m->cfa[i]] += 4;
    for (int y = from; y < to; y++) for (int x = 0; x < w; x++) { uint32_t s[4] = { 0, 0, 0, 0 }; for (int r = 0; r < 4; r++) { const uint16_t *p = j->raw + (size_t)(y * 4 + r) * j->stride + x * 4; int q = (r & 1) * 2; s[q] += p[0] + p[2]; s[q + 1] += p[1] + p[3]; } float c[3] = { 0, 0, 0 }; for (int i = 0; i < 4; i++) c[m->cfa[i]] += ((float)s[i] - 4 * m->black[i]) * k[i]; uint16_t *o = j->out + ((size_t)y * w + x) * 3; for (int i = 0; i < 3; i++) { float v = c[i] / num[i]; o[i] = (uint16_t)(v < 0 ? 0 : v > 65535 ? 65535 : v + .5f); } }
    return 0;
}
// How alike the frames are, spot by spot: brightness divided by the root of its mean, which makes the noise even. Spots the sensor could not record are left out.
static void measure_like(float *const *sig, int n, int spots, double *like) {
    memset(like, 0, sizeof(double) * n * n); for (int s = 0; s < spots; s++) { double mean = 0; int ok = 1; for (int i = 0; i < n; i++) { mean += sig[i][s]; if (sig[i][s] < 0) ok = 0; } mean /= n; if (!ok || mean < 40) continue; double v[MEASURE_ROOM]; for (int i = 0; i < n; i++) v[i] = sig[i][s]; for (int i = 0; i < n; i++) for (int j = i; j < n; j++) like[i * n + j] += v[i] * v[j] / mean; } for (int i = 0; i < n; i++) for (int j = 0; j < i; j++) like[i * n + j] = like[j * n + i];
}
// ---- lining the frames up: shake of the hand, and the glass itself, which moves the picture a little ----
static Plane measure_plane(const Measure *m, const uint16_t *f, int step) {          // green, shrunk by `step`, freed of slow changes in brightness so that only edges and texture count
    int w = m->w / step, h = m->h / step, n = w * h, R = 4; float *v = malloc((size_t)n * 4), *t = malloc((size_t)n * 8), *q = t + n;
    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { float s = 0; for (int b = 0; b < step; b++) for (int a = 0; a < step; a++) s += f[((size_t)(y * step + b) * m->w + x * step + a) * 3 + 1]; v[y * w + x] = log2f(s / (step * step) + 60); }
    for (int pass = 0; pass < 2; pass++) for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { float s = 0; int c = 0; for (int d = -R; d <= R; d++) { int a = pass ? x : x + d, b = pass ? y + d : y; if (a < 0 || b < 0 || a >= w || b >= h) continue; s += (pass ? t : v)[b * w + a]; c++; } (pass ? q : t)[y * w + x] = s / c; }
    for (int i = 0; i < n; i++) q[i] = v[i] - q[i];
    for (int i = 0; i < n; i++) v[i] = q[i] / (fabsf(q[i]) + .12f);     // strong edges count little more than weak ones; noise in even areas counts next to nothing
    free(t); return (Plane){ w, h, v };
}
static float measure_at(const Plane *p, float x, float y) { int a = (int)floorf(x), b = (int)floorf(y); if (a < 0 || b < 0 || a >= p->w - 1 || b >= p->h - 1) return -9; float u = x - a, v = y - b; const float *q = p->v + b * p->w + a; return (q[0] * (1 - u) + q[1] * u) * (1 - v) + (q[p->w] * (1 - u) + q[p->w + 1] * u) * v; }
// Where a spot of the photo lies in frame k: t = shift x, y (cells) and turn (radians) about the middle. Returns how well both match, 0 to 1.
static double measure_align(const Plane *a, const Plane *b, int levels, const int *step, int W, int H, double *t) {
    double c = 0; t[0] = t[1] = t[2] = 0; const Plane *p = &a[levels - 1], *q = &b[levels - 1]; double best = -1e30; int R = 7, bx = 0, by = 0;
    for (int dy = -R; dy <= R; dy++) for (int dx = -R; dx <= R; dx++) { double s = 0; for (int y = R; y < p->h - R; y++) for (int x = R; x < p->w - R; x++) s += p->v[y * p->w + x] * q->v[(y + dy) * q->w + x + dx]; if (s > best) { best = s; bx = dx; by = dy; } } t[0] = bx * step[levels - 1]; t[1] = by * step[levels - 1];
    for (int l = levels - 1; l >= 0; l--) { p = &a[l]; q = &b[l]; double z = step[l]; int skip = l ? 1 : 2;
        for (int turn = 0; turn < 12; turn++) { double A[9] = { 0 }, g[3] = { 0 }, sa = sin(t[2]), ca = cos(t[2]), e2 = 0, s2 = 0; for (int y = 2; y < p->h - 2; y += skip) for (int x = 2; x < p->w - 2; x += skip) { double X = (x + .5) * z - .5 * W, Y = (y + .5) * z - .5 * H, u = (ca * X - sa * Y + .5 * W + t[0]) / z - .5, v = (sa * X + ca * Y + .5 * H + t[1]) / z - .5; float i0 = measure_at(q, (float)u, (float)v); if (i0 < -5) continue; float gx = measure_at(q, (float)u + .5f, (float)v) - measure_at(q, (float)u - .5f, (float)v), gy = measure_at(q, (float)u, (float)v + .5f) - measure_at(q, (float)u, (float)v - .5f); if (fabsf(gx) > 4 || fabsf(gy) > 4) continue; double r = p->v[y * p->w + x] - i0, w = 1 / (1 + r * r * 9), J[3] = { gx / z, gy / z, (gx * (-sa * X - ca * Y) + gy * (ca * X - sa * Y)) / z }; for (int i = 0; i < 3; i++) { g[i] += w * J[i] * r; for (int k = 0; k < 3; k++) A[i * 3 + k] += w * J[i] * J[k]; } e2 += w * p->v[y * p->w + x] * i0; s2 += w * .5 * (p->v[y * p->w + x] * p->v[y * p->w + x] + i0 * i0); }
            c = s2 > 0 ? e2 / s2 : 0; for (int i = 0; i < 3; i++) A[i * 4] *= 1 + 1e-6; if (!measure_solve_n(A, g, 3)) break; t[0] += g[0]; t[1] += g[1]; t[2] += g[2]; if (fabs(g[0]) + fabs(g[1]) < .003 * z && fabs(g[2]) * W < .006 * z) break; } }
    return c;
}

// How strongly neighbouring pixels of one colour differ, compared with their brightness. A blurred picture has less of it, in the direction of the blur. Two rows in every sixteen are enough.
static double measure_detail(const Measure *m, const uint16_t *raw, int stride) {
    double diff = 0, sum = 0; for (int y = 6; y + 8 < m->H; y += 16) { const uint16_t *p = raw + (size_t)y * stride, *q = p + 2 * (size_t)stride; uint64_t d = 0, s = 0; for (int x = 0; x < m->W - 2; x++) { int a = p[x], b = p[x + 2], c = q[x], e = q[x + 2]; d += (uint32_t)abs(b + e - a - c) + (uint32_t)abs(c + e - a - b); s += (uint32_t)(a + c); } diff += (double)d; sum += (double)s - (m->W - 2.) * (m->black[0] + m->black[1]); }
    return sum > 0 ? diff / sum : 0;
}
// Takes a frame. Returns 1 if it was kept, 0 if the filter has hardly moved. The best photo so far is brightness x detail: a frame with a third less light, or a
// third less detail, needs half as much more of the other. Bright means that the polarised light is least dimmed.
static const int MEASURE_STEP[3] = { 2, 4, 8 };      // sizes at which frames are lined up, in cells; finer ones would cost most of the time and gain nothing (tests)
static int measure_add(Measure *m, const uint16_t *raw, int stride) {
    int n = m->w * m->h; uint16_t *t = malloc((size_t)n * 6); float *s = malloc(SIG_N * 4); if (!t || !s) { free(t); free(s); return 0; } pthread_t th[MEASURE_THREADS]; ShrinkJob j[MEASURE_THREADS]; int ok[MEASURE_THREADS]; m->seen++;
    for (int i = 0; i < MEASURE_THREADS; i++) { j[i] = (ShrinkJob){ m, raw, t, stride, i }; ok[i] = i && !pthread_create(&th[i], 0, measure_rows, &j[i]); } for (int i = 0; i < MEASURE_THREADS; i++) if (ok[i]) pthread_join(th[i], 0); else measure_rows(&j[i]);
    Plane p[3]; double at3[3] = { 0, 0, 0 }; for (int l = 0; l < 3; l++) p[l] = measure_plane(m, t, MEASURE_STEP[l]); if (m->n) measure_align(m->plane[0], p, 3, MEASURE_STEP, m->w, m->h, at3);
    double bright = 0, sa = sin(at3[2]), ca = cos(at3[2]); int spots = 0; for (int y = 0; y < SIG_H; y++) for (int x = 0; x < SIG_W; x++) {      // the same blocks of the scene in every frame
        double v = 0; int cnt = 0, bad = 0; for (int b = y * m->h / SIG_H; b < (y + 1) * m->h / SIG_H; b += 2) for (int a = x * m->w / SIG_W; a < (x + 1) * m->w / SIG_W; a += 2) { double X = a + .5 - .5 * m->w, Y = b + .5 - .5 * m->h; int u = (int)(ca * X - sa * Y + .5 * m->w + at3[0]), w = (int)(sa * X + ca * Y + .5 * m->h + at3[1]); if (u < 0 || w < 0 || u >= m->w || w >= m->h) { bad += 1000; continue; } const uint16_t *q = t + ((size_t)w * m->w + u) * 3; v += q[1]; bad += q[1] > 57000 || q[0] > 57000 || q[2] > 57000; cnt++; }
        s[y * SIG_W + x] = bad * 50 > cnt ? -1 : (float)(v / cnt); if (bad * 50 <= cnt) { bright += v / cnt; spots++; } }
    bright /= spots ? spots : 1; double score = bright * measure_detail(m, raw, stride); int k = m->n, keep = 1;
    if (score > m->score) { m->score = score; m->when[MEASURE_MOST] = m->seen; memcpy(m->at[MEASURE_MOST], at3, sizeof at3); memcpy(m->f[MEASURE_MOST], t, (size_t)n * 6); memcpy(m->sig[MEASURE_MOST], s, SIG_N * 4); for (int y = 0; y < m->H; y++) memcpy(m->photo + (size_t)y * m->W, raw + (size_t)y * stride, (size_t)m->W * 2); }
    if (k) { double d = 1e30; for (int i = 0; i < m->n; i++) { double e = 0; int c = 0; for (int q = 0; q < SIG_N; q++) if (s[q] >= 0 && m->sig[i][q] > 40) { double z = (s[q] - m->sig[i][q]) / (s[q] + m->sig[i][q] + 40); e += z * z; c++; } d = fmin(d, c ? e / c : 0); } keep = d > 4e-6; }      // 0.4 % away from every other frame, or the filter has hardly moved
    if (keep && k == MEASURE_MOST) {                                     // full: the frame whose neighbours are closest makes room, but never the first, which the others are lined up with
        double best = 1e9; k = -1; for (int i = 1; i < m->n; i++) { double a = 1e9, b = 1e9; for (int q = 0; q < m->n; q++) if (q != i) { double d = hypot(m->cs[2 * i] - m->cs[2 * q], m->cs[2 * i + 1] - m->cs[2 * q + 1]); if (d < a) { b = a; a = d; } else if (d < b) b = d; } if (a + b < best) { best = a + b; k = i; } }
        free(m->f[k]); free(m->sig[k]); for (int l = 0; l < 3; l++) free(m->plane[k][l].v);
    } else if (keep) m->n++;
    if (!keep) { free(t); free(s); for (int l = 0; l < 3; l++) free(p[l].v); return 0; }
    m->f[k] = t; m->sig[k] = s; memcpy(m->plane[k], p, sizeof p); memcpy(m->at[k], at3, sizeof at3); m->when[k] = m->seen;
    double like[MEASURE_ROOM * MEASURE_ROOM], cs[MEASURE_ROOM * 2]; measure_like(m->sig, m->n, SIG_N, like); double c = measure_angles(like, m->when, m->n, cs); if (c > 0) { memcpy(m->cs, cs, sizeof cs); m->cover = fmaxf(m->cover, (float)c); } return 1;
}

// ---- the result ----
typedef struct { const Measure *m; uint16_t *const *f; int n; const double (*t)[3], *cs; int base, part; int8_t *out; float *moved; } SolveJob;
static void *measure_map(void *a_) {
    const SolveJob *j = a_; const Measure *m = j->m; int w = m->w, h = m->h, n = j->n, from = h * j->part / MEASURE_THREADS, to = h * (j->part + 1) / MEASURE_THREADS; double moved = 0; long cells = 0; double sa[MEASURE_ROOM], ca[MEASURE_ROOM]; for (int k = 0; k < n; k++) { sa[k] = sin(j->t[k][2]); ca[k] = cos(j->t[k][2]); }
    for (int y = from; y < to; y++) for (int x = 0; x < w; x++) {
        float v[MEASURE_ROOM][3], g[MEASURE_ROOM]; double X = x + .5 - .5 * w, Y = y + .5 - .5 * h; int have = 0, burnt = 0;
        for (int k = 0; k < n; k++) { float fx = (float)(ca[k] * X - sa[k] * Y + .5 * w + j->t[k][0] - .5), fy = (float)(sa[k] * X + ca[k] * Y + .5 * h + j->t[k][1] - .5); int a = (int)floorf(fx), b = (int)floorf(fy); g[k] = 0; if (a < 0 || b < 0 || a >= w - 1 || b >= h - 1) { if (k != j->base) continue; a = a < 0 ? 0 : w - 2; b = b < 0 ? 0 : b >= h - 1 ? h - 2 : b; fx = (float)a; fy = (float)b; }
            float u = fx - a, q = fy - b; const uint16_t *p = j->f[k] + ((size_t)b * w + a) * 3; for (int i = 0; i < 3; i++) v[k][i] = (p[i] * (1 - u) + p[3 + i] * u) * (1 - q) + (p[3 * w + i] * (1 - u) + p[3 * w + 3 + i] * u) * q; g[k] = 1; have++; burnt += v[k][0] > 58000 || v[k][1] > 58000 || v[k][2] > 58000; }
        double r[3][3] = { { 0 } }; int8_t *o = j->out + ((size_t)y * w + x) * 8; memset(o, 0, 8); if (have < 5) continue;
        double off = 0; for (int pass = 0; pass < 3; pass++) {                 // frames that do not fit in, because a leaf or a wave moved, lose their say
            double A[9] = { 0 }, B[3][3] = { { 0 } }; for (int k = 0; k < n; k++) if (g[k] > 0) { double c[3] = { 1, j->cs[2 * k], j->cs[2 * k + 1] }; for (int a = 0; a < 3; a++) { for (int b = 0; b < 3; b++) A[a * 3 + b] += g[k] * c[a] * c[b]; for (int i = 0; i < 3; i++) B[i][a] += g[k] * c[a] * v[k][i]; } }
            for (int a = 0; a < 3; a++) A[a * 4] += a ? .02 : 1e-9; double D[9], I[3][3]; int good = 1; for (int i = 0; i < 3 && good; i++) { memcpy(D, A, sizeof D); memcpy(I[i], B[i], sizeof I[i]); good = measure_solve_n(D, I[i], 3); if (good) memcpy(r[i], I[i], sizeof I[i]); } if (!good) break;
            off = 0; double ws = 0; for (int k = 0; k < n; k++) if (g[k] > 0) { double e = 0; for (int i = 0; i < 3; i++) { double p = r[i][0] + r[i][1] * j->cs[2 * k] + r[i][2] * j->cs[2 * k + 1], q = (v[k][i] - p) / (fmax(r[i][0], 0) * .03 + 90); e += q * q / 3; } off += g[k] * fmin(e, 25); ws += g[k]; if (pass < 2) g[k] = (float)(1 / (1 + e)); } off /= ws; }
        double sure = burnt ? fmax(0, 1 - burnt / (.35 * have)) : 1; sure *= 1 / (1 + fmax(0, off - 1) * .5);      // burnt-out or restless spots: rather no effect than a wrong one
        for (int i = 0; i < 3; i++) for (int s = 0; s < 2; s++) { double q = r[i][0] > 30 ? r[i][1 + s] / r[i][0] * sure : 0; o[s * 3 + i] = (int8_t)lround(127 * fmax(-1, fmin(1, q))); } o[6] = (int8_t)lround(127 * sure); moved += off; cells++;
    }
    j->moved[j->part] = cells ? (float)(moved / cells) : 0; return 0;
}
// Works out S1 / S0 and S2 / S0 for every cell of m->photo: 8 signed bytes per cell (red, green, blue of the first, of the second, how sure, 0), 127 = 1.
// turn: cosine and sine of twice the filter's angle in the photo. The angle is counted so that at 0 the filter would block most of the polarised light.
// Returns 0 and leaves a reason in m->msg if it did not work out.
static int measure_solve(Measure *m, int8_t *out, float *turn) {
    int n = m->n; if (n < 6 || m->cover < .9f) { snprintf(m->msg, sizeof m->msg, "%s", m->cover > 0 ? "Turn the filter further next time, a good half turn." : "Nothing changed while measuring. Turn the filter a good half turn. A camera filter works from one side only, so try it the other way round too."); return 0; }
    uint16_t *f[MEASURE_ROOM]; float *sig[MEASURE_ROOM]; double at[MEASURE_ROOM][3], when[MEASURE_ROOM], like[MEASURE_ROOM * MEASURE_ROOM]; int base = -1; for (int k = 0; k <= n; k++) { int q = k < n ? k : MEASURE_MOST; f[k] = m->f[q]; sig[k] = m->sig[q]; memcpy(at[k], m->at[q], sizeof at[k]); when[k] = m->when[q]; if (base < 0 && when[k] == m->when[MEASURE_MOST]) base = k; }
    if (base == n) n++; measure_like(sig, n, SIG_N, like); if (measure_angles(like, when, n, m->cs) <= 0) { snprintf(m->msg, sizeof m->msg, "The filter's angle could not be found. Hold the phone still and turn more slowly."); return 0; }      // the photo has its own angle, even if it was no news when it came in
    // every frame compared with the one that stays the photo: back from there to the first frame, then on to the other
    double t[MEASURE_ROOM][3]; const double *b = at[base]; for (int k = 0; k < n; k++) { double r = at[k][2] - b[2]; t[k][0] = at[k][0] - (cos(r) * b[0] - sin(r) * b[1]); t[k][1] = at[k][1] - (sin(r) * b[0] + cos(r) * b[1]); t[k][2] = r; }
    pthread_t th[MEASURE_THREADS]; SolveJob j[MEASURE_THREADS]; int ok[MEASURE_THREADS]; float moved[MEASURE_THREADS]; for (int i = 0; i < MEASURE_THREADS; i++) { j[i] = (SolveJob){ m, f, n, t, m->cs, base, i, out, moved }; ok[i] = i && !pthread_create(&th[i], 0, measure_map, &j[i]); } for (int i = 0; i < MEASURE_THREADS; i++) if (ok[i]) pthread_join(th[i], 0); else measure_map(&j[i]);
    // Count angles from the direction in which the filter blocks most of the polarised light: weighted by how much of it there is
    double sx = 0, sy = 0, rc = 1, rs = 0; long c = (long)m->w * m->h; const uint16_t *light = f[base]; for (long i = 0; i < c; i++) { const int8_t *o = out + i * 8; double w = light[3 * i + 1]; sx += o[1] * w; sy += o[4] * w; } double l = hypot(sx, sy); if (l > 0) { rc = -sx / l; rs = -sy / l; }
    for (long i = 0; i < c; i++) { int8_t *o = out + i * 8; for (int q = 0; q < 3; q++) { double p = o[q], s = o[3 + q]; o[q] = (int8_t)lround(fmax(-127, fmin(127, p * rc + s * rs))); o[3 + q] = (int8_t)lround(fmax(-127, fmin(127, -p * rs + s * rc))); } }
    double p = m->cs[2 * base], s = m->cs[2 * base + 1]; turn[0] = (float)(p * rc + s * rs); turn[1] = (float)(-p * rs + s * rc); double still = 0; for (int i = 0; i < MEASURE_THREADS; i++) still += moved[i] / MEASURE_THREADS; snprintf(m->msg, sizeof m->msg, "%d frames, restlessness %.1f", n, still); return 1;
}

// The map as a file next to the photo: "KPOL", version, cells across and down, cosine and sine of the angle, then 8 bytes per cell. About 6 MB.
static int measure_store(const char *path, const int8_t *map, int w, int h, const float *turn) {
    FILE *f = fopen(path, "wb"); if (!f) return 0; int32_t head[4] = { 0x4c4f504b, 1, w, h }; size_t n = (size_t)w * h * 8; int ok = fwrite(head, 4, 4, f) == 4 && fwrite(turn, 4, 2, f) == 2 && fwrite(map, 1, n, f) == n; ok &= !fclose(f); if (!ok) remove(path); return ok;
}
// Reads it back; 0 if there is none or it does not belong to a photo of W x H pixels. The result is malloc'd.
static int8_t *measure_load(const char *path, int W, int H, int *w, int *h, float *turn) {
    FILE *f = fopen(path, "rb"); if (!f) return 0; int32_t head[4]; int8_t *map = 0; if (fread(head, 4, 4, f) == 4 && head[0] == 0x4c4f504b && head[1] == 1 && head[2] == W / MEASURE_CELL && head[3] == H / MEASURE_CELL && head[2] > 0 && head[3] > 0 && fread(turn, 4, 2, f) == 2 && fabsf(turn[0]) <= 1.01f && fabsf(turn[1]) <= 1.01f) {
        size_t n = (size_t)head[2] * head[3] * 8; map = malloc(n); if (map && fread(map, 1, n, f) != n) { free(map); map = 0; } *w = head[2]; *h = head[3]; } fclose(f); return map;
}
