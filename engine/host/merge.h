// Many short RAW frames become one photo with little noise. A phone's lens is tiny: at night one frame of 1/30 second holds so little light that noise drowns everything.
// Eight or sixteen of them hold as much as a long exposure, but none is blurred, because each is moved into place first.
//   merge_new, merge_add for every frame, merge_finish, merge_free
// 1. How the hand moved between two frames: three angles (tilt, pan, roll) of the camera, and how far its stabiliser shifted the lens, found on brightness reduced to 32, 16, 8 and
//    4 pixels. A turn moves the corners differently from the middle; a stabiliser holds only the middle still. Shifting alone would be off by several pixels in the corners.
// 2. What that leaves over (things close by, the sensor's rows being read one after another): a small shift per 64 x 64 pixels, held back wherever noise hides the truth.
// 3. Then it is read at exactly those places, each colour on its own. No colours are guessed: the result is a RAW picture again.
// 4. Whatever moved in the scene differs by more than noise allows, compared over 8 and over 32 pixels. There the frame does not count.
// Plain C, every frame is worked in as it comes; only the sums are kept.
#pragma once
#include <math.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stddef.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

enum { MERGE_THREADS = 5, MERGE_PARTS = 20, MERGE_LEVELS = 4, MERGE_FLOW = 64 };
typedef struct { int w, h; float *v; } MPlane;
typedef struct {
    int W, H, cfa[4], n; float black, white, S, O, dark[4], f, sharp;      // S, O: noise of one frame (S x light + O, light 0 .. 1); f: focal length in pixels; sharp: detail of the first frame
    MPlane lum[MERGE_LEVELS], now[MERGE_LEVELS]; float *cell, *fresh; int cw, ch;      // the first frame and the newest one: brightness at four sizes in units of its noise, and 4 x 4 pixel means in three colours
    uint32_t *num; float *den; int tw, th, fw, fh; double turn[5], frames;             // sums, weights per tile; the last frame's angles and lens shift (in focal lengths); frames that counted, on average over the picture
    struct HotJob_ *hot; struct HotSpot_ *first; int hots;                             // pixels that stand out in the newest frame, and in the first one
    float *lin, *flow, *move, *diff, *trust, *sure, *next, *store;                     // room to work in; all of it is one piece of memory, asked for before the first frame, so nothing can run out later
} Merge;
// A phone has fast and slow cores. The work is cut into more parts than there are threads, and whoever has finished takes the next one: nobody waits for the slowest core.
typedef struct { void *(*work)(void *); char *jobs; size_t size; atomic_int next; } MergePool;
static void *merge_pull(void *a_) { MergePool *p = a_; for (int i; (i = atomic_fetch_add(&p->next, 1)) < MERGE_PARTS;) p->work(p->jobs + (size_t)i * p->size); return 0; }
static void merge_share(void *(*work)(void *), void *jobs, size_t size, int threads) { MergePool p = { work, jobs, size, 0 }; pthread_t t[MERGE_THREADS]; int ok[MERGE_THREADS]; for (int i = 1; i < threads; i++) ok[i] = !pthread_create(&t[i], 0, merge_pull, &p); merge_pull(&p); for (int i = 1; i < threads; i++) if (ok[i]) pthread_join(t[i], 0); }

// ---- pixels that are always too bright ----
// Every sensor has some. In a merged photo one of them would leave a trail of coloured dots, because the hand moves and the pixel does not. Two ways to know them:
// one frame: it stands far above its neighbours of the same colour although no light reached the pixels that touch it. Light that came through a lens, even from a star, always
//   spreads. The same rule as `cool` in shaders/raw.comp, which cleans long exposures;
// two frames: it stands out at the same place of the sensor again although the scene has moved on. That finds them in busy places too. The first frame is corrected afterwards.
enum { MERGE_HOT = 512 };
typedef struct HotSpot_ { uint32_t x, y; uint16_t was, to; uint8_t sure, again; } HotSpot;
typedef struct HotJob_ { const Merge *m; const uint16_t *raw; int stride, part, n; HotSpot spot[MERGE_HOT]; } HotJob;
static float merge_ring(const uint16_t *p, int stride, float *inner, int *top) {      // means of the 8 nearest pixels of the same colour and of the 16 around those
    int s = 0, o = 0, t = 0; for (int y = -2; y <= 2; y++) for (int x = -2; x <= 2; x++) { int v = p[2 * (y * (ptrdiff_t)stride + x)]; if (abs(x) == 2 || abs(y) == 2) o += v; else if (x || y) { s += v; if (v > t) t = v; } } *inner = s / 8.f; *top = t; return o / 16.f;
}
static float merge_sigma(const Merge *m, float v) { float span = m->white - m->black, l = v - m->black; return sqrtf(m->S * (l > 0 ? l : 0) * span + m->O * span * span); }
static void *merge_hot(void *a_) {      // lists what stands out by 8 times the noise, and whether one frame is enough to be sure
    HotJob *j = a_; const Merge *m = j->m; const int W = m->W, st = j->stride, least = (int)(8 * merge_sigma(m, m->black)) + 1; j->n = 0;
    for (int y = m->H * j->part / MERGE_PARTS; y < m->H * (j->part + 1) / MERGE_PARTS; y++) { if (y < 6 || y >= m->H - 6) continue; const uint16_t *p = j->raw + (size_t)y * st;
        for (int x = 6; x < W - 6; x++) if (p[x] > p[x - 2] + least && p[x] > p[x + 2] + least && j->n < MERGE_HOT) { float in, no; int top, any; const uint16_t *q = p + x; float out = merge_ring(q, st, &in, &top), sig = merge_sigma(m, out), up = *q - out; if (*q - top <= 8 * sig) continue;
            float ob = merge_ring(p + (x ^ 1), st, &no, &any), ov = merge_ring(j->raw + (size_t)(y ^ 1) * st + x, st, &no, &any), side = (float)(q[-1] > q[1] ? q[-1] : q[1]), over = (float)(q[-st] > q[st] ? q[-st] : q[st]);
            j->spot[j->n++] = (HotSpot){ (uint32_t)x, (uint32_t)y, *q, (uint16_t)(in + .5f), *q - top > 12 * sig && in - out < .005f * up + .7f * sig && side - ob < .03f * up + 1.5f * merge_sigma(m, ob) && over - ov < .03f * up + 1.5f * merge_sigma(m, ov), 0 }; } }
    return 0;
}
static void merge_cool(Merge *m, uint16_t *raw, int stride) {      // cleans what one frame is enough for; the lists stay for merge_again. Changed only when all have been found, so the result does not depend on who was faster
    HotJob *j = m->hot; for (int i = 0; i < MERGE_PARTS; i++) { j[i].m = m; j[i].raw = raw; j[i].stride = stride; j[i].part = i; } merge_share(merge_hot, j, sizeof *j, MERGE_THREADS); for (int i = 0; i < MERGE_PARTS; i++) for (int k = 0; k < j[i].n; k++) if (j[i].spot[k].sure) raw[(size_t)j[i].spot[k].y * stride + j[i].spot[k].x] = j[i].spot[k].to;
    if (!m->n) { m->hots = 0; for (int i = 0; i < MERGE_PARTS; i++) { memcpy(m->first + m->hots, j[i].spot, (size_t)j[i].n * sizeof(HotSpot)); m->hots += j[i].n; } }
}
static void merge_again(Merge *m, uint16_t *raw, int stride) {      // the second way; both lists run line by line. Two bright leaves may meet on one pixel by chance, so only the second time counts for good
    int i = 0, k = 0; for (int a = 0; a < m->hots; a++) { HotSpot *f = &m->first[a]; if (f->again < 2) { const float *mv = m->move + 2 * ((size_t)(f->y >> 3) * m->tw + (f->x >> 3)); if (mv[0] * mv[0] + mv[1] * mv[1] < 2.25f) continue;
            const HotSpot *s = 0; for (; i < MERGE_PARTS; i++, k = 0) { const HotJob *j = &m->hot[i]; while (k < j->n && (j->spot[k].y < f->y || (j->spot[k].y == f->y && j->spot[k].x < f->x))) k++; if (k < j->n) { s = &j->spot[k]; break; } } if (!s || s->x != f->x || s->y != f->y) continue;
            if (++f->again == 2 && !f->sure) m->num[(size_t)f->y * m->W + f->x] -= 255u * (uint32_t)(f->was - f->to); }
        uint16_t *q = raw + (size_t)f->y * stride + f->x; float in; int top; merge_ring(q, stride, &in, &top); *q = (uint16_t)(in + .5f); }
}

// ---- small versions ----
// Brightness on a scale where noise is 1 everywhere, for cells of so many pixels: bright and dark edges then count by how certain they are.
static inline float merge_even(const Merge *m, float light, float k) { float x = m->S * light + m->O, least = .05f * m->O; return k * sqrtf(x > least ? x : least); }
typedef struct { const Merge *m; const uint16_t *raw; int stride, part; float *even, *cell; } SmallJob;
static void *merge_small(void *a_) {      // means of 4 x 4 pixels: all colours together, and each on its own; black taken off, full = 1
    const SmallJob *j = a_; const Merge *m = j->m; const int w = m->cw, from = m->ch * j->part / MERGE_PARTS, to = m->ch * (j->part + 1) / MERGE_PARTS; const float k = 1 / (m->white - m->black), e = 2 / m->S * 4; float num[3] = { 0, 0, 0 }; for (int i = 0; i < 4; i++) num[m->cfa[i]] += 4; for (int i = 0; i < 3; i++) num[i] = 1 / num[i];
    for (int cy = from; cy < to; cy++) for (int cx = 0; cx < w; cx++) { uint32_t s[4] = { 0, 0, 0, 0 }; for (int y = 0; y < 4; y++) { const uint16_t *p = j->raw + (size_t)(cy * 4 + y) * j->stride + cx * 4; int q = (y & 1) * 2; s[q] += p[0] + p[2]; s[q + 1] += p[1] + p[3]; } size_t i = (size_t)cy * w + cx; m->lin[i] = ((float)(s[0] + s[1] + s[2] + s[3]) / 16 - m->black) * k; j->even[i] = merge_even(m, m->lin[i], e); float t[3] = { 0, 0, 0 }; for (int c = 0; c < 4; c++) t[m->cfa[c]] += (float)s[c]; for (int c = 0; c < 3; c++) j->cell[3 * i + c] = (t[c] * num[c] - m->black) * k; }
    return 0;
}
static void merge_pyramid(const Merge *m, MPlane *p) {      // half the size each time; the largest is there already
    float *a = m->lin; for (int l = 1; l < MERGE_LEVELS; l++) { int w = p[l - 1].w, W = p[l].w, H = p[l].h; float k = 2 / m->S * (float)(4 << l); for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) { const float *q = a + (size_t)2 * y * w + 2 * x; float v = (q[0] + q[1] + q[w] + q[w + 1]) / 4; a[(size_t)y * W + x] = v; p[l].v[(size_t)y * W + x] = merge_even(m, v, k); } }
}
// Every cell becomes a little of its neighbours (1 2 1 in both directions), and noise is brought back to 1. Reading between two cells blurs a hard edge, reading right on a cell does
// not, and that difference passed for movement: without this step places were found half as exactly (tests/check_align.py).
typedef struct { const Merge *m; MPlane *p; int part; } SoftJob;
static void merge_line(float *o, const float *a, const float *b, const float *c, int w) { for (int x = 0; x < w; x++) o[x] = a[x] + 2 * b[x] + c[x]; }
static void *merge_across(void *a_) { const SoftJob *j = a_; const int w = j->p->w; for (int y = j->p->h * j->part / MERGE_PARTS; y < j->p->h * (j->part + 1) / MERGE_PARTS; y++) { const float *v = j->p->v + (size_t)y * w; float *o = j->m->lin + (size_t)y * w; o[0] = 3 * v[0] + v[1]; o[w - 1] = 3 * v[w - 1] + v[w - 2]; merge_line(o + 1, v, v + 1, v + 2, w - 2); } return 0; }
static void *merge_down(void *a_) { const SoftJob *j = a_; const int w = j->p->w, h = j->p->h; for (int y = h * j->part / MERGE_PARTS; y < h * (j->part + 1) / MERGE_PARTS; y++) { const float *b = j->m->lin + (size_t)y * w; float *o = j->p->v + (size_t)y * w; merge_line(o, y ? b - w : b, b, y + 1 < h ? b + w : b, w); for (int x = 0; x < w; x++) o[x] *= 1 / 6.f; } return 0; }
static void merge_soften(const Merge *m, MPlane *p) { for (int l = 0; l < MERGE_LEVELS; l++) { SoftJob j[MERGE_PARTS]; for (int i = 0; i < MERGE_PARTS; i++) j[i] = (SoftJob){ m, &p[l], i }; int t = l < 2 ? MERGE_THREADS : 1; merge_share(merge_across, j, sizeof(SoftJob), t); merge_share(merge_down, j, sizeof(SoftJob), t); } }

// ---- how well does it fit? ----
typedef float MFour __attribute__((vector_size(16)));      // four numbers at once, on every processor
static inline MFour m4(const float *p) { MFour v; memcpy(&v, p, sizeof v); return v; }
static inline MFour m4all(float f) { return (MFour){ f, f, f, f }; }
enum { GXX, GXY, GYY, GXR, GYR, LEFT, MERGE_SUMS };
// A rectangle of a is laid on b, moved by (dx, dy). Sums up what is needed to know which way it would fit better: gradients gx, gy and what is left over, r. The more a place
// differs, the less it counts (calm), so that people walking by do not pull the picture along. Returns the number of cells compared.
static int merge_fit(const MPlane *a, const MPlane *b, int x0, int y0, int x1, int y1, double dx, double dy, float calm, double *out) {
    const int ex = (int)floor(dx), ey = (int)floor(dy); if (x0 < 0) x0 = 0; if (y0 < 0) y0 = 0; if (x0 < -ex) x0 = -ex; if (y0 < -ey) y0 = -ey; if (x1 > a->w) x1 = a->w; if (y1 > a->h) y1 = a->h; if (x1 > b->w - 1 - ex) x1 = b->w - 1 - ex; if (y1 > b->h - 1 - ey) y1 = b->h - 1 - ey;
    const MFour u = m4all((float)(dx - ex)), v = m4all((float)(dy - ey)), k = m4all(calm), one = m4all(1); MFour s[MERGE_SUMS]; memset(s, 0, sizeof s); int c = 0;
    for (int y = y0; y < y1; y++) { const float *p = a->v + (size_t)y * a->w, *q = b->v + (size_t)(y + ey) * b->w, *n = q + b->w;
        for (int x = x0; x + 4 <= x1; x += 4) { MFour q0 = m4(q + x + ex), n0 = m4(n + x + ex), h = m4(q + x + ex + 1) - q0, i = m4(n + x + ex + 1) - n0, t = q0 + h * u, gy = n0 + i * u - t, gx = h + (i - h) * v, r = m4(p + x) - t - gy * v, w = one / (one + r * r * k), wx = w * gx, wy = w * gy; s[GXX] += wx * gx; s[GXY] += wx * gy; s[GYY] += wy * gy; s[GXR] += wx * r; s[GYR] += wy * r; s[LEFT] += w * r * r; c += 4; } }
    for (int i = 0; i < MERGE_SUMS; i++) out[i] = (double)s[i][0] + s[i][1] + s[i][2] + s[i][3]; return c;
}
static double merge_gap(const MPlane *a, const MPlane *b, int dx, int dy) {      // mean difference of two small pictures, moved by whole cells
    const int x0 = dx < 0 ? -dx : 0, y0 = dy < 0 ? -dy : 0, x1 = b->w - dx < a->w ? b->w - dx : a->w, y1 = b->h - dy < a->h ? b->h - dy : a->h; const MFour k = m4all(1 / 64.f), one = m4all(1); MFour s = m4all(0); int c = 0;
    for (int y = y0; y < y1; y++) { const float *p = a->v + (size_t)y * a->w, *q = b->v + (size_t)(y + dy) * b->w + dx; for (int x = x0; x + 4 <= x1; x += 4) { MFour r = m4(p + x) - m4(q + x); r *= r; s += r / (one + r * k); c += 4; } } return c ? ((double)s[0] + s[1] + s[2] + s[3]) / c : 1e300;
}

// ---- 1. the hand: three angles, and the stabiliser: two shifts ----
static void merge_matrix(const double *w, double *R) { double t = sqrt(w[0] * w[0] + w[1] * w[1] + w[2] * w[2]), a = t < 1e-9 ? 1 : sin(t) / t, b = t < 1e-9 ? .5 : (1 - cos(t)) / (t * t), K[9] = { 0, -w[2], w[1], w[2], 0, -w[0], -w[1], w[0], 0 }; for (int i = 0; i < 3; i++) for (int k = 0; k < 3; k++) { double q = 0; for (int j = 0; j < 3; j++) q += K[i * 3 + j] * K[j * 3 + k]; R[i * 3 + k] = (i == k) + a * K[i * 3 + k] + b * q; } }
static void merge_go(const double *R, double f, double cx, double cy, double x, double y, double *u, double *v) { double X = (x - cx) / f, Y = (y - cy) / f, z = R[6] * X + R[7] * Y + R[8]; *u = f * (R[0] * X + R[1] * Y + R[2]) / z + cx; *v = f * (R[3] * X + R[4] * Y + R[5]) / z + cy; }
enum { HAND = 5 };
typedef struct { const MPlane *a, *b; const double *R, *w; double f, cx, cy, A[HAND * HAND], g[HAND], left; int size, part, cells; } TurnJob;
static void *merge_turn(void *a_) {      // block by block: how each would like to move, and what that says about the hand. Within a block a turn changes places by less than a tenth of a cell, so it moves as one
    TurnJob *j = a_; const int B = j->size, rows = (j->a->h + B - 1) / B; memset(j->A, 0, sizeof j->A); memset(j->g, 0, sizeof j->g); j->left = 0; j->cells = 0; const double f = j->f;
    for (int y0 = rows * j->part / MERGE_PARTS * B; y0 < rows * (j->part + 1) / MERGE_PARTS * B; y0 += B) for (int x0 = 0; x0 < j->a->w; x0 += B) { double x = x0 + (B - 1) / 2., y = y0 + (B - 1) / 2., u, v, s[MERGE_SUMS]; merge_go(j->R, f, j->cx, j->cy, x, y, &u, &v); j->cells += merge_fit(j->a, j->b, x0, y0, x0 + B, y0 + B, u + f * j->w[3] - x, v + f * j->w[4] - y, 1 / 16.f, s); j->left += s[LEFT];
        double X = (u - j->cx) / f, Y = (v - j->cy) / f, a[HAND] = { -f * X * Y, f * (1 + X * X), -f * Y, f, 0 }, b[HAND] = { -f * (1 + Y * Y), f * X * Y, f * X, 0, f }; for (int k = 0; k < HAND; k++) { j->g[k] += a[k] * s[GXR] + b[k] * s[GYR]; for (int q = 0; q < HAND; q++) j->A[k * HAND + q] += a[k] * a[q] * s[GXX] + (a[k] * b[q] + b[k] * a[q]) * s[GXY] + b[k] * b[q] * s[GYY]; } }
    return 0;
}
static int merge_solve(const double *A, const double *b, double *x) { enum { N = HAND }; double m[N][N + 1]; for (int i = 0; i < N; i++) { for (int k = 0; k < N; k++) m[i][k] = A[i * N + k]; m[i][N] = b[i]; } for (int c = 0; c < N; c++) { int p = c; for (int r = c + 1; r < N; r++) if (fabs(m[r][c]) > fabs(m[p][c])) p = r; if (fabs(m[p][c]) < 1e-12) return 0; if (p != c) for (int k = 0; k <= N; k++) { double t = m[c][k]; m[c][k] = m[p][k]; m[p][k] = t; } for (int r = 0; r < N; r++) if (r != c) { double q = m[r][c] / m[c][c]; for (int k = c; k <= N; k++) m[r][k] -= q * m[c][k]; } } for (int i = 0; i < N; i++) x[i] = m[i][N] / m[i][i]; return 1; }
// w: rotation vector that takes a place in the first frame to its place in the new one, then the shift of the lens. Improves a guess step by step, from small pictures (from) to large
// ones (to). Returns the difference that is left. Where nothing tells turn and shift apart, the shift stays small: no stabiliser moves a lens by much more than a hundredth of its focal length.
static double merge_settle(const Merge *m, const MPlane *b, int from, int to, double *w) {
    double left = 0; for (int l = from; l >= to; l--) { double z = 4 << l; for (int it = 0; it < (l ? 6 : 4); it++) { double M[9], A[HAND * HAND] = { 0 }, g[HAND] = { 0 }, d[HAND], c = 0, far = 0; merge_matrix(w, M); TurnJob j[MERGE_PARTS]; for (int i = 0; i < MERGE_PARTS; i++) j[i] = (TurnJob){ &m->lum[l], &b[l], M, w, m->f / z, .5 * m->W / z - .5, .5 * m->H / z - .5, { 0 }, { 0 }, 0, l > 1 ? 8 : 16, i, 0 }; merge_share(merge_turn, j, sizeof(TurnJob), l < MERGE_LEVELS - 1 ? MERGE_THREADS : 1);
            left = 0; for (int i = 0; i < MERGE_PARTS; i++) { for (int k = 0; k < HAND * HAND; k++) A[k] += j[i].A[k]; for (int k = 0; k < HAND; k++) g[k] += j[i].g[k]; left += j[i].left; c += j[i].cells; } left = c > 0 ? left / c : 1e300; for (int k = 0; k < HAND; k++) A[k * (HAND + 1)] += 1e-9 + 1e-6 * A[k * (HAND + 1)]; for (int k = 3; k < HAND; k++) { A[k * (HAND + 1)] += 1e4; g[k] -= 1e4 * w[k]; } if (!merge_solve(A, g, d)) break;
            double D[9], N[9]; merge_matrix(d, D); for (int i = 0; i < 3; i++) for (int k = 0; k < 3; k++) N[i * 3 + k] = D[i * 3] * M[k] + D[i * 3 + 1] * M[3 + k] + D[i * 3 + 2] * M[6 + k];      // the correction comes after the turn so far
            double q = fmax(-1, fmin(1, (N[0] + N[4] + N[8] - 1) / 2)), t = acos(q), s = t < 1e-7 ? .5 : t / (2 * sin(t)); w[0] = s * (N[7] - N[5]); w[1] = s * (N[2] - N[6]); w[2] = s * (N[3] - N[1]); w[3] += d[3]; w[4] += d[4]; for (int k = 0; k < HAND; k++) far += d[k] * d[k]; if (sqrt(far) * m->f < .02 * z) break; } }
    return left;
}
// Two starts: where the hand was a moment ago, and what a search on the smallest picture says, in case of a jerk. In front of regular things, such as the windows of a house, the
// search is easily off by one window; so it has to fit clearly better to be believed. The winner is then worked out to the end.
static void merge_find_turn(const Merge *m, const MPlane *b, double *w) {
    enum { L = MERGE_LEVELS - 1, REACH = 6 }; const double cell = (4 << L) / m->f; double best = 1e300; int sx = (int)lround((w[1] + w[3]) / cell), sy = (int)lround((w[4] - w[0]) / cell), bx = sx, by = sy;
    for (int dy = sy - REACH; dy <= sy + REACH; dy++) for (int dx = sx - REACH; dx <= sx + REACH; dx++) { double s = merge_gap(&m->lum[L], &b[L], dx, dy); if (s < best) { best = s; bx = dx; by = dy; } }
    double other[HAND] = { w[4] - by * cell, bx * cell - w[3], w[2], w[3], w[4] }; if (merge_settle(m, b, L, 1, other) < .9 * merge_settle(m, b, L - 1, 1, w)) memcpy(w, other, sizeof other); merge_settle(m, b, 0, 0, w);
}

// ---- 2. what the angles do not explain ----
typedef struct { const Merge *m; const double *R; int part; } FlowJob;
static void *merge_flow(void *a_) {      // one small shift per 64 x 64 pixels. The certainty of the picture there is weighed against "no shift", which is right to within a pixel
    const FlowJob *j = a_; const Merge *m = j->m; const int c = MERGE_FLOW / 4; const double f = m->f / 4, cx = .5 * m->W / 4 - .5, cy = .5 * m->H / 4 - .5;
    for (int ty = m->fh * j->part / MERGE_PARTS; ty < m->fh * (j->part + 1) / MERGE_PARTS; ty++) for (int tx = 0; tx < m->fw; tx++) { double d[2] = { 0, 0 }, x = tx * c + (c - 1) / 2., y = ty * c + (c - 1) / 2., u, v; merge_go(j->R, f, cx, cy, x, y, &u, &v); u += f * m->turn[3]; v += f * m->turn[4];
        for (int it = 0; it < 3; it++) { double s[MERGE_SUMS]; merge_fit(&m->lum[0], &m->now[0], tx * c - c / 4, ty * c - c / 4, tx * c - c / 4 + c * 3 / 2, ty * c - c / 4 + c * 3 / 2, u - x + d[0], v - y + d[1], 1 / 24.f, s);
            // gradients of pure noise add up as well: taken off, or noise would pass for certainty
            double n = .16 * c * c * 2.25 * .5, k = 100, A = fmax(.5 * s[GXX] - n, 0) + k, B = .5 * s[GXY], C = fmax(.5 * s[GYY] - n, 0) + k, p = .5 * s[GXR] - k * d[0], q = .5 * s[GYR] - k * d[1], e = A * C - B * B; if (e <= 0) break; double dx = (C * p - B * q) / e, dy = (A * q - B * p) / e; d[0] = fmax(-1, fmin(1, d[0] + dx)); d[1] = fmax(-1, fmin(1, d[1] + dy)); if (fabs(dx) + fabs(dy) < .01) break; }
        float *o = m->flow + 2 * ((size_t)ty * m->fw + tx); o[0] = (float)(4 * d[0]); o[1] = (float)(4 * d[1]); }
    return 0;
}

// ---- 3. and 4. adding up ----
typedef struct { Merge *m; const uint16_t *raw; int stride, part; const double *R; float weight; double used; } AddJob;
static void *merge_track(void *a_) {      // where every tile went, and how the colours there differ from the first frame's
    AddJob *j = a_; const Merge *m = j->m; const int tw = m->tw, w = m->cw, h = m->ch;
    for (int ty = m->th * j->part / MERGE_PARTS; ty < m->th * (j->part + 1) / MERGE_PARTS; ty++) for (int tx = 0; tx < tw; tx++) { size_t t = (size_t)ty * tw + tx; double x = tx * 8 + 3.5, y = ty * 8 + 3.5, u, v; merge_go(j->R, m->f, .5 * m->W - .5, .5 * m->H - .5, x, y, &u, &v); u += m->f * m->turn[3]; v += m->f * m->turn[4];
        float fx = (float)((x + .5) / MERGE_FLOW - .5), fy = (float)((y + .5) / MERGE_FLOW - .5); fx = fx < 0 ? 0 : fx > m->fw - 1 ? m->fw - 1 : fx; fy = fy < 0 ? 0 : fy > m->fh - 1 ? m->fh - 1 : fy; int a = (int)fx, b = (int)fy, c = a + 1 < m->fw ? a + 1 : a, d = b + 1 < m->fh ? b + 1 : b; fx -= a; fy -= b; float mv[2]; for (int k = 0; k < 2; k++) mv[k] = (m->flow[2 * (b * m->fw + a) + k] * (1 - fx) + m->flow[2 * (b * m->fw + c) + k] * fx) * (1 - fy) + (m->flow[2 * (d * m->fw + a) + k] * (1 - fx) + m->flow[2 * (d * m->fw + c) + k] * fx) * fy;
        float dx = (float)(u - x) + mv[0], dy = (float)(v - y) + mv[1], *o = m->diff + 3 * t; m->move[2 * t] = dx; m->move[2 * t + 1] = dy; int gx = tx * 2, gy = ty * 2; o[0] = o[1] = o[2] = 0; if (gx + 1 >= w || gy + 1 >= h) { m->sure[t] = 0; continue; }
        float X = gx + dx / 4, Y = gy + dy / 4; int p = (int)floorf(X), q = (int)floorf(Y); if (p < 0 || q < 0 || p + 2 >= w || q + 2 >= h) { m->sure[t] = 0; continue; } float e = X - p, f = Y - q; const float ex[3] = { 1 - e, 1, e }, ey[3] = { 1 - f, 1, f };      // two cells, moved by a fraction, touch three
        for (int k = 0; k < 3; k++) { float it = 0; for (int yy = 0; yy < 3; yy++) { const float *z = m->fresh + 3 * ((size_t)(q + yy) * w + p) + k; it += ey[yy] * (ex[0] * z[0] + z[3] + ex[2] * z[6]); } const float *z = m->cell + 3 * ((size_t)gy * w + gx) + k; o[k] = (it - z[0] - z[3] - z[3 * w] - z[3 * w + 3]) / 4; } m->sure[t] = 1; }
    return 0;
}
static void *merge_weigh(void *a_) {      // how far each difference can be trusted: 1 / what noise and a fifth of a pixel of error explain. Beside a lamp that is next to nothing
    AddJob *j = a_; const Merge *m = j->m; const int tw = m->tw, w = m->cw, h = m->ch; int num[3] = { 0, 0, 0 }; for (int i = 0; i < 4; i++) num[m->cfa[i]] += 16;
    for (int ty = m->th * j->part / MERGE_PARTS; ty < m->th * (j->part + 1) / MERGE_PARTS; ty++) for (int tx = 0; tx < tw; tx++) { size_t t = (size_t)ty * tw + tx; float *o = m->trust + 4 * t; o[0] = o[1] = o[2] = o[3] = 0; if (m->sure[t] <= 0) continue; int gx = tx * 2, gy = ty * 2, l = gx > 1 ? gx - 1 : 0, r = gx + 2 < w ? gx + 2 : gx + 1, u = gy > 1 ? gy - 1 : 0, d = gy + 2 < h ? gy + 2 : gy + 1;
        for (int k = 0; k < 3; k++) { const float *q = m->cell + k; float me = (q[3 * ((size_t)gy * w + gx)] + q[3 * ((size_t)gy * w + gx + 1)] + q[3 * ((size_t)(gy + 1) * w + gx)] + q[3 * ((size_t)(gy + 1) * w + gx + 1)]) / 4, a = q[3 * ((size_t)gy * w + r)] - q[3 * ((size_t)gy * w + l)], b = q[3 * ((size_t)d * w + gx)] - q[3 * ((size_t)u * w + gx)], edge = a * a + b * b, noise = m->S * (me > 0 ? me : 0) + m->O; o[k] = 1 / (noise * 1.7f / num[k] + .004f * edge + 1e-5f * me * me); o[3] += edge / noise / 3; } }
    return 0;
}
static void *merge_judge(void *a_) {      // does a tile still show the same thing, over 8 and over 32 pixels? And is there anything to gain? At a bright edge one frame has hardly any noise, and the smallest error of place shows
    AddJob *j = a_; const Merge *m = j->m; const int tw = m->tw;
    for (int ty = m->th * j->part / MERGE_PARTS; ty < m->th * (j->part + 1) / MERGE_PARTS; ty++) for (int tx = 0; tx < tw; tx++) { size_t t = (size_t)ty * tw + tx; if (m->sure[t] <= 0) continue; float z = 0, z4 = 0; int y0 = ty > 1 ? ty - 2 : 0, y1 = ty + 2 < m->th ? ty + 2 : m->th, x0 = tx > 1 ? tx - 2 : 0, x1 = tx + 2 < tw ? tx + 2 : tw;
        for (int k = 0; k < 3; k++) { float s = m->diff[3 * t + k]; z += s * s * m->trust[4 * t + k]; float D = 0, V = 0; for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) { size_t q = (size_t)y * tw + x; float w = m->trust[4 * q + k]; D += w * m->diff[3 * q + k]; V += w; } z4 += V > 0 ? D * D / V : 0; }
        float a1 = (z / 3 - 4) / 6, a2 = (z4 / 3 - 5) / 8, bad = a1 > a2 ? a1 : a2; bad = bad < 0 ? 0 : bad > 1 ? 1 : bad; m->next[t] = (1 - bad * bad * (3 - 2 * bad)) / (1 + .002f * m->trust[4 * t + 3]); }      // written beside the first answer, because neighbours still read that one
    return 0;
}
static inline void merge_read(uint32_t *o, const uint16_t *p, int stride, int32_t c[4][4], int n) {      // n pixels of a row; a fixed n lets the processor take them all at once
    int32_t row[8] = { 0 }; for (int b = 0; b < 4; b++, p += 2 * (size_t)stride) { const int32_t c0 = c[b][0], c1 = c[b][1], c2 = c[b][2], c3 = c[b][3]; for (int x = 0; x < n; x++) row[x] += c0 * p[x] + c1 * p[x + 2] + c2 * p[x + 4] + c3 * p[x + 6]; } for (int x = 0; x < n; x++) o[x] += (uint32_t)row[x];
}
static void *merge_rows(void *a_) {
    AddJob *j = a_; Merge *m = j->m; const int tw = m->tw, W = m->W, H = m->H; double used = 0; for (int ty = m->th * j->part / MERGE_PARTS; ty < m->th * (j->part + 1) / MERGE_PARTS; ty++) for (int tx = 0; tx < tw; tx++) { size_t t = (size_t)ty * tw + tx;
        float sure = 1; for (int b = -1; b <= 1; b++) for (int a = -1; a <= 1; a++) { int X = tx + a, Y = ty + b; if (X < 0 || Y < 0 || X >= tw || Y >= m->th) continue; float s = m->sure[(size_t)Y * tw + X]; if (s < sure) sure = s; } if (sure < .02f) continue;      // the edge of a moving thing lies somewhere in the tile next to it
        // Every pixel is read off a smooth curve (Catmull-Rom) through the 4 x 4 nearest pixels of its own colour. Reading between two pixels blurs, taking the nearest shifts; tests/night_sim.py compared them
        float dx = m->move[2 * t], dy = m->move[2 * t + 1]; int ex = 2 * (int)floorf(dx / 2), ey = 2 * (int)floorf(dy / 2); float u = (dx - ex) / 2, v = (dy - ey) / 2; int x0 = tx * 8, y0 = ty * 8, x1 = x0 + 8 < W ? x0 + 8 : W, y1 = y0 + 8 < H ? y0 + 8 : H; if (x0 + ex < 2 || y0 + ey < 2 || x1 + ex + 4 > W || y1 + ey + 4 > H) continue;
        const float cx[4] = { ((-.5f * u + 1) * u - .5f) * u, (1.5f * u - 2.5f) * u * u + 1, ((-1.5f * u + 2) * u + .5f) * u, (.5f * u - .5f) * u * u }, cy[4] = { ((-.5f * v + 1) * v - .5f) * v, (1.5f * v - 2.5f) * v * v + 1, ((-1.5f * v + 2) * v + .5f) * v, (.5f * v - .5f) * v * v }, k = 255 * sure * j->weight; int32_t c[4][4], sum = 0; for (int b = 0; b < 4; b++) for (int a = 0; a < 4; a++) sum += c[b][a] = (int32_t)lrintf(k * cy[b] * cx[a]); if (sum < 4) continue; m->den[t] += (float)sum; used += sum / 255.;
        for (int y = y0; y < y1; y++) { uint32_t *o = m->num + (size_t)y * W + x0; const uint16_t *p = j->raw + (size_t)(y + ey - 2) * j->stride + x0 + ex - 2; if (x1 - x0 == 8) merge_read(o, p, j->stride, c, 8); else merge_read(o, p, j->stride, c, x1 - x0); } }
    j->used = used; return 0;
}

static float merge_detail(const uint16_t *raw, int stride, int W, int H) { double d = 0; for (int y = 6; y + 6 < H; y += 16) { const uint16_t *p = raw + (size_t)y * stride, *q = p + 4 * (size_t)stride; uint64_t s = 0; for (int x = 0; x + 6 < W; x += 2) { int a = p[x] + p[x + 1] + p[x + 2] + p[x + 3], b = p[x + 4] + p[x + 5] + p[x + 6] + p[x + 7 < W ? x + 7 : x + 5], c = q[x] + q[x + 1] + q[x + 2] + q[x + 3]; int e = a - b, g = a - c; s += (uint64_t)((int64_t)e * e + (int64_t)g * g); } d += (double)s; } return (float)d; }      // a blurred frame shows less; noise is the same in all. The app takes the sharpest of the first three as the first, because pressing the shutter shakes the phone
static void merge_free(Merge *m) { if (m) { free(m->num); free(m->store); free(m->hot); free(m->first); free(m); } }
// S, O: noise of a single frame; f: focal length in pixels. 0 if there is not enough memory.
static Merge *merge_new(int W, int H, const int *cfa, float black, float white, float S, float O, float f) {
    Merge *m = calloc(1, sizeof *m); if (!m) return 0; m->W = W; m->H = H; memcpy(m->cfa, cfa, sizeof m->cfa); m->black = black; m->white = white; m->S = S > 1e-9f ? S : 1e-9f; m->O = O > 1e-12f ? O : 1e-12f; for (int i = 0; i < 4; i++) m->dark[i] = m->O; m->f = f > 0 ? f : .7f * W; m->cw = W / 4; m->ch = H / 4; m->tw = (W + 7) / 8; m->th = (H + 7) / 8; m->fw = (W + MERGE_FLOW - 1) / MERGE_FLOW; m->fh = (H + MERGE_FLOW - 1) / MERGE_FLOW;
    size_t n = (size_t)m->cw * m->ch, t = (size_t)m->tw * m->th, all = 0, at[16]; int k = 0; const size_t want[] = { 3 * n, 3 * n, n, 2 * (size_t)m->fw * m->fh, 2 * t, 3 * t, 4 * t, t, t, t }; for (int l = 0; l < MERGE_LEVELS; l++) { m->lum[l].w = m->now[l].w = m->cw >> l; m->lum[l].h = m->now[l].h = m->ch >> l; }
    for (; k < 10; k++) { at[k] = all; all += want[k]; } size_t planes = all; for (int l = 0; l < MERGE_LEVELS; l++) all += 2 * (size_t)m->lum[l].w * m->lum[l].h; m->num = malloc((size_t)W * H * 4); m->store = malloc(all * sizeof(float)); m->hot = malloc(MERGE_PARTS * sizeof(HotJob)); m->first = malloc(MERGE_PARTS * MERGE_HOT * sizeof(HotSpot)); if (!m->num || !m->store || !m->hot || !m->first) { merge_free(m); return 0; }
    float *s = m->store; m->cell = s + at[0]; m->fresh = s + at[1]; m->lin = s + at[2]; m->flow = s + at[3]; m->move = s + at[4]; m->diff = s + at[5]; m->trust = s + at[6]; m->sure = s + at[7]; m->next = s + at[8]; m->den = s + at[9]; s += planes; for (int l = 0; l < MERGE_LEVELS; l++) { m->lum[l].v = s; s += (size_t)m->lum[l].w * m->lum[l].h; m->now[l].v = s; s += (size_t)m->now[l].w * m->now[l].h; } return m;
}
// Read noise by colour, only for taking off what a sensor adds that cuts off black: on the S22 green is up to 15 % noisier, and the same number for all would leave a green tint.
static void merge_dark(Merge *m, const double each[3]) { for (int i = 0; i < 4; i++) m->dark[i] = (float)fmax(each[m->cfa[i]], 1e-12); }
// Works a frame in, after cleaning it. Returns how much of it counted, 0 to 1. The first one decides where everything is.
static float merge_add(Merge *m, uint16_t *raw, int stride) {
    merge_cool(m, raw, stride);
    MPlane *p = m->n ? m->now : m->lum; SmallJob s[MERGE_PARTS]; for (int i = 0; i < MERGE_PARTS; i++) s[i] = (SmallJob){ m, raw, stride, i, p[0].v, m->n ? m->fresh : m->cell }; merge_share(merge_small, s, sizeof(SmallJob), MERGE_THREADS); merge_pyramid(m, p); merge_soften(m, p); float sharp = merge_detail(raw, stride, m->W, m->H);
    if (!m->n) { m->sharp = sharp; for (int y = 0; y < m->H; y++) { uint32_t *o = m->num + (size_t)y * m->W; const uint16_t *q = raw + (size_t)y * stride; for (int x = 0; x < m->W; x++) o[x] = 255u * q[x]; } for (int i = 0; i < m->tw * m->th; i++) m->den[i] = 255; m->n = 1; m->frames = 1; return 1; }
    double R[9]; merge_find_turn(m, m->now, m->turn); merge_matrix(m->turn, R); FlowJob g[MERGE_PARTS]; for (int i = 0; i < MERGE_PARTS; i++) g[i] = (FlowJob){ m, R, i }; merge_share(merge_flow, g, sizeof(FlowJob), MERGE_THREADS);
    float even = m->sharp > 0 ? sharp / m->sharp : 1, weight = even < 1 ? even * even : 1; AddJob a[MERGE_PARTS]; for (int i = 0; i < MERGE_PARTS; i++) a[i] = (AddJob){ m, raw, stride, i, R, weight, 0 }; memset(m->next, 0, (size_t)m->tw * m->th * 4);
    merge_share(merge_track, a, sizeof(AddJob), MERGE_THREADS); merge_again(m, raw, stride); merge_share(merge_weigh, a, sizeof(AddJob), MERGE_THREADS); merge_share(merge_judge, a, sizeof(AddJob), MERGE_THREADS); float *old = m->sure; m->sure = m->next; m->next = old; merge_share(merge_rows, a, sizeof(AddJob), MERGE_THREADS);
    double used = 0; for (int i = 0; i < MERGE_PARTS; i++) used += a[i].used; used /= (double)m->tw * m->th; m->n++; m->frames += used; return (float)used;
}
// The finished RAW picture: sensor values x scale, black and white level too, so that averages keep their fractions. Where few frames counted, because something moved, more noise
// is left than elsewhere. There every pixel becomes the mean of those near it (5 x 5 of its colour) that differ by no more than noise, just enough to make up for the frames missing.
// A sensor that cut off everything below black (cut) gets a new black, `base`, so that places darker than black on average, as noise will have it, keep their values. How much too bright
// a dark pixel is follows from the mean over the 5 x 5 pixels of its colour around it: averaging frames makes noise smaller, but not that excess. See cut_mean in film.h.
typedef struct { const Merge *m; uint16_t *out; int scale, base, part; } EndJob;
static inline void merge_write(uint16_t *o, const float *v, float k, float base, int n) { base += .5f; for (int x = 0; x < n; x++) { float q = v[x] * k + base; q = q < 0 ? 0 : q; q = q > 65535 ? 65535 : q; o[x] = (uint16_t)(int32_t)q; } }
static void *merge_end(void *a_) {
    const EndJob *j = a_; const Merge *m = j->m; const int W = m->W, H = m->H, tw = m->tw, cut = j->base > 0; const float span = m->white - m->black, S = m->S * span, O = m->O * span * span, base = (float)j->base; const double all = m->frames; float v[16][16];
    for (int ty = m->th * j->part / MERGE_PARTS; ty < m->th * (j->part + 1) / MERGE_PARTS; ty++) for (int tx = 0; tx < tw; tx++) { const float d = m->den[(size_t)ty * tw + tx], have = d / 255; float lack = (float)((.7 * all - have) / (.5 * all)); const int x0 = tx * 8, y0 = ty * 8, w = x0 + 8 < W ? 8 : W - x0, h = y0 + 8 < H ? 8 : H - y0, side = x0 < 4 || y0 < 4 || x0 + 12 > W || y0 + 12 > H; if (m->n < 2 || lack < 0 || side) lack = 0; if (lack > 1) lack = 1;
        if (lack <= 0 && !cut) { for (int y = 0; y < h; y++) { const uint32_t *p = m->num + (size_t)(y0 + y) * W + x0; for (int x = 0; x < w; x++) v[0][x] = (float)(int32_t)p[x]; uint16_t *o = j->out + (size_t)(y0 + y) * W + x0; if (w == 8) merge_write(o, v[0], j->scale / d, 0, 8); else merge_write(o, v[0], j->scale / d, 0, w); } continue; }
        if (!side) { float one[3][3]; for (int b = 0; b < 3; b++) for (int a = 0; a < 3; a++) { size_t t = (size_t)(ty + b - 1) * tw + tx + a - 1; one[b][a] = t < (size_t)tw * m->th ? 1 / m->den[t] : 0; }
            for (int y = 0; y < 16; y++) { const uint32_t *p = m->num + (size_t)(y0 + y - 4) * W + x0 - 4; const float *k = one[(y + 4) >> 3]; for (int x = 0; x < 16; x++) v[y][x] = (float)(int32_t)p[x] * k[(x + 4) >> 3]; } }
        else for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) { int a = x0 + x - 4, b = y0 + y - 4; a = a < 0 ? a + 4 : a >= W ? W - 2 + ((a - W) & 1) : a; b = b < 0 ? b + 4 : b >= H ? H - 2 + ((b - H) & 1) : b; v[y][x] = (float)(int32_t)m->num[(size_t)b * W + a] / m->den[(size_t)(b >> 3) * tw + (a >> 3)]; }      // beyond the edge: the nearest pixels of the same colour
        float five[16][8]; if (cut) for (int y = 0; y < 16; y++) for (int x = 0; x < 8; x++) five[y][x] = v[y][x] + v[y][x + 2] + v[y][x + 4] + v[y][x + 6] + v[y][x + 8];
        for (int y = 4; y < 4 + h; y++) { float *c = v[y] + 4, o[8]; memcpy(o, c, sizeof o);
            if (lack > 0) { float k[8], s[8] = { 0 }, n[8] = { 0 }; for (int x = 0; x < 8; x++) { float l = c[x] - m->black; k[x] = have / (8 * 6 * (S * (l > 0 ? l : 0) + O)); }
                for (int b = -4; b <= 4; b += 2) for (int a = -4; a <= 4; a += 2) { const float *q = v[y + b] + 4 + a; for (int x = 0; x < 8; x++) { float e = q[x] - c[x], z = 1 - e * e * k[x]; z = z > 0 ? z : 0; z *= z; z *= z; z *= z; s[x] += z * q[x]; n[x] += z; } }      // (1 - z / 8) to the 8th is nearly exp(-z), and quick
                for (int x = 0; x < 8; x++) o[x] = c[x] + lack * (s[x] / n[x] - c[x]); }
            if (cut) for (int x = 0; x < w; x++) { float a = (five[y - 4][x] + five[y - 2][x] + five[y][x] + five[y + 2][x] + five[y + 4][x]) / 25 - m->black; const float D = m->dark[(y & 1) * 2 + (x & 1)] * span * span; if (a < 0) a = 0; if (a * a < 12 * (S * a + D)) o[x] -= cut_off(a, S, D); }
            merge_write(j->out + (size_t)(y0 + y - 4) * W + x0, o, (float)j->scale, base, w); } }
    return 0;
}
static void merge_finish(const Merge *m, uint16_t *out, int scale, int base) { EndJob j[MERGE_PARTS]; for (int i = 0; i < MERGE_PARTS; i++) j[i] = (EndJob){ m, out, scale, base, i }; merge_share(merge_end, j, sizeof(EndJob), MERGE_THREADS); }
