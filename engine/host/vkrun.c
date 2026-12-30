// Experiment runner: executes a chain of compute shaders described in a text file and times each step.
//   buf  NAME BYTES [in=FILE] [out=FILE] [mem=gpu|up|back|constant]
//   tab  NAME W H D FILE                      float32 RGBA table, bound as a filtered texture
//   pass LABEL SPV X Y Z | NAMES... | SPEC... | PUSH...      SPEC and PUSH values: 12 or f1.5
//   reps N
#include "vk.h"
#define MAXN 64
typedef struct { char name[32]; Buf b; Img i; int is_tab; char out[512]; } Res;
typedef struct { char label[48]; Pass p; int x, y, z, np; int32_t push[32]; } Step;
static int32_t num(const char *s) { union { float f; int32_t i; } u; if (*s == 'f') { u.f = (float)atof(s + 1); return u.i; } return (int32_t)strtol(s, 0, 10); }
static int cmpd(const void *a, const void *b) { double d = *(const double *)a - *(const double *)b; return (d > 0) - (d < 0); }

int main(int argc, char **argv) {
    static Res res[MAXN]; static Step st[MAXN]; int nr = 0, ns = 0, reps = 5; char line[4096];
    Vk v = vk_open(0, 0); FILE *f = argc > 1 ? fopen(argv[1], "r") : stdin; if (!f) { fprintf(stderr, "no spec\n"); return 1; }
    while (fgets(line, sizeof line, f)) {
        char *t[96]; int n = 0; for (char *p = strtok(line, " \t\r\n"); p && n < 96; p = strtok(0, " \t\r\n")) t[n++] = p;
        if (!n || *t[0] == '#') continue;
        if (!strcmp(t[0], "reps")) reps = atoi(t[1]);
        else if (!strcmp(t[0], "buf")) {
            Res *r = &res[nr++]; snprintf(r->name, 32, "%s", t[1]); int use = MEM_GPU; const char *in = 0;
            for (int i = 3; i < n; i++) { if (!strncmp(t[i], "in=", 3)) { in = t[i] + 3; use = MEM_UPLOAD; } if (!strncmp(t[i], "out=", 4)) { snprintf(r->out, 512, "%s", t[i] + 4); use = MEM_READBACK; } }
            for (int i = 3; i < n; i++) if (!strncmp(t[i], "mem=", 4)) use = t[i][4] == 'g' ? MEM_GPU : t[i][4] == 'u' ? MEM_UPLOAD : t[i][4] == 'c' ? MEM_CONSTANT : MEM_READBACK;
            r->b = vk_buffer(&v, (VkDeviceSize)atoll(t[2]), use);
            if (in) { size_t k; void *d = read_file(in, &k); memcpy(r->b.p, d, k < r->b.n ? k : r->b.n); free(d); vk_sync(&v, &r->b, 0); }
        } else if (!strcmp(t[0], "tab")) {
            Res *r = &res[nr++]; snprintf(r->name, 32, "%s", t[1]); r->is_tab = 1; size_t k; float *d = read_file(t[5], &k); int w = atoi(t[2]), h = atoi(t[3]), dd = atoi(t[4]);
            if (k != (size_t)w * h * dd * 16) { fprintf(stderr, "table %s has %zu bytes, expected %d\n", t[1], k, w * h * dd * 16); return 1; }
            r->i = vk_table(&v, w, h, dd, d); free(d);
        } else if (!strcmp(t[0], "pass")) {
            Step *s = &st[ns++]; snprintf(s->label, 48, "%s", t[1]); s->x = atoi(t[3]); s->y = atoi(t[4]); s->z = atoi(t[5]); Bind b[16]; int nb = 0, nsp = 0, sec = 0; int32_t sp[24]; s->np = 0;
            for (int i = 6; i < n; i++) {
                if (*t[i] == '|') { sec++; continue; }
                if (sec == 1) { int k = 0; while (k < nr && strcmp(res[k].name, t[i])) k++; if (k == nr) { fprintf(stderr, "unknown resource %s\n", t[i]); return 1; } b[nb++] = (Bind){ res[k].is_tab ? 0 : &res[k].b, res[k].is_tab ? &res[k].i : 0 }; }
                else if (sec == 2) sp[nsp++] = num(t[i]); else if (sec == 3) s->push[s->np++] = num(t[i]);
            }
            size_t k; void *spv = read_file(t[2], &k); s->p = vk_pass(&v, spv, k, b, nb, sp, nsp, s->np * 4); free(spv);
        }
    }
    VkQueryPoolCreateInfo qi = { VK_STRUCTURE_TYPE_QUERY_POOL_CREATE_INFO, .queryType = VK_QUERY_TYPE_TIMESTAMP, .queryCount = MAXN + 1 }; VkQueryPool qp; CK(vkCreateQueryPool(v.dev, &qi, 0, &qp));
    static double t[MAXN + 1][512]; VkCommandBuffer cb = vk_cmd(&v); if (reps > 512) reps = 512;
    for (int r = 0; r < reps; r++) {
        vk_begin(cb); vkCmdResetQueryPool(cb, qp, 0, ns + 1); vkCmdWriteTimestamp(cb, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, qp, 0);
        for (int i = 0; i < ns; i++) { vk_dispatch(cb, &st[i].p, st[i].push, st[i].np * 4, st[i].x, st[i].y, st[i].z); vk_barrier(cb, i == ns - 1); vkCmdWriteTimestamp(cb, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, qp, i + 1); }
        vk_run(&v, cb); uint64_t ts[MAXN + 1]; CK(vkGetQueryPoolResults(v.dev, qp, 0, ns + 1, sizeof ts, ts, 8, VK_QUERY_RESULT_64_BIT | VK_QUERY_RESULT_WAIT_BIT));
        for (int i = 0; i < ns; i++) t[i][r] = (double)(ts[i + 1] - ts[i]) * v.lim.timestampPeriod * 1e-6;
        t[ns][r] = (double)(ts[ns] - ts[0]) * v.lim.timestampPeriod * 1e-6;
    }
    for (int i = 0; i <= ns; i++) { double first = t[i][0]; qsort(t[i], reps, 8, cmpd); printf("%-22s median %8.2f ms  best %8.2f  first %8.2f\n", i < ns ? st[i].label : "TOTAL", t[i][reps / 2], t[i][0], first); }
    for (int i = 0; i < nr; i++) if (*res[i].out) { vk_sync(&v, &res[i].b, 1); FILE *o = fopen(res[i].out, "wb"); if (!o || fwrite(res[i].b.p, 1, res[i].b.n, o) != res[i].b.n) { fprintf(stderr, "cannot write %s\n", res[i].out); return 2; } fclose(o); }
    return 0;
}
