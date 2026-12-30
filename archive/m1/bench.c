// Runs the develop shader on a float16 exposure image. Same source for PC (Cygwin) and Android.
#define VK_NO_PROTOTYPES
#include <vulkan/vulkan_core.h>
#include <dlfcn.h>
#include <math.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#define FN(X) \
 X(DestroyInstance) X(EnumeratePhysicalDevices) X(GetPhysicalDeviceProperties2) X(GetPhysicalDeviceQueueFamilyProperties) \
 X(GetPhysicalDeviceMemoryProperties) X(CreateDevice) X(GetDeviceQueue) X(CreateBuffer) X(GetBufferMemoryRequirements) \
 X(AllocateMemory) X(BindBufferMemory) X(MapMemory) X(InvalidateMappedMemoryRanges) X(FlushMappedMemoryRanges) X(CreateImage) X(GetImageMemoryRequirements) \
 X(BindImageMemory) X(CreateImageView) X(CreateSampler) X(CreateShaderModule) X(CreateDescriptorSetLayout) \
 X(CreatePipelineLayout) X(CreateComputePipelines) X(CreateDescriptorPool) X(AllocateDescriptorSets) \
 X(UpdateDescriptorSets) X(CreateCommandPool) X(AllocateCommandBuffers) X(BeginCommandBuffer) X(EndCommandBuffer) \
 X(CmdBindPipeline) X(CmdBindDescriptorSets) X(CmdPushConstants) X(CmdDispatch) X(CmdPipelineBarrier) \
 X(CmdCopyBufferToImage) X(CmdWriteTimestamp) X(CmdResetQueryPool) X(CreateQueryPool) X(GetQueryPoolResults) \
 X(QueueSubmit) X(QueueWaitIdle) X(DeviceWaitIdle) X(ResetCommandBuffer)
#define X(n) static PFN_vk##n vk##n;
FN(X)
#undef X
#define CK(e) do { VkResult r_ = (e); if (r_ != VK_SUCCESS) { fprintf(stderr, "%s:%d %s -> %d\n", __FILE__, __LINE__, #e, r_); exit(2); } } while (0)

static VkPhysicalDevice phys; static VkDevice dev; static VkPhysicalDeviceMemoryProperties mem;
static double now(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return t.tv_sec * 1e3 + t.tv_nsec * 1e-6; }
static void *readFile(const char *p, size_t *n) {
    FILE *f = fopen(p, "rb"); if (!f) { fprintf(stderr, "cannot open %s\n", p); exit(2); }
    fseek(f, 0, SEEK_END); *n = ftell(f); rewind(f); void *b = malloc(*n + 4);
    if (fread(b, 1, *n, f) != *n) exit(2);
    fclose(f); return b;
}
static uint16_t half(float v) {
    union { float f; uint32_t u; } x = { v }; uint32_t s = (x.u >> 16) & 0x8000; float a = fabsf(v);
    if (a >= 65504.f) return s | 0x7bff;
    if (a < 6.103515625e-5f) return s | (uint16_t)lrintf(a * 16777216.f);
    x.f = a; uint32_t m = x.u + 0x0fff + ((x.u >> 13) & 1); return s | (uint16_t)((m - 0x38000000) >> 13);
}
static uint32_t memType(uint32_t bits, const VkMemoryPropertyFlags *want, int n) {
    for (int w = 0; w < n; w++) for (uint32_t i = 0; i < mem.memoryTypeCount; i++)
        if ((bits >> i & 1) && (mem.memoryTypes[i].propertyFlags & want[w]) == want[w]) return i;
    fprintf(stderr, "no memory type\n"); exit(2);
}
typedef struct { VkBuffer b; VkDeviceMemory m; void *p; VkDeviceSize n; VkMemoryPropertyFlags f; } Buf;
static Buf mkBuf(VkDeviceSize n, VkBufferUsageFlags use) {
    enum { DL = 1, HV = 2, HC = 4, CA = 8 };
    const VkMemoryPropertyFlags w[] = { DL | HV | HC | CA, DL | HV | CA, DL | HV | HC, HV | HC };
    Buf r = { .n = n };
    VkBufferCreateInfo ci = { VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO, .size = n, .usage = use };
    CK(vkCreateBuffer(dev, &ci, 0, &r.b)); VkMemoryRequirements q; vkGetBufferMemoryRequirements(dev, r.b, &q);
    VkMemoryAllocateInfo ai = { VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO, .allocationSize = q.size, .memoryTypeIndex = memType(q.memoryTypeBits, w, 4) };
    r.f = mem.memoryTypes[ai.memoryTypeIndex].propertyFlags;
    CK(vkAllocateMemory(dev, &ai, 0, &r.m)); CK(vkBindBufferMemory(dev, r.b, r.m, 0)); CK(vkMapMemory(dev, r.m, 0, VK_WHOLE_SIZE, 0, &r.p));
    return r;
}
static void sync_(Buf *b, int read) {
    if (b->f & VK_MEMORY_PROPERTY_HOST_COHERENT_BIT) return;
    VkMappedMemoryRange g = { VK_STRUCTURE_TYPE_MAPPED_MEMORY_RANGE, .memory = b->m, .size = VK_WHOLE_SIZE };
    if (read) CK(vkInvalidateMappedMemoryRanges(dev, 1, &g)); else CK(vkFlushMappedMemoryRanges(dev, 1, &g));
}
static int cmpd(const void *a, const void *b) { double d = *(double *)a - *(double *)b; return (d > 0) - (d < 0); }

int main(int argc, char **argv) {
    const char *spv = 0, *stock = 0, *in = 0, *out = 0; int W = 4080, H = 3060, gx = 32, gy = 32, fl = 0, reps = 5, tile = 1024, split = 0, radius = 0, ss = 1; uint32_t seed = 1;
    for (int i = 1; i < argc; i++) {
        #define A(s) (!strcmp(argv[i], s) && i + 1 < argc)
        if (A("--spv")) spv = argv[++i]; else if (A("--stock")) stock = argv[++i]; else if (A("--in")) in = argv[++i];
        else if (A("--out")) out = argv[++i]; else if (A("--size")) sscanf(argv[++i], "%dx%d", &W, &H);
        else if (A("--group")) sscanf(argv[++i], "%dx%d", &gx, &gy); else if (A("--float")) fl = atoi(argv[++i]);
        else if (A("--reps")) reps = atoi(argv[++i]); else if (A("--tile")) tile = atoi(argv[++i]);
        else if (A("--split")) split = atoi(argv[++i]); else if (A("--seed")) seed = atoi(argv[++i]);
        else if (A("--ss")) ss = atoi(argv[++i]);
        else if (A("--radius")) radius = atoi(argv[++i]);
        else { fprintf(stderr, "bad arg %s\n", argv[i]); return 1; }
    }
    void *lib = 0; const char *names[] = { "/cygdrive/c/Windows/System32/vulkan-1.dll", "libvulkan.so" };
    for (int i = 0; i < 2 && !lib; i++) lib = dlopen(names[i], RTLD_NOW);
    if (!lib) { fprintf(stderr, "no vulkan\n"); return 2; }
    PFN_vkGetInstanceProcAddr gipa = (PFN_vkGetInstanceProcAddr)dlsym(lib, "vkGetInstanceProcAddr");
    PFN_vkCreateInstance ci = (PFN_vkCreateInstance)gipa(0, "vkCreateInstance"); VkInstance inst;
    VkApplicationInfo app = { VK_STRUCTURE_TYPE_APPLICATION_INFO, .apiVersion = VK_API_VERSION_1_3 };
    VkInstanceCreateInfo ic = { VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO, .pApplicationInfo = &app };
    CK(ci(&ic, 0, &inst));
    #define X(n) if (!(vk##n = (PFN_vk##n)gipa(inst, "vk" #n))) { fprintf(stderr, "missing vk" #n "\n"); return 2; }
    FN(X)
    #undef X
    uint32_t n = 1; vkEnumeratePhysicalDevices(inst, &n, &phys);
    VkPhysicalDeviceProperties2 pr = { VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2 }; vkGetPhysicalDeviceProperties2(phys, &pr);
    vkGetPhysicalDeviceMemoryProperties(phys, &mem);
    VkQueueFamilyProperties qf[16]; n = 16; vkGetPhysicalDeviceQueueFamilyProperties(phys, &n, qf);
    uint32_t fam = 0; while (fam < n && !(qf[fam].queueFlags & VK_QUEUE_COMPUTE_BIT)) fam++;
    float prio = 0.0f;
    VkDeviceQueueCreateInfo qc = { VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO, .queueFamilyIndex = fam, .queueCount = 1, .pQueuePriorities = &prio };
    VkPhysicalDeviceVulkan12Features f12 = { VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_2_FEATURES, .shaderFloat16 = 1 };
    VkPhysicalDeviceVulkan11Features f11 = { VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_1_FEATURES, &f12, .storageBuffer16BitAccess = 1 };
    VkPhysicalDeviceVulkan13Features f13 = { VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_3_FEATURES, &f11, .maintenance4 = 1 };
    VkDeviceCreateInfo dc = { VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO, &f13, .queueCreateInfoCount = 1, .pQueueCreateInfos = &qc };
    CK(vkCreateDevice(phys, &dc, 0, &dev)); VkQueue q; vkGetDeviceQueue(dev, fam, 0, &q);

    size_t sn, in_n, spn; uint8_t *st = readFile(stock, &sn); uint32_t *hd = (uint32_t *)st; int lw = hd[1], lr = hd[2]; if (!radius) radius = hd[3];
    float *sp = (float *)(st + 16); float *lut = sp + 6 + 9; void *sb = readFile(spv, &spn);
    VkDeviceSize px = (VkDeviceSize)W * H;
    Buf bi = mkBuf(px * 8, VK_BUFFER_USAGE_STORAGE_BUFFER_BIT), bo = mkBuf(px * (fl ? 16 : 4), VK_BUFFER_USAGE_STORAGE_BUFFER_BIT);
    Buf bu = mkBuf(256, VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT), bl = mkBuf(lw * lr * 8, VK_BUFFER_USAGE_TRANSFER_SRC_BIT);
    void *id = readFile(in, &in_n); if (in_n != px * 8) { fprintf(stderr, "input size mismatch\n"); return 1; }
    memcpy(bi.p, id, in_n); sync_(&bi, 0);
    for (int i = 0; i < lw * lr * 4; i++) ((uint16_t *)bl.p)[i] = half(lut[i]);
    sync_(&bl, 0);
    float *u = bu.p; float ub[20] = { sp[0], 1 / (sp[1] - sp[0]), lw, sp[5], sp[2], sp[3], sp[4], 0 };
    for (int c = 0; c < 3; c++) ub[8 + c] = sp[6 + c];
    memcpy(u, ub, sizeof ub); sync_(&bu, 0);

    VkImageCreateInfo mi = { VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO, .imageType = VK_IMAGE_TYPE_2D, .format = VK_FORMAT_R16G16B16A16_SFLOAT, .extent = { lw, lr, 1 }, .mipLevels = 1, .arrayLayers = 1, .samples = 1, .usage = VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT };
    VkImage img; CK(vkCreateImage(dev, &mi, 0, &img)); VkMemoryRequirements rq; vkGetImageMemoryRequirements(dev, img, &rq);
    VkMemoryPropertyFlags dl = 1; VkMemoryAllocateInfo ma = { VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO, .allocationSize = rq.size, .memoryTypeIndex = memType(rq.memoryTypeBits, &dl, 1) };
    VkDeviceMemory im; CK(vkAllocateMemory(dev, &ma, 0, &im)); CK(vkBindImageMemory(dev, img, im, 0));
    VkImageViewCreateInfo vi = { VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO, .image = img, .viewType = VK_IMAGE_VIEW_TYPE_2D, .format = mi.format, .subresourceRange = { 1, 0, 1, 0, 1 } };
    VkImageView iv; CK(vkCreateImageView(dev, &vi, 0, &iv));
    VkSamplerCreateInfo si = { VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO, .magFilter = VK_FILTER_LINEAR, .minFilter = VK_FILTER_LINEAR, .addressModeU = 2, .addressModeV = 2, .addressModeW = 2 };
    VkSampler sm; CK(vkCreateSampler(dev, &si, 0, &sm));

    VkDescriptorType ty[4] = { VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER };
    VkDescriptorSetLayoutBinding lb[4]; VkDescriptorPoolSize ps[4];
    for (int i = 0; i < 4; i++) { lb[i] = (VkDescriptorSetLayoutBinding){ i, ty[i], 1, VK_SHADER_STAGE_COMPUTE_BIT, 0 }; ps[i] = (VkDescriptorPoolSize){ ty[i], 1 }; }
    VkDescriptorSetLayoutCreateInfo lc = { VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO, .bindingCount = 4, .pBindings = lb };
    VkDescriptorSetLayout sl; CK(vkCreateDescriptorSetLayout(dev, &lc, 0, &sl));
    VkPushConstantRange pg = { VK_SHADER_STAGE_COMPUTE_BIT, 0, 20 };
    VkPipelineLayoutCreateInfo pc = { VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO, .setLayoutCount = 1, .pSetLayouts = &sl, .pushConstantRangeCount = 1, .pPushConstantRanges = &pg };
    VkPipelineLayout pl; CK(vkCreatePipelineLayout(dev, &pc, 0, &pl));
    VkDescriptorPoolCreateInfo dp = { VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO, .maxSets = 1, .poolSizeCount = 4, .pPoolSizes = ps };
    VkDescriptorPool pool; CK(vkCreateDescriptorPool(dev, &dp, 0, &pool));
    VkDescriptorSetAllocateInfo da = { VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO, .descriptorPool = pool, .descriptorSetCount = 1, .pSetLayouts = &sl };
    VkDescriptorSet ds; CK(vkAllocateDescriptorSets(dev, &da, &ds));
    VkDescriptorBufferInfo b0 = { bi.b, 0, VK_WHOLE_SIZE }, b1 = { bo.b, 0, VK_WHOLE_SIZE }, b3 = { bu.b, 0, VK_WHOLE_SIZE }; VkDescriptorImageInfo b2 = { sm, iv, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL };
    VkWriteDescriptorSet wr[4]; for (int i = 0; i < 4; i++) wr[i] = (VkWriteDescriptorSet){ VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET, .dstSet = ds, .dstBinding = i, .descriptorCount = 1, .descriptorType = ty[i], .pBufferInfo = i == 0 ? &b0 : i == 1 ? &b1 : i == 3 ? &b3 : 0, .pImageInfo = i == 2 ? &b2 : 0 };
    vkUpdateDescriptorSets(dev, 4, wr, 0, 0);

    if (gx % ss || gy % ss) { fprintf(stderr, "group must divide by ss\n"); return 1; }
    uint32_t need = 32u * (gx + 2 * radius) * (gy + 2 * radius) + 16u * gx * gy, have = pr.properties.limits.maxComputeSharedMemorySize;   // vec3 counted as 16 bytes
    if (need > have) { fprintf(stderr, "group %dx%d radius %d needs %u bytes of shared memory, device allows %u\n", gx, gy, radius, need, have); return 1; }
    double t0 = now(); VkShaderModuleCreateInfo mc = { VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO, .codeSize = spn, .pCode = sb }; VkShaderModule md; CK(vkCreateShaderModule(dev, &mc, 0, &md));
    int32_t sv[5] = { gx, gy, radius, fl, ss }; VkSpecializationMapEntry me[5]; for (int i = 0; i < 5; i++) me[i] = (VkSpecializationMapEntry){ i, i * 4, 4 };
    VkSpecializationInfo sz = { 5, me, 20, sv };
    VkComputePipelineCreateInfo cp = { VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO, .stage = { VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO, .stage = VK_SHADER_STAGE_COMPUTE_BIT, .module = md, .pName = "main", .pSpecializationInfo = &sz }, .layout = pl };
    VkPipeline pipe; CK(vkCreateComputePipelines(dev, 0, 1, &cp, 0, &pipe)); double tc = now() - t0;

    VkCommandPoolCreateInfo cc = { VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO, .flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT, .queueFamilyIndex = fam };
    VkCommandPool cpool; CK(vkCreateCommandPool(dev, &cc, 0, &cpool));
    VkCommandBufferAllocateInfo ca = { VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO, .commandPool = cpool, .commandBufferCount = 1 }; VkCommandBuffer cb; CK(vkAllocateCommandBuffers(dev, &ca, &cb));
    VkQueryPoolCreateInfo qi = { VK_STRUCTURE_TYPE_QUERY_POOL_CREATE_INFO, .queryType = VK_QUERY_TYPE_TIMESTAMP, .queryCount = 2 }; VkQueryPool qp; CK(vkCreateQueryPool(dev, &qi, 0, &qp));
    VkCommandBufferBeginInfo bb = { VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO }; VkSubmitInfo su = { VK_STRUCTURE_TYPE_SUBMIT_INFO, .commandBufferCount = 1, .pCommandBuffers = &cb };
    CK(vkBeginCommandBuffer(cb, &bb));
    VkImageMemoryBarrier ib = { VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER, .dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT, .newLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, .srcQueueFamilyIndex = ~0u, .dstQueueFamilyIndex = ~0u, .image = img, .subresourceRange = { 1, 0, 1, 0, 1 } };
    vkCmdPipelineBarrier(cb, 1, VK_PIPELINE_STAGE_TRANSFER_BIT, 0, 0, 0, 0, 0, 1, &ib);
    VkBufferImageCopy cr = { .imageSubresource = { 1, 0, 0, 1 }, .imageExtent = { lw, lr, 1 } }; vkCmdCopyBufferToImage(cb, bl.b, img, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &cr);
    ib.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT; ib.dstAccessMask = VK_ACCESS_SHADER_READ_BIT; ib.oldLayout = ib.newLayout; ib.newLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
    vkCmdPipelineBarrier(cb, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, 0, 0, 0, 0, 0, 1, &ib);
    CK(vkEndCommandBuffer(cb)); CK(vkQueueSubmit(q, 1, &su, 0)); CK(vkQueueWaitIdle(q));

    double *gpu = calloc(reps, 8), *wall = calloc(reps, 8), worst = 0;
    gx /= ss; gy /= ss;                              // from here on in output pixels
    int tx = (tile + gx - 1) / gx * gx, tyy = (tile + gy - 1) / gy * gy;
    for (int r = 0; r < reps; r++) {
        double w0 = now(); int open = 0;
        for (int y = 0; y < H; y += tyy) for (int x = 0; x < W; x += tx) {
            if (!open) { CK(vkBeginCommandBuffer(cb, &bb)); vkCmdResetQueryPool(cb, qp, 0, 2); vkCmdWriteTimestamp(cb, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, qp, 0);
                vkCmdBindPipeline(cb, VK_PIPELINE_BIND_POINT_COMPUTE, pipe); vkCmdBindDescriptorSets(cb, VK_PIPELINE_BIND_POINT_COMPUTE, pl, 0, 1, &ds, 0, 0); open = 1; }
            int32_t pcv[5] = { x, y, W, H, (int32_t)seed }; vkCmdPushConstants(cb, pl, VK_SHADER_STAGE_COMPUTE_BIT, 0, 20, pcv);
            int gw = W - x < tx ? W - x : tx, gh = H - y < tyy ? H - y : tyy; vkCmdDispatch(cb, (gw + gx - 1) / gx, (gh + gy - 1) / gy, 1);
            if (split || (y + tyy >= H && x + tx >= W)) {
                VkMemoryBarrier hb = { VK_STRUCTURE_TYPE_MEMORY_BARRIER, .srcAccessMask = VK_ACCESS_SHADER_WRITE_BIT, .dstAccessMask = VK_ACCESS_HOST_READ_BIT };
                vkCmdPipelineBarrier(cb, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_HOST_BIT, 0, 1, &hb, 0, 0, 0, 0);
                vkCmdWriteTimestamp(cb, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, qp, 1); CK(vkEndCommandBuffer(cb)); CK(vkQueueSubmit(q, 1, &su, 0)); CK(vkQueueWaitIdle(q));
                uint64_t ts[2]; CK(vkGetQueryPoolResults(dev, qp, 0, 2, 16, ts, 8, VK_QUERY_RESULT_64_BIT | VK_QUERY_RESULT_WAIT_BIT));
                double ms = (ts[1] - ts[0]) * (double)pr.properties.limits.timestampPeriod * 1e-6; gpu[r] += ms; if (ms > worst) worst = ms; open = 0; }
        }
        wall[r] = now() - w0;
    }
    if (out) { sync_(&bo, 1); FILE *f = fopen(out, "wb"); if (!f || fwrite(bo.p, 1, bo.n, f) != bo.n) { fprintf(stderr, "write failed\n"); return 2; } fclose(f); }
    double first = gpu[0]; qsort(gpu, reps, 8, cmpd); qsort(wall, reps, 8, cmpd);
    printf("%s | %dx%d group %dx%d cells ss%d r%d tile %d split %d | compile %.0f ms | gpu first %.1f median %.1f max %.1f ms | wall median %.1f ms | longest submit %.1f ms\n",
           pr.properties.deviceName, W, H, gx * ss, gy * ss, ss, radius, tile, split, tc, first, gpu[reps / 2], gpu[reps - 1], wall[reps / 2], worst);
    vkDeviceWaitIdle(dev); return 0;
}
