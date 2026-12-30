// Driver check: which elements does a compute step really write? One line per shader file: share of right values, rows and columns reached.
//   gpucheck WIDTH HEIGHT  file.spv:GROUPS_X:GROUPS_Y ...
#include "vk.h"
int main(int c, char **a) {
    Vk v = vk_open(0, 0); int W = atoi(a[1]), H = atoi(a[2]); printf("%s\n", v.name);
    for (int k = 3; k < c; k++) {
        char f[300]; snprintf(f, sizeof f, "%s", a[k]); char *g = strchr(f, ':'); int gx = 1, gy = 1; if (g) { *g = 0; sscanf(g + 1, "%d:%d", &gx, &gy); } size_t n; void *s = read_file(f, &n);
        Buf b = vk_buffer(&v, (VkDeviceSize)W * H * 4, MEM_READBACK); memset(b.p, 0, b.n); vk_sync(&v, &b, 0); Bind bi = { &b }; int32_t push[2] = { W, H }; Pass p = vk_pass(&v, s, n, &bi, 1, 0, 0, 8);
        VkCommandBuffer cb = vk_cmd(&v); vk_begin(cb); vk_dispatch(cb, &p, push, 8, gx, gy, 1); vk_barrier(cb, 1); vk_run(&v, cb); vk_sync(&v, &b, 1); uint32_t *q = b.p; long good = 0, bad = 0; int rows = 0, last = -1, cols = 0;
        for (int y = 0; y < H; y++) { int any = 0; for (int x = 0; x < W; x++) { uint32_t w = q[(long)y * W + x]; if (w == (uint32_t)((long)y * W + x + 1)) { good++; any = 1; } else if (w) bad++; } rows += any; if (any) last = y; } for (int x = 0; x < W; x++) cols += q[x] != 0;
        printf("%-26s right %6.2f %%  wrong %ld  rows reached %d of %d (last %d), columns in row 0: %d of %d\n", f, 100.0 * good / W / H, bad, rows, H, last, cols, W); vk_free(&v, &b); free(s);
    }
    return 0;
}
