// Where the light in a picture is polarised, for the filters in front of the lens (shaders/filter.comp). A camera does not record it, so it is estimated from
// what is known: blue sky is polarised, clouds are not; water mirrors the sky; small bright spots on darker ground are reflections.
// Works on cells of 16 sensor pixels, about 255 x 191 for a photo (32 in the viewfinder, where it has to be quick). Exact edges come later, from every pixel's own colour. Plain C, no graphics chip needed.
#pragma once
#include <math.h>
#include <stdlib.h>
#include <string.h>

enum { F_NONE, F_POLARISER, F_CASE, F_SCREEN, F_SLEEVE, F_RED_GREEN, F_RED_BLUE, F_PINK_ORANGE, F_BLUE_YELLOW, F_BLUE_LIME, F_COUNT };      // same order as Filter.kt
enum { ON_SKY, ON_WATER, ON_SHINE };        // where a filter works: open sky; also water and glass that mirror it; also everything that glitters
#define POLAR_SKY .60f                      // polarised share of a deep blue sky. Real ones reach 0.8 at right angles to the sun and nothing around it; 0.5 to 0.6 matched the video
#define POLAR_SHINE .90f

// ---- the filters: delay in nm over the upright picture, measured from its centre in units of the long side: weights of 1, u, v, uu, uv, vv ----
// The CD case is read off the video (sky colours with and without it), the screen protector shows the rings that stretched film shows close to the eye.
static const double PLATE[F_COUNT][6] = { [F_CASE] = { 938, 799, -25, -535, 1047, 708 }, [F_SCREEN] = { 1114, 600, 2727, 1500, 0, 2933 }, [F_SLEEVE] = { 800, 90, 0, 0, 0, 0 } };

static float polar_body(int filter) { return filter >= F_RED_GREEN ? .3f : 1; }      // what `body` starts with
static int polar_plastic(int filter) { return filter >= F_CASE && filter <= F_SLEEVE; }

// The delay pattern in coordinates of the whole photo as it lies in the file (0..1): turned with the filter, moved, and turned upright. `body` = thickness.
static void polar_plate(int filter, double turn, const float *move, double body, int orient, double W, double H, double *o) {
    double L = W > H ? W : H, w = orient == 6 || orient == 8 ? H : W, h = orient == 6 || orient == 8 ? W : H, c = cos(turn), s = sin(turn);
    double U[3], V[3];                      // upright position = [0] + [1] x + [2] y
    switch (orient) { case 6: U[0] = 1; U[1] = 0; U[2] = -1; V[0] = 0; V[1] = 1; V[2] = 0; break; case 3: U[0] = 1; U[1] = -1; U[2] = 0; V[0] = 1; V[1] = 0; V[2] = -1; break;
        case 8: U[0] = 0; U[1] = 0; U[2] = 1; V[0] = 1; V[1] = -1; V[2] = 0; break; default: U[0] = 0; U[1] = 1; U[2] = 0; V[0] = 0; V[1] = 0; V[2] = 1; }
    U[0] -= .5 + move[0]; V[0] -= .5 + move[1]; double a[3], b[3]; for (int i = 0; i < 3; i++) { double u = U[i] * w / L, v = V[i] * h / L; a[i] = c * u + s * v; b[i] = -s * u + c * v; }
    const double *k = PLATE[filter];
    o[0] = k[0] + k[1] * a[0] + k[2] * b[0] + k[3] * a[0] * a[0] + k[4] * a[0] * b[0] + k[5] * b[0] * b[0];
    for (int i = 1; i < 3; i++) { o[i] = k[1] * a[i] + k[2] * b[i] + 2 * k[3] * a[0] * a[i] + k[4] * (a[0] * b[i] + a[i] * b[0]) + 2 * k[5] * b[0] * b[i]; }
    o[3] = k[3] * a[1] * a[1] + k[4] * a[1] * b[1] + k[5] * b[1] * b[1]; o[4] = 2 * k[3] * a[1] * a[2] + k[4] * (a[1] * b[2] + a[2] * b[1]) + 2 * k[5] * b[1] * b[2]; o[5] = k[3] * a[2] * a[2] + k[4] * a[2] * b[2] + k[5] * b[2] * b[2];
    for (int i = 0; i < 6; i++) o[i] *= body;
}

// ---- finding the sky ----
static int polar_solve(double A[6][9]) {    // six equations with three right sides
    for (int c = 0; c < 6; c++) {
        int m = c; for (int r = c + 1; r < 6; r++) if (fabs(A[r][c]) > fabs(A[m][c])) m = r;
        if (fabs(A[m][c]) < 1e-9) return 0;
        if (m != c) for (int k = 0; k < 9; k++) { double t = A[c][k]; A[c][k] = A[m][k]; A[m][k] = t; }
        for (int r = 0; r < 6; r++) if (r != c) { double q = A[r][c] / A[c][c]; for (int k = c; k < 9; k++) A[r][k] -= q * A[c][k]; }
    }
    for (int r = 0; r < 6; r++) for (int k = 6; k < 9; k++) A[r][k] /= A[r][r];
    return 1;
}
static float polar_step(float a, float b, float x) { float t = (x - a) / (b - a); t = t < 0 ? 0 : t > 1 ? 1 : t; return t * t * (3 - 2 * t); }
// how blue a colour is: -1 .. 1, grey = 0
static float polar_blue(const float *c) { return (c[2] - c[0]) / (c[2] + c[0] + 1e-4f); }
// Share of plain sky light k in a colour c: its distance from white (length 1), measured along the sky's. Same as in filter.comp.
static float polar_share(const float *c, const float *k, const float *white) {
    float cb = c[0] * white[0] + c[1] * white[1] + c[2] * white[2], kb = k[0] * white[0] + k[1] * white[1] + k[2] * white[2], e = .00083f * kb * kb, a = 0, b = 0; for (int i = 0; i < 3; i++) { float d = k[i] - kb * white[i]; a += c[i] * d; b += d * d; }
    float s = (a + e * fminf(cb / fmaxf(kb, 1e-6f), 1)) / (b + e + 1e-12f); return s < 0 ? 0 : s > 1 ? 1 : s;
}
// Smooth colour of the sky without clouds: a quadratic surface through the logarithm of the chosen cells (`on`). Cells whiter than their surroundings are thin
// cloud and lose their say step by step. 1500 cells spread over the sky say as much as all of them.
typedef struct { float q[6][3], lo[3], hi[3]; } SkyColour;
static void polar_basis(int i, int w, int h, float *b) { float x = (i % w + .5f) / w - .5f, y = (i / w + .5f) / h - .5f; b[0] = 1; b[1] = x; b[2] = y; b[3] = x * x; b[4] = x * y; b[5] = y * y; }
// The surface for every cell, into the first three numbers of the map. Along a row, the exponential of a quadratic is a product of two growing factors, so only
// three exponentials per row and colour are needed.
static void polar_sky_map(const SkyColour *s, int w, int h, float *map) {
    for (int c = 0; c < 3; c++) { double q[6], lo = exp(s->lo[c]), hi = exp(s->hi[c]), d = 1. / w, x = .5 * d - .5, more = 0; for (int j = 0; j < 6; j++) q[j] = s->q[j][c]; more = exp(2 * q[3] * d * d);
        for (int r = 0; r < h; r++) { double y = (r + .5) / h - .5, v = exp(q[0] + q[1] * x + q[2] * y + q[3] * x * x + q[4] * x * y + q[5] * y * y), k = exp(d * (q[1] + q[4] * y + q[3] * (2 * x + d))); float *m = map + (size_t)12 * r * w + c; for (int i = 0; i < w; i++, m += 12) { *m = (float)(v < lo ? lo : v > hi ? hi : v); v *= k; k *= more; } } }
}
static int polar_fit(const float *cell, const unsigned char *on, int w, int h, SkyColour *s) {
    enum { MOST = 1500 }; float B[MOST][6], V[MOST][3]; int n = w * h, all_ = 0, m = 0; for (int i = 0; i < n; i++) all_ += on[i]; if (all_ < 12) return 0;
    double step = fmax(1, all_ / (double)MOST), next = 0; int k = 0; for (int i = 0; i < n && m < MOST; i++) if (on[i] && k++ >= next) { next += step; polar_basis(i, w, h, B[m]); for (int c = 0; c < 3; c++) V[m][c] = logf(fmaxf(cell[4 * i + c], 1e-4f)); m++; }
    for (int c = 0; c < 3; c++) { s->lo[c] = 1e9f; s->hi[c] = -1e9f; for (int i = 0; i < m; i++) { s->lo[c] = fminf(s->lo[c], V[i][c]); s->hi[c] = fmaxf(s->hi[c], V[i][c]); } }
    for (int turn = 0; turn < 4; turn++) {
        double A[6][9] = { { 0 } };
        for (int i = 0; i < m; i++) {
            const float *b = B[i], *v = V[i]; float g = 1; if (turn) { float d[3]; for (int c = 0; c < 3; c++) { d[c] = v[c]; for (int j = 0; j < 6; j++) d[c] -= b[j] * s->q[j][c]; } float white = d[0] - d[2]; g = 1 / (1 + (white > 0 ? 900 : 100) * white * white + 25 * d[1] * d[1]); }
            for (int r = 0; r < 6; r++) { for (int c = 0; c < 6; c++) A[r][c] += g * b[r] * b[c]; for (int c = 0; c < 3; c++) A[r][6 + c] += g * b[r] * v[c]; }
        }
        for (int r = 0; r < 6; r++) A[r][r] += r ? 1e-3 * m : 1e-9;          // a small patch of sky says little about its curvature: keep it flat then
        if (!polar_solve(A)) return 0;
        for (int r = 0; r < 6; r++) for (int c = 0; c < 3; c++) s->q[r][c] = (float)A[r][6 + c];
    }
    return 1;
}
// Spreads from the cells marked 1 to neighbours that `may` be reached; marks them 1 as well. may = 2: only from a calm cell, so never across an edge.
// Through restless cells (twigs, edges) it gets no further than 4 cells from calm sky, or it would creep over a hazy mountain.
static void polar_flood(unsigned char *on, const unsigned char *may, const float *rough, int w, int h) {
    int n = w * h, from = 0, to = 0, *q = malloc((size_t)n * (sizeof(int) + 1)); if (!q) return; unsigned char *far_ = (unsigned char *)(q + n); for (int i = 0; i < n; i++) { far_[i] = 0; if (on[i]) q[to++] = i; }
    while (from < to) { int i = q[from++], x = i % w, y = i / w, k[4] = { x ? i - 1 : -1, x < w - 1 ? i + 1 : -1, y ? i - w : -1, y < h - 1 ? i + w : -1 };
        for (int j = 0; j < 4; j++) { int p = k[j]; if (p < 0 || on[p] || !(may[p] == 1 || (may[p] && rough[i] < .15f))) continue; int d = rough[p] < .15f ? 0 : far_[i] + 1; if (d > 4) continue; on[p] = 1; far_[p] = (unsigned char)d; q[to++] = p; } }
    free(q);
}
// The largest or smallest value within r cells; two passes, along and across.
static void polar_reach(float *a, float *t, int w, int h, int r, int most) {
    for (int pass = 0; pass < 2; pass++) { const float *s = pass ? t : a; float *o = pass ? a : t; int d = pass ? w : 1, len = pass ? h : w; for (int i = 0; i < w * h; i++) { int at = pass ? i / w : i % w; float v = s[i]; for (int j = -r; j <= r; j++) if (at + j >= 0 && at + j < len) { float q = s[i + j * d]; v = most ? fmaxf(v, q) : fminf(v, q); } o[i] = v; } }
}
// Numbers the connected groups of the marked cells from 1 (0 = not marked) and returns how many there are; size[g] = their cells, at most `room` groups.
static int polar_groups(const unsigned char *on, int w, int h, int *id, int *size, int room) {
    int n = w * h, g = 0, *st = malloc((size_t)n * sizeof(int)); memset(id, 0, (size_t)n * sizeof(int)); if (!st) return 0;
    for (int s = 0; s < n && g < room - 1; s++) if (on[s] && !id[s]) { int top = 0; size[++g] = 0; id[s] = g; st[top++] = s; while (top) { int i = st[--top], x = i % w, y = i / w, k[4] = { x ? i - 1 : -1, x < w - 1 ? i + 1 : -1, y ? i - w : -1, y < h - 1 ? i + w : -1 }; size[g]++; for (int j = 0; j < 4; j++) if (k[j] >= 0 && on[k[j]] && !id[k[j]]) { id[k[j]] = g; st[top++] = k[j]; } } }
    free(st); return g;
}
// cell: average colour and darkest spot of every cell. brush: what the user painted, -127 .. 127, or 0. map: twelve numbers per cell, see filter.comp.
// white: becomes the colour of the clouds, length 1.
// Returns the share of the picture that is sky.
static float polar_estimate(const float *cell, int w, int h, int orient, int where, const signed char *brush, float *map, float *white) {
    int n = w * h, side = orient == 6 || orient == 8, len = side ? w : h, wide = side ? h : w; float *Y = malloc((size_t)n * 4 * 5), *blue = Y + n, *rough = Y + 2 * n, *t = Y + 3 * n, *L = Y + 4 * n; unsigned char *on = calloc((size_t)n, 3), *may = on + n, *sky = on + 2 * n;
    #define UP(line, down) (orient == 6 ? (line) * w + (down) : orient == 8 ? (line) * w + w - 1 - (down) : orient == 3 ? (h - 1 - (down)) * w + (line) : (down) * w + (line))      // cells of one line, counted from the upper edge of the upright picture
    for (int i = 0; i < n; i++) { Y[i] = (cell[4 * i] + cell[4 * i + 1] + cell[4 * i + 2]) / 3; blue[i] = polar_blue(cell + 4 * i); L[i] = log2f(Y[i] + 1e-4f); }
    for (int i = 0; i < n; i++) { int x = i % w, y = i / w; float m = 0; if (x) m = fmaxf(m, fabsf(L[i] - L[i - 1])); if (x < w - 1) m = fmaxf(m, fabsf(L[i] - L[i + 1])); if (y) m = fmaxf(m, fabsf(L[i] - L[i - w])); if (y < h - 1) m = fmaxf(m, fabsf(L[i] - L[i + w])); rough[i] = m; }
    // 1. Open sky: going down from the upper edge until something stands in the way. An object is darker than the sky before it without being bluer; the blue
    //    behind a cloud is darker too, but bluer. Wires and twigs are forgiven.
    int hist[64] = { 0 }, cnt = 0; for (int i = 0; i < n; i++) { int b = (int)((L[i] + 14) * 4); hist[b < 0 ? 0 : b > 63 ? 63 : b]++; } float bright = 0; for (int b = 63; b >= 0; b--) { cnt += hist[b]; if (cnt >= n / 10) { bright = b / 4.f - 14; break; } }
    for (int a = 0; a < wide; a++) {
        float ref = -99, tint = 0, bad = 0;
        for (int d = 0; d < len; d++) {
            int i = UP(a, d); int ok = blue[i] > -.08f && L[i] > bright - 2.2f && (ref < -50 || L[i] > ref - .24f || (blue[i] > tint + .04f && L[i] > ref - 1.6f));
            if (!ok) { if (++bad > .05f * len) break; continue; }
            bad = fmaxf(0, bad - .1f); if (ref < -50) { ref = L[i]; tint = blue[i]; } else { ref += .3f * (L[i] - ref); tint += .3f * (blue[i] - tint); } sky[i] = 1;
        }
    }
    // 2. The largest calm, blue patch of open sky tells its colour. With a tree overhead no sky is open; then it is the largest bright one anywhere.
    enum { ROOM = 2000 }; static __thread int size[ROOM]; static __thread float sum[ROOM]; int *id = malloc((size_t)n * sizeof(int)), found = 0, main_ = 0, groups = 0; SkyColour s; float share = 0; white[0] = white[1] = white[2] = .57735f;
    for (int turn = 0; turn < 2 && !main_; turn++) { for (int i = 0; i < n; i++) on[i] = rough[i] < .15f && (turn ? blue[i] > .1f && L[i] > bright - .7f : sky[i] && blue[i] > .08f); groups = polar_groups(on, w, h, id, size, ROOM); for (int g = 1; g <= groups; g++) if (size[g] > (main_ ? size[main_] : n / (turn ? 100 : 200))) main_ = g; }
    if (main_) { for (int i = 0; i < n; i++) on[i] = id[i] == main_; found = polar_fit(cell, on, w, h, &s); }
    // 3. Other patches between clouds, behind branches or beside a tower belong to it if they are as bright, or darker but bluer. A bluish wall is neither.
    //    Open sky may be darker still: seen from one patch, the surface can be far off at the other end of the picture until that end is part of it.
    #define LIKE(i, kb, bk) (blue[i] > (bk) + .03f ? Y[i] > (sky[i] ? .15f : .35f) * (kb) : Y[i] > .8f * (kb))
    for (int again = 0; again < 3 && found; again++) {
        for (int i = 0; i < n; i++) on[i] = rough[i] < .15f && blue[i] > .08f; groups = polar_groups(on, w, h, id, size, ROOM); memset(sum, 0, sizeof sum);
        polar_sky_map(&s, w, h, map); for (int i = 0; i < n; i++) { float *m = map + 12 * i; m[7] = polar_share(cell + 4 * i, m, white); if (id[i]) { float kb = (m[0] + m[1] + m[2]) / 3, bk = polar_blue(m); sum[id[i]] += LIKE(i, kb, bk) && (m[7] > .45f || blue[i] > bk + .1f); } }
        for (int i = 0; i < n; i++) on[i] = id[i] && size[id[i]] >= 6 && sum[id[i]] > .6f * size[id[i]]; if (again < 2) found = polar_fit(cell, on, w, h, &s);
    }
    // A patch behind a cable or a branch may be darker than the surface says. Then the sky on the other side of the obstacle, 3 or 5 cells away, decides.
    for (int again = 0; again < 6 && found; again++) {
        int more = 0; memset(sum, 0, sizeof sum);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { int i = y * w + x; if (!id[i] || on[i] || size[id[i]] < 6) continue; for (int k = 0; k < 8; k++) { int d = k & 4 ? 5 : 3, u = x + (k & 1 ? 0 : k & 2 ? d : -d), v = y + (k & 1 ? k & 2 ? d : -d : 0); if (u < 0 || v < 0 || u >= w || v >= h) continue; int j = v * w + u; if (on[j]) sum[id[i]] += fabsf(L[i] - L[j]) < .2f && fabsf(blue[i] - blue[j]) < .06f ? 1 : -2; } }
        for (int i = 0; i < n; i++) if (id[i] && !on[i] && sum[id[i]] >= 4) { on[i] = 1; more = 1; } if (!more) break;
    }
    // From there on to thin branches, through clouds as long as the sky above them is open, and wherever the sky changes only gradually
    for (int i = 0; i < n && found; i++) { const float *m = map + 12 * i; float kb = (m[0] + m[1] + m[2]) / 3, bk = polar_blue(m); may[i] = m[7] > .45f && LIKE(i, kb, bk) ? 1 : rough[i] >= .15f && m[7] > .3f ? 1 : sky[i] && Y[i] > .8f * kb ? 1 : sky[i] && rough[i] < .15f && Y[i] > .3f * kb && blue[i] > .4f * bk ? 2 : 0; }
    if (found) polar_flood(on, may, rough, w, h); else { memset(on, 0, (size_t)n); for (int i = 0; i < n; i++) map[12 * i] = map[12 * i + 1] = map[12 * i + 2] = map[12 * i + 7] = 0; }
    memcpy(sky, on, (size_t)n); for (int i = 0; i < n; i++) share += sky[i] / (float)n; free(id);
    // The camera's idea of white is rarely exactly that of the clouds. Take theirs if there are some: brighter than the plain sky and less blue
    if (found) {
        float c[3] = { 0, 0, 0 }, k = 0; for (int i = 0; i < n; i++) if (sky[i]) { const float *m = map + 12 * i; float kb = (m[0] + m[1] + m[2]) / 3, bk = polar_blue(m), g = polar_step(1.2f, 1.8f, Y[i] / kb) * polar_step(.75f, .45f, blue[i] / fmaxf(bk, .05f)); if (blue[i] > -.1f && g > 0) { k += g; for (int j = 0; j < 3; j++) c[j] += g * cell[4 * i + j] / Y[i]; } }
        float sure = polar_step(0, .004f * n, k), l = 0; if (k > 0) for (int j = 0; j < 3; j++) { white[j] = 1 - sure + sure * c[j] / k; l += white[j] * white[j]; } if (k > 0) for (int j = 0; j < 3; j++) white[j] /= sqrtf(l);
        if (sure > 0) for (int i = 0; i < n; i++) map[12 * i + 7] = polar_share(cell + 4 * i, map + 12 * i, white);
    }
    // 4. Water, glass and haze: everything else that holds the sky's colour. Without a sky in the picture, the bluest calm cells stand in for it.
    if (where >= ON_WATER) {
        float k[3] = { 0, 0, 0 }; int m = 0; for (int i = 0; i < n; i++) if (found ? sky[i] && map[12 * i + 7] > .7f : blue[i] > .1f && rough[i] < .3f) { m++; for (int c = 0; c < 3; c++) k[c] += (found ? map[12 * i + c] : cell[4 * i + c]); }
        if (m > n / 300) { for (int c = 0; c < 3; c++) k[c] /= (float)m; for (int i = 0; i < n; i++) if (!sky[i]) { float a = polar_share(cell + 4 * i, k, white); if (a > .12f) { memcpy(map + 12 * i, k, 12); map[12 * i + 7] = a; on[i] = 1; } } }
    }
    // 5. How strongly: the bluer the sky, the more polarised; haze and thin cloud wash out both
    for (int i = 0; i < n; i++) t[i] = on[i] ? POLAR_SKY * polar_step(.08f, .27f, polar_blue(map + 12 * i)) : 0;
    // The pixels decide where the sky ends, so it may reach one cell further. Colour cannot tell it from land that is bluish too, such as hazy hills or grey
    // walls: along such a border a pixel has to be brighter than halfway between both.
    for (int i = 0; i < n; i++) { float *m = map + 12 * i; m[3] = t[i]; m[8] = m[9] = m[10] = m[11] = 0; if (on[i] || !found) continue; int x = i % w, y = i / w; for (int b = -1; b <= 1; b++) for (int a = -1; a <= 1; a++) { int p = x + a, q = y + b; if (p >= 0 && q >= 0 && p < w && q < h) m[3] = fmaxf(m[3], t[q * w + p]); } }
    for (int i = 0; i < n && found; i++) if (!on[i] && map[12 * i + 7] > .3f && ((i % w && on[i - 1]) || (i % w < w - 1 && on[i + 1]) || (i >= w && on[i - w]) || (i < n - w && on[i + w]))) {
        float sum_[2] = { 0, 0 }; int num[2] = { 0, 0 }, x = i % w, y = i / w; for (int pass = 0; pass < 2; pass++) { float half2 = 0; if (pass) { float up_ = num[1] ? sum_[1] / num[1] : 1; if (!num[0] || up_ < 1.12f * sum_[0] / num[0]) break; half2 = .5f * (sum_[0] / num[0] + up_); }      // only clouds nearby: the calculated sky counts
            for (int b = -3; b <= 3; b++) for (int a = -3; a <= 3; a++) { int p = x + a, q = y + b; if (p < 0 || q < 0 || p >= w || q >= h) continue; int j = q * w + p; float *m = map + 12 * j; if (pass) m[8] = fmaxf(m[8], half2); else if (on[j] ? rough[j] < .12f : m[7] > .3f && rough[j] < .3f) { float kb = m[0] * white[0] + m[1] * white[1] + m[2] * white[2], cb = cell[4 * j] * white[0] + cell[4 * j + 1] * white[1] + cell[4 * j + 2] * white[2]; sum_[on[j]] += cb / fmaxf(kb, 1e-6f); num[on[j]]++; } } }
    }
    // 6. Shine: the darkest spots nearby, then the brightest of those. What rises above that level is smaller than two cells, so it glitters; a white wall does not.
    for (int i = 0; i < n; i++) t[i] = cell[4 * i + 3];
    if (where >= ON_SHINE) { polar_reach(t, rough, w, h, 1, 0); polar_reach(t, rough, w, h, 1, 1); }
    for (int i = 0; i < n; i++) { float *m = map + 12 * i; m[4] = t[i] * 1.1f; m[5] = where >= ON_SHINE && !sky[i] ? POLAR_SHINE : 0; m[6] = brush ? brush[i] / 127.f : 0; }
    #undef UP
    #undef LIKE
    free(Y); free(on); return share;
}
