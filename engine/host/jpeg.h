// Entropy-coding half of a baseline JPEG encoder. The GPU delivers rounded coefficients (shaders/dct.comp);
// this packs them into a standard file on several CPU cores at once.
//
// Rows of blocks are independent because every row ends with a restart marker, which any JPEG reader understands.
#pragma once
#include <pthread.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#ifndef JPEG_SAMPLE
#define JPEG_SAMPLE 32               // learn the symbol statistics from every 32nd row of blocks
#endif
static const uint8_t JZZ[64] = { 0,1,8,16,9,2,3,10,17,24,32,25,18,11,4,5,12,19,26,33,40,48,41,34,27,20,13,6,7,14,21,28,35,42,49,56,57,50,43,36,29,22,15,23,30,37,44,51,58,59,52,45,38,31,39,46,53,60,61,54,47,55,62,63 };
static const uint8_t JQL[64] = { 16,11,10,16,24,40,51,61,12,12,14,19,26,58,60,55,14,13,16,24,40,57,69,56,14,17,22,29,51,87,80,62,18,22,37,56,68,109,103,77,24,35,55,64,81,104,113,92,49,64,78,87,103,121,120,101,72,92,95,98,112,100,103,99 };
static const uint8_t JQC[64] = { 17,18,24,47,99,99,99,99,18,21,26,66,99,99,99,99,24,26,56,99,99,99,99,99,47,66,99,99,99,99,99,99,99,99,99,99,99,99,99,99,99,99,99,99,99,99,99,99,99,99,99,99,99,99,99,99,99,99,99,99,99,99,99,99 };

// Quantiser steps for a quality from 1 to 100 (the Independent JPEG Group scaling every tool uses), natural order.
static void jpeg_quant(int quality, uint8_t q[128]) {
    int s = quality < 50 ? 5000 / quality : 200 - 2 * quality;
    for (int i = 0; i < 128; i++) { int v = ((i < 64 ? JQL[i] : JQC[i - 64]) * s + 50) / 100; q[i] = v < 1 ? 1 : v > 255 ? 255 : v; }
}

typedef struct { uint8_t bits[17], val[256]; int n; uint32_t code[256]; uint8_t len[256]; } Huff;      // code[symbol], len[symbol]

// Shortest prefix code for the measured symbol counts, limited to 16 bits (ITU T.81 annex K.2).
static void huff_build(Huff *h, const uint32_t *count) {
    int64_t f[257]; int size[257] = { 0 }, other[257]; for (int i = 0; i < 256; i++) f[i] = count[i]; f[256] = 1; for (int i = 0; i < 257; i++) other[i] = -1;
    for (;;) {
        int a = -1, b = -1; for (int i = 0; i < 257; i++) if (f[i] && (a < 0 || f[i] <= f[a])) a = i; for (int i = 0; i < 257; i++) if (f[i] && i != a && (b < 0 || f[i] <= f[b])) b = i;
        if (b < 0) break;
        f[a] += f[b]; f[b] = 0; for (size[a]++; other[a] >= 0;) { a = other[a]; size[a]++; } other[a] = b; for (size[b]++; other[b] >= 0;) { b = other[b]; size[b]++; }
    }
    int bits[64] = { 0 }; for (int i = 0; i < 257; i++) if (size[i]) bits[size[i]]++;
    for (int i = 63; i > 16; i--) while (bits[i] > 0) { int j = i - 2; while (!bits[j]) j--; bits[i] -= 2; bits[i - 1]++; bits[j + 1] += 2; bits[j]--; }
    int i = 16; while (!bits[i]) i--; bits[i]--;                            // the reserved all-ones code
    h->n = 0; for (int l = 1; l < 64; l++) for (int s = 0; s < 256; s++) if (size[s] == l) h->val[h->n++] = s;
    int k = 0; uint32_t c = 0; memset(h->len, 0, 256); for (int l = 1; l <= 16; l++, c <<= 1) { h->bits[l] = bits[l]; for (int j = 0; j < bits[l]; j++, k++) { h->code[h->val[k]] = c++; h->len[h->val[k]] = l; } }
}

typedef struct { const int16_t *coef; int bw, bh, next, nthreads; uint8_t **row; size_t *len; Huff dc[2], ac[2]; uint32_t cnt[4][256]; pthread_mutex_t mu; int phase; } JpegJob;
static inline int jcat(int v) { v = v < 0 ? -v : v; return v ? 32 - __builtin_clz(v) : 0; }
static inline uint64_t jmask(const int16_t *b) {                            // which of the 64 coefficients are non-zero
    uint64_t m = 0;
#ifdef __ARM_NEON
    static const uint8_t w[16] = { 1,2,4,8,16,32,64,128,1,2,4,8,16,32,64,128 }; uint8x16_t bit = vld1q_u8(w);
    for (int i = 0; i < 4; i++) {
        uint8x16_t z = vcombine_u8(vmovn_u16(vtstq_s16(vld1q_s16(b + 16 * i), vld1q_s16(b + 16 * i))), vmovn_u16(vtstq_s16(vld1q_s16(b + 16 * i + 8), vld1q_s16(b + 16 * i + 8))));
        z = vandq_u8(z, bit); z = vpaddq_u8(z, z); z = vpaddq_u8(z, z); z = vpaddq_u8(z, z); m |= (uint64_t)vgetq_lane_u16(vreinterpretq_u16_u8(z), 0) << (16 * i);
    }
#else
    for (int i = 0; i < 64; i++) m |= (uint64_t)(b[i] != 0) << i;
#endif
    return m;
}

static void jpeg_count_row(const JpegJob *j, int y, uint32_t cnt[4][256]) {
    int pred[3] = { 0 };
    for (int x = 0; x < j->bw; x++) for (int c = 0; c < 3; c++) {
        const int16_t *b = j->coef + ((size_t)(y * j->bw + x) * 3 + c) * 64; int t = c > 0; cnt[t][jcat(b[0] - pred[c])]++; pred[c] = b[0];
        uint64_t m = jmask(b) & ~1ull; int last = 0;
        while (m) { int k = __builtin_ctzll(m), run = k - last - 1; m &= m - 1; last = k; while (run > 15) { cnt[2 + t][0xf0]++; run -= 16; } cnt[2 + t][run << 4 | jcat(b[k])]++; }
        if (last != 63) cnt[2 + t][0]++;
    }
}
static size_t jpeg_code_row(const JpegJob *j, int y, uint8_t *out) {
    uint8_t *p = out; uint64_t acc = 0; int n = 0, pred[3] = { 0 };
    #define PUT(v, l) do { acc = acc << (l) | (uint64_t)(v); n += (l); while (n >= 8) { uint8_t q_ = (uint8_t)(acc >> (n - 8)); *p++ = q_; if (q_ == 0xff) *p++ = 0; n -= 8; } } while (0)
    for (int x = 0; x < j->bw; x++) for (int c = 0; c < 3; c++) {
        const int16_t *b = j->coef + ((size_t)(y * j->bw + x) * 3 + c) * 64; int t = c > 0, d = b[0] - pred[c], s = jcat(d); const Huff *D = &j->dc[t], *A = &j->ac[t]; pred[c] = b[0];
        PUT((uint64_t)D->code[s] << s | ((uint32_t)(d < 0 ? d - 1 : d) & ((1u << s) - 1)), D->len[s] + s);
        uint64_t m = jmask(b) & ~1ull; int last = 0;
        while (m) {
            int k = __builtin_ctzll(m), run = k - last - 1; m &= m - 1; last = k; while (run > 15) { PUT(A->code[0xf0], A->len[0xf0]); run -= 16; }
            int v = b[k], r; s = jcat(v); r = run << 4 | s; PUT((uint64_t)A->code[r] << s | ((uint32_t)(v < 0 ? v - 1 : v) & ((1u << s) - 1)), A->len[r] + s);
        }
        if (last != 63) PUT(A->code[0], A->len[0]);
    }
    if (n) PUT((1u << (8 - n)) - 1, 8 - n);                                 // pad with ones, then the restart marker
    if (y + 1 < j->bh) { *p++ = 0xff; *p++ = 0xd0 + (y & 7); }
    return p - out;
    #undef PUT
}
static void *jpeg_worker(void *a) {
    JpegJob *j = a; uint32_t cnt[4][256]; memset(cnt, 0, sizeof cnt); int phase = j->phase; uint8_t *tmp = phase ? malloc((size_t)j->bw * 3 * 64 * 5 + 64) : 0;
    for (;;) {
        int y = __atomic_fetch_add(&j->next, 1, __ATOMIC_RELAXED); if (y >= j->bh) break;
        if (!phase) { if (y % JPEG_SAMPLE == 0) jpeg_count_row(j, y, cnt); }
        else { size_t n = jpeg_code_row(j, y, tmp); j->row[y] = malloc(n); memcpy(j->row[y], tmp, n); j->len[y] = n; }
    }
    if (!phase) { pthread_mutex_lock(&j->mu); for (int i = 0; i < 4; i++) for (int k = 0; k < 256; k++) j->cnt[i][k] += cnt[i][k]; pthread_mutex_unlock(&j->mu); }
    free(tmp); return 0;
}
static void jpeg_parallel(JpegJob *j, int phase) { pthread_t t[16]; j->phase = phase; j->next = 0; for (int i = 1; i < j->nthreads; i++) pthread_create(&t[i], 0, jpeg_worker, j); jpeg_worker(j); for (int i = 1; i < j->nthreads; i++) pthread_join(t[i], 0); }

// coef: blocks in reading order, 3 x 64 zigzag values each. Returns a malloc'd file. `exif` and `icc` are optional.
static uint8_t *jpeg_encode(const int16_t *coef, int w, int h, const uint8_t q[128], const uint8_t *exif, int exif_n, const uint8_t *icc, int icc_n, int threads, size_t *out_n) {
    JpegJob j = { .coef = coef, .bw = (w + 7) / 8, .bh = (h + 7) / 8, .nthreads = threads < 1 ? 1 : threads > 16 ? 16 : threads }; pthread_mutex_init(&j.mu, 0); j.row = calloc(j.bh, sizeof *j.row); j.len = calloc(j.bh, sizeof *j.len);
    jpeg_parallel(&j, 0);
    for (int t = 0; t < 2; t++) {                                           // symbols missing from the sample still need a (long) code
        for (int i = 0; i < 12; i++) j.cnt[t][i]++; for (int r = 0; r < 16; r++) for (int s = 1; s <= 10; s++) j.cnt[2 + t][r << 4 | s]++;
        j.cnt[2 + t][0]++; j.cnt[2 + t][0xf0]++; huff_build(&j.dc[t], j.cnt[t]); huff_build(&j.ac[t], j.cnt[2 + t]);
    }
    jpeg_parallel(&j, 1);
    size_t n = 4096 + exif_n + icc_n; for (int y = 0; y < j.bh; y++) n += j.len[y]; uint8_t *o = malloc(n), *p = o;
    #define B(x) (*p++ = (uint8_t)(x))
    #define W(x) (B((x) >> 8), B(x))
    W(0xffd8); static const uint8_t jfif[] = { 0xff,0xe0,0,16,'J','F','I','F',0,1,1,0,0,1,0,1,0,0 }; if (!exif_n) { memcpy(p, jfif, sizeof jfif); p += sizeof jfif; }
    if (exif_n) { W(0xffe1); W(exif_n + 8); memcpy(p, "Exif\0\0", 6); p += 6; memcpy(p, exif, exif_n); p += exif_n; }
    if (icc_n) { W(0xffe2); W(icc_n + 16); memcpy(p, "ICC_PROFILE\0\1\1", 14); p += 14; memcpy(p, icc, icc_n); p += icc_n; }
    for (int t = 0; t < 2; t++) { W(0xffdb); W(67); B(t); for (int i = 0; i < 64; i++) B(q[t * 64 + JZZ[i]]); }
    W(0xffc0); W(17); B(8); W(h); W(w); B(3); for (int c = 0; c < 3; c++) { B(c + 1); B(0x11); B(c > 0); }
    for (int i = 0; i < 4; i++) { const Huff *f = i & 1 ? &j.ac[i >> 1] : &j.dc[i >> 1]; W(0xffc4); W(19 + f->n); B((i & 1) << 4 | i >> 1); for (int l = 1; l <= 16; l++) B(f->bits[l]); memcpy(p, f->val, f->n); p += f->n; }
    W(0xffdd); W(4); W(j.bw); W(0xffda); W(12); B(3); for (int c = 0; c < 3; c++) { B(c + 1); B(c ? 0x11 : 0); } B(0); B(63); B(0);
    for (int y = 0; y < j.bh; y++) { memcpy(p, j.row[y], j.len[y]); p += j.len[y]; free(j.row[y]); }
    W(0xffd9); free(j.row); free(j.len); pthread_mutex_destroy(&j.mu); *out_n = p - o; return o;
    #undef B
    #undef W
}
