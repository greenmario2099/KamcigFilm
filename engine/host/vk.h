// Minimal Vulkan compute layer shared by the photo engine and the experiment runner.
// Same source for the PC (Cygwin) and Android. Header-only so there is one compile unit to reason about.
#pragma once
#define VK_NO_PROTOTYPES
#include <vulkan/vulkan_core.h>
#include <dlfcn.h>
#include <setjmp.h>
#include <stdarg.h>
#include <math.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#define VK_FUNCS(X) \
 X(EnumeratePhysicalDevices) X(GetPhysicalDeviceProperties2) X(GetPhysicalDeviceFeatures2) X(GetPhysicalDeviceQueueFamilyProperties) \
 X(GetPhysicalDeviceMemoryProperties) X(CreateDevice) X(GetDeviceQueue) X(CreateBuffer) X(GetBufferMemoryRequirements) \
 X(AllocateMemory) X(FreeMemory) X(DestroyBuffer) X(BindBufferMemory) X(MapMemory) X(InvalidateMappedMemoryRanges) X(FlushMappedMemoryRanges) \
 X(CreateImage) X(GetImageMemoryRequirements) X(BindImageMemory) X(CreateImageView) X(DestroyImageView) X(DestroyImage) X(CreateSampler) X(CreateShaderModule) \
 X(DestroyShaderModule) X(CreateDescriptorSetLayout) X(CreatePipelineLayout) X(CreateComputePipelines) X(CreatePipelineCache) \
 X(GetPipelineCacheData) X(CreateDescriptorPool) X(AllocateDescriptorSets) X(UpdateDescriptorSets) X(CreateCommandPool) \
 X(AllocateCommandBuffers) X(FreeCommandBuffers) X(BeginCommandBuffer) X(EndCommandBuffer) X(CmdBindPipeline) X(CmdBindDescriptorSets) \
 X(CmdPushConstants) X(CmdDispatch) X(CmdPipelineBarrier) X(CmdCopyBufferToImage) X(CmdWriteTimestamp) X(CmdResetQueryPool) \
 X(CreateQueryPool) X(GetQueryPoolResults) X(QueueSubmit) X(QueueWaitIdle) X(CreateFence) X(WaitForFences) X(ResetFences) X(DeviceWaitIdle)
#define X(n) static PFN_vk##n vk##n;
VK_FUNCS(X)
#undef X
// Something the engine cannot recover from: out of memory, missing files, a lost GPU. An app sets `trap` first, gets control back there, shows
// `trouble` and opens the engine anew; the command line tools print it and stop.
static __thread jmp_buf *trap; static __thread char trouble[300];
__attribute__((noreturn, format(printf, 1, 2))) static void fail(const char *fmt, ...) { va_list a; va_start(a, fmt); vsnprintf(trouble, sizeof trouble, fmt, a); va_end(a); if (trap) longjmp(*trap, 1); fprintf(stderr, "%s\n", trouble); exit(2); }
#define CK(e) do { VkResult r_ = (e); if (r_ != VK_SUCCESS) fail("GPU error %d at %.60s", r_, #e); } while (0)

typedef struct {
    VkPhysicalDevice phys; VkDevice dev; VkQueue q; uint32_t fam; VkPhysicalDeviceMemoryProperties mem; VkPhysicalDeviceLimits lim;
    int old, plain, proven; char name[256], about[1200]; VkDescriptorPool pool;      // old: before Vulkan 1.2, needs its shaders written in an older form; plain: tables in ordinary memory instead of textures (TABLE_DATA in shaders/common.glsl); proven: a graphics chip on which textures have been seen to work
    VkCommandPool cmds; VkPipelineCache cache; VkSampler linear;
} Vk;
typedef struct { VkBuffer b; VkDeviceMemory m; void *p; VkDeviceSize n; VkMemoryPropertyFlags f; int constant; } Buf;
typedef struct { VkImage i; VkImageView v; VkDeviceMemory m; int w, h, d; Buf plain; } Img;      // a texture, or the same table as a buffer
typedef struct { VkPipeline p; VkPipelineLayout l; VkDescriptorSet s; } Pass;
typedef struct { const Buf *b; const Img *i; VkDeviceSize off, n; } Bind;      // off and n select part of a buffer; n = 0 means all of it
enum { MEM_GPU, MEM_UPLOAD, MEM_READBACK, MEM_CONSTANT };      // the last one is for small tables of settings: phones load them into registers instead of reading memory at every pixel

__attribute__((unused)) static double now_ms(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return t.tv_sec * 1e3 + t.tv_nsec * 1e-6; }

static void *read_file(const char *p, size_t *n) {
    FILE *f = fopen(p, "rb"); if (!f) fail("cannot open %s", p);
    fseek(f, 0, SEEK_END); *n = (size_t)ftell(f); rewind(f); void *b = malloc(*n + 8);
    if (!b || fread(b, 1, *n, f) != *n) { fclose(f); free(b); fail("cannot read %s", p); }
    fclose(f); return b;
}

static uint16_t to_half(float v) {                  // round to nearest even, clamps instead of overflowing
    union { float f; uint32_t u; } x = { v }; uint32_t s = (x.u >> 16) & 0x8000; float a = fabsf(v);
    if (a >= 65504.f) return s | 0x7bff;
    if (a < 6.103515625e-5f) return s | (uint16_t)lrintf(a * 16777216.f);
    x.f = a; uint32_t m = x.u + 0x0fff + ((x.u >> 13) & 1); return s | (uint16_t)((m - 0x38000000) >> 13);
}

static uint32_t vk_memtype(const Vk *v, uint32_t bits, int use) {
    enum { DL = 1, HV = 2, HC = 4, CA = 8 };
    static const uint32_t want[3][4] = { { DL, 0, 0, 0 }, { DL | HV | HC, HV | HC, 0, 0 }, { DL | HV | CA | HC, DL | HV | CA, HV | CA, HV } };
    for (int w = 0; w < 4; w++) {
        uint32_t best = ~0u;
        for (uint32_t i = 0; i < v->mem.memoryTypeCount; i++) {
            uint32_t f = v->mem.memoryTypes[i].propertyFlags; if (f & ~15u) continue;      // memory for special purposes: protected videos, or only while a picture is being drawn
            if (!(bits >> i & 1) || (f & want[use][w]) != want[use][w] || !want[use][w]) continue;
            if (use == MEM_GPU && (f & HV) && best != ~0u) continue;            // prefer memory the CPU never touches
            if (best == ~0u || (use == MEM_GPU && !(f & HV))) best = i;
        }
        if (best != ~0u) return best;
    }
    fail("no memory type");
}

// Blocks of 32 x 32 pixels need this much; a chip may allow less.
static int vk_small(const Vk *v) { return v->lim.maxComputeWorkGroupInvocations < 1024 || v->lim.maxComputeWorkGroupSize[0] < 64 || v->lim.maxComputeWorkGroupSize[1] < 64 || v->lim.maxComputeSharedMemorySize < 32768; }
static Vk vk_open(const void *cache, size_t cache_n) {
    Vk v = { 0 }; void *lib = 0; const char *names[] = { "/cygdrive/c/Windows/System32/vulkan-1.dll", "libvulkan.so" };
    for (int i = 0; i < 2 && !lib; i++) lib = dlopen(names[i], RTLD_NOW);
    if (!lib) fail("this device has no Vulkan");
    PFN_vkGetInstanceProcAddr gipa = (PFN_vkGetInstanceProcAddr)dlsym(lib, "vkGetInstanceProcAddr");
    PFN_vkCreateInstance ci = (PFN_vkCreateInstance)gipa(0, "vkCreateInstance"); VkInstance inst;
    VkApplicationInfo app = { VK_STRUCTURE_TYPE_APPLICATION_INFO, .apiVersion = VK_API_VERSION_1_3 };
    VkInstanceCreateInfo ic = { VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO, .pApplicationInfo = &app }; CK(ci(&ic, 0, &inst));
    #define X(n) if (!(vk##n = (PFN_vk##n)gipa(inst, "vk" #n))) fail("missing vk" #n);
    VK_FUNCS(X)
    #undef X
    uint32_t n = 1; vkEnumeratePhysicalDevices(inst, &n, &v.phys); if (!n) fail("no GPU");
    VkPhysicalDeviceProperties2 pr = { VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2 }; vkGetPhysicalDeviceProperties2(v.phys, &pr);
    v.lim = pr.properties.limits; snprintf(v.name, sizeof v.name, "%s", pr.properties.deviceName); vkGetPhysicalDeviceMemoryProperties(v.phys, &v.mem);
    VkQueueFamilyProperties qf[16]; n = 16; vkGetPhysicalDeviceQueueFamilyProperties(v.phys, &n, qf);
    v.fam = ~0u; for (uint32_t i = 0; i < n; i++) if (qf[i].queueFlags & VK_QUEUE_COMPUTE_BIT) {          // a compute-only family keeps the screen smooth
        if (v.fam == ~0u || !(qf[i].queueFlags & VK_QUEUE_GRAPHICS_BIT)) { v.fam = i; if (!(qf[i].queueFlags & VK_QUEUE_GRAPHICS_BIT)) break; } }
    float prio = 0.f; VkDeviceQueueCreateInfo qc = { VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO, .queueFamilyIndex = v.fam, .queueCount = 1, .pQueuePriorities = &prio };
    // Phones differ in how new their Vulkan is: the S23 Ultra has 1.3, for the S22 only 1.1 is promised. What the engine needs is the same everywhere, numbers of 16 bits; only the
    // way to ask for them changed. FILM_VULKAN=1 in the environment pretends to be an old driver, for tests.
    uint32_t api = pr.properties.apiVersion; const char *less = getenv("FILM_VULKAN"); if (less && api > VK_MAKE_API_VERSION(0, 1, atoi(less), 0)) api = VK_MAKE_API_VERSION(0, 1, atoi(less), 0); if (api < VK_API_VERSION_1_1) fail("this phone's graphics driver is too old"); v.old = api < VK_API_VERSION_1_2;
    VkPhysicalDeviceVulkan12Features f12 = { VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_2_FEATURES, .shaderFloat16 = 1 };
    VkPhysicalDeviceVulkan11Features f11 = { VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_1_FEATURES, &f12, .storageBuffer16BitAccess = 1 };
    VkPhysicalDeviceVulkan13Features f13 = { VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_3_FEATURES, &f11, .maintenance4 = 1 };
    VkPhysicalDeviceShaderFloat16Int8Features half = { VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SHADER_FLOAT16_INT8_FEATURES, .shaderFloat16 = 1 }; VkPhysicalDevice16BitStorageFeatures store = { VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_16BIT_STORAGE_FEATURES, &half, .storageBuffer16BitAccess = 1 };
    VkPhysicalDeviceFeatures2 f2 = { VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2, api >= VK_API_VERSION_1_3 ? (void *)&f13 : (void *)&store, .features = { .shaderInt16 = 1 } };
    static const char *const more[] = { "VK_KHR_shader_float16_int8" }; VkDeviceCreateInfo dc = { VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO, &f2, .queueCreateInfoCount = 1, .pQueueCreateInfos = &qc, .enabledExtensionCount = v.old, .ppEnabledExtensionNames = more };
    { VkPhysicalDeviceShaderFloat16Int8Features a = { VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SHADER_FLOAT16_INT8_FEATURES }; VkPhysicalDevice16BitStorageFeatures b = { VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_16BIT_STORAGE_FEATURES, &a }; VkPhysicalDeviceFeatures2 has = { VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2, &b };
        vkGetPhysicalDeviceFeatures2(v.phys, &has); if (!a.shaderFloat16 || !b.storageBuffer16BitAccess || !has.features.shaderInt16) fail("this phone's graphics chip (%s) cannot calculate with numbers of 16 bits, which the app needs", v.name); }
    { char *t = v.about; int k = snprintf(t, sizeof v.about, "%s, Vulkan %u.%u.%u, driver %u.%u.%u (%08x), maker %x, device %x\nqueues", v.name, VK_API_VERSION_MAJOR(pr.properties.apiVersion), VK_API_VERSION_MINOR(pr.properties.apiVersion), VK_API_VERSION_PATCH(pr.properties.apiVersion), VK_API_VERSION_MAJOR(pr.properties.driverVersion), VK_API_VERSION_MINOR(pr.properties.driverVersion), VK_API_VERSION_PATCH(pr.properties.driverVersion), pr.properties.driverVersion, pr.properties.vendorID, pr.properties.deviceID);
        for (uint32_t i = 0; i < n && k < 900; i++) k += snprintf(t + k, sizeof v.about - k, " %x x %u%s", qf[i].queueFlags, qf[i].queueCount, i == v.fam ? " (used)" : ""); k += snprintf(t + k, sizeof v.about - k, "\nmemory"); for (uint32_t i = 0; i < v.mem.memoryTypeCount && k < 1000; i++) k += snprintf(t + k, sizeof v.about - k, " %x", v.mem.memoryTypes[i].propertyFlags);
        snprintf(t + k, sizeof v.about - k, "\nblocks up to %u x %u, %u together, shared %u, buffer range %u MB", v.lim.maxComputeWorkGroupSize[0], v.lim.maxComputeWorkGroupSize[1], v.lim.maxComputeWorkGroupInvocations, v.lim.maxComputeSharedMemorySize, v.lim.maxStorageBufferRange >> 20); }      // for the phone report
    v.proven = !getenv("FILM_UNKNOWN") && (strstr(v.name, "Adreno (TM) 740") || strstr(v.name, "Xclipse 920") || pr.properties.vendorID == 0x10de);      // S23 Ultra, S22, this PC. FILM_UNKNOWN=1: any other phone, for tests
    CK(vkCreateDevice(v.phys, &dc, 0, &v.dev)); vkGetDeviceQueue(v.dev, v.fam, 0, &v.q);
    VkDescriptorPoolSize ps[3] = { { VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 1200 }, { VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 200 }, { VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER, 300 } };
    VkDescriptorPoolCreateInfo dp = { VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO, .maxSets = 200, .poolSizeCount = 3, .pPoolSizes = ps }; CK(vkCreateDescriptorPool(v.dev, &dp, 0, &v.pool));
    VkCommandPoolCreateInfo cc = { VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO, .flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT, .queueFamilyIndex = v.fam }; CK(vkCreateCommandPool(v.dev, &cc, 0, &v.cmds));
    VkPipelineCacheCreateInfo pc = { VK_STRUCTURE_TYPE_PIPELINE_CACHE_CREATE_INFO, .initialDataSize = cache_n, .pInitialData = cache }; CK(vkCreatePipelineCache(v.dev, &pc, 0, &v.cache));
    VkSamplerCreateInfo si = { VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO, .magFilter = VK_FILTER_LINEAR, .minFilter = VK_FILTER_LINEAR, .addressModeU = 2, .addressModeV = 2, .addressModeW = 2 }; CK(vkCreateSampler(v.dev, &si, 0, &v.linear));
    return v;
}

static Buf vk_buffer(const Vk *v, VkDeviceSize n, int use) {
    Buf r = { .n = n, .constant = use == MEM_CONSTANT }; if (r.constant) use = MEM_UPLOAD; VkBufferCreateInfo ci = { VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO, .size = n, .usage = r.constant ? VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT : VK_BUFFER_USAGE_STORAGE_BUFFER_BIT | VK_BUFFER_USAGE_TRANSFER_SRC_BIT };
    CK(vkCreateBuffer(v->dev, &ci, 0, &r.b)); VkMemoryRequirements q; vkGetBufferMemoryRequirements(v->dev, r.b, &q);
    VkMemoryAllocateInfo ai = { VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO, .allocationSize = q.size, .memoryTypeIndex = vk_memtype(v, q.memoryTypeBits, use) };
    r.f = v->mem.memoryTypes[ai.memoryTypeIndex].propertyFlags; CK(vkAllocateMemory(v->dev, &ai, 0, &r.m)); CK(vkBindBufferMemory(v->dev, r.b, r.m, 0));
    if (use != MEM_GPU) CK(vkMapMemory(v->dev, r.m, 0, VK_WHOLE_SIZE, 0, &r.p));
    return r;
}
static void vk_free(const Vk *v, Buf *b) { if (b->b) { vkDestroyBuffer(v->dev, b->b, 0); vkFreeMemory(v->dev, b->m, 0); } memset(b, 0, sizeof *b); }
__attribute__((unused)) static void vk_free_img(const Vk *v, Img *i) { vk_free(v, &i->plain); if (i->i) { vkDestroyImageView(v->dev, i->v, 0); vkDestroyImage(v->dev, i->i, 0); vkFreeMemory(v->dev, i->m, 0); } memset(i, 0, sizeof *i); }
static void vk_sync(const Vk *v, const Buf *b, int reading) {           // makes CPU writes visible to the GPU, or the reverse
    if (b->f & VK_MEMORY_PROPERTY_HOST_COHERENT_BIT) return;
    VkMappedMemoryRange g = { VK_STRUCTURE_TYPE_MAPPED_MEMORY_RANGE, .memory = b->m, .size = VK_WHOLE_SIZE };
    if (reading) CK(vkInvalidateMappedMemoryRanges(v->dev, 1, &g)); else CK(vkFlushMappedMemoryRanges(v->dev, 1, &g));
}

static VkCommandBuffer vk_cmd(const Vk *v) {
    VkCommandBufferAllocateInfo ca = { VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO, .commandPool = v->cmds, .commandBufferCount = 1 }; VkCommandBuffer cb; CK(vkAllocateCommandBuffers(v->dev, &ca, &cb)); return cb;
}
static void vk_begin(VkCommandBuffer cb) { VkCommandBufferBeginInfo b = { VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO }; CK(vkBeginCommandBuffer(cb, &b)); }
static void vk_run(const Vk *v, VkCommandBuffer cb) {
    CK(vkEndCommandBuffer(cb)); VkSubmitInfo su = { VK_STRUCTURE_TYPE_SUBMIT_INFO, .commandBufferCount = 1, .pCommandBuffers = &cb }; CK(vkQueueSubmit(v->q, 1, &su, 0)); CK(vkQueueWaitIdle(v->q));
}

// Float table as a filtered half-float RGBA texture; d > 1 makes it three-dimensional.
static Img vk_table16(const Vk *v, int w, int h, int d, const uint16_t *rgba) {
    Img r = { .w = w, .h = h, .d = d }; size_t n = (size_t)w * h * d * 4;
    if (v->plain) { r.plain = vk_buffer(v, 16 + n * 2, MEM_UPLOAD); memcpy(r.plain.p, (int32_t[]){ w, h, d, 0 }, 16); memcpy((char *)r.plain.p + 16, rgba, n * 2); vk_sync(v, &r.plain, 0); return r; }
    Buf s = vk_buffer(v, n * 2, MEM_UPLOAD); memcpy(s.p, rgba, n * 2);
    const char *fault = getenv("FILM_FAULT"); if (fault && strstr(fault, "texture")) { uint32_t q = 7; for (size_t i = 0; i < n; i++) { q = q * 1664525u + 1013904223u; if (q >> 30) ((uint16_t *)s.p)[i] ^= q >> 9 & 0x7fff; } }      // for tests: a phone that reads textures wrong, as the S24 Ultra did
    vk_sync(v, &s, 0);
    VkImageCreateInfo mi = { VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO, .imageType = d > 1 ? VK_IMAGE_TYPE_3D : VK_IMAGE_TYPE_2D, .format = VK_FORMAT_R16G16B16A16_SFLOAT, .extent = { w, h, d }, .mipLevels = 1, .arrayLayers = 1, .samples = 1, .usage = VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT };
    CK(vkCreateImage(v->dev, &mi, 0, &r.i)); VkMemoryRequirements rq; vkGetImageMemoryRequirements(v->dev, r.i, &rq);
    VkMemoryAllocateInfo ma = { VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO, .allocationSize = rq.size, .memoryTypeIndex = vk_memtype(v, rq.memoryTypeBits, MEM_GPU) }; CK(vkAllocateMemory(v->dev, &ma, 0, &r.m)); CK(vkBindImageMemory(v->dev, r.i, r.m, 0));
    VkImageViewCreateInfo vi = { VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO, .image = r.i, .viewType = d > 1 ? VK_IMAGE_VIEW_TYPE_3D : VK_IMAGE_VIEW_TYPE_2D, .format = mi.format, .subresourceRange = { 1, 0, 1, 0, 1 } }; CK(vkCreateImageView(v->dev, &vi, 0, &r.v));
    VkCommandBuffer cb = vk_cmd(v); vk_begin(cb);
    VkImageMemoryBarrier ib = { VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER, .dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT, .newLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, .srcQueueFamilyIndex = ~0u, .dstQueueFamilyIndex = ~0u, .image = r.i, .subresourceRange = { 1, 0, 1, 0, 1 } };
    vkCmdPipelineBarrier(cb, 1, VK_PIPELINE_STAGE_TRANSFER_BIT, 0, 0, 0, 0, 0, 1, &ib);
    VkBufferImageCopy cr = { .imageSubresource = { 1, 0, 0, 1 }, .imageExtent = { w, h, d } }; vkCmdCopyBufferToImage(cb, s.b, r.i, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &cr);
    ib.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT; ib.dstAccessMask = VK_ACCESS_SHADER_READ_BIT; ib.oldLayout = ib.newLayout; ib.newLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
    vkCmdPipelineBarrier(cb, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, 0, 0, 0, 0, 0, 1, &ib); vk_run(v, cb); vkFreeCommandBuffers(v->dev, v->cmds, 1, &cb); vk_free(v, &s); return r;
}

static Img vk_table(const Vk *v, int w, int h, int d, const float *rgba) {
    size_t n = (size_t)w * h * d * 4; uint16_t *t = malloc(n * 2); for (size_t i = 0; i < n; i++) t[i] = to_half(rgba[i]);
    Img r = vk_table16(v, w, h, d, t); free(t); return r;
}

static VkDescriptorType vk_kind(const Bind *b) { return !b->b ? b->i->plain.b ? VK_DESCRIPTOR_TYPE_STORAGE_BUFFER : VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER : b->b->constant ? VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER : VK_DESCRIPTOR_TYPE_STORAGE_BUFFER; }
// Points an existing step at (other) resources, in binding order 0, 1, 2...
static void vk_bind(const Vk *v, VkDescriptorSet set, const Bind *bind, int nb) {
    VkDescriptorBufferInfo bi[16]; VkDescriptorImageInfo ii[16]; VkWriteDescriptorSet wr[16];
    for (int i = 0; i < nb; i++) {
        if (!bind[i].b && bind[i].i->plain.b) bi[i] = (VkDescriptorBufferInfo){ bind[i].i->plain.b, 0, VK_WHOLE_SIZE }; else if (bind[i].b) bi[i] = (VkDescriptorBufferInfo){ bind[i].b->b, bind[i].off, bind[i].n ? bind[i].n : VK_WHOLE_SIZE }; else ii[i] = (VkDescriptorImageInfo){ v->linear, bind[i].i->v, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL };
        wr[i] = (VkWriteDescriptorSet){ VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET, .dstSet = set, .dstBinding = i, .descriptorCount = 1, .descriptorType = vk_kind(&bind[i]), .pBufferInfo = &bi[i], .pImageInfo = &ii[i] };
    }
    vkUpdateDescriptorSets(v->dev, nb, wr, 0, 0);
}
// One compute step: compiled shader plus its bindings.
static Pass vk_pass(const Vk *v, const void *spv, size_t spn, const Bind *bind, int nb, const int32_t *spec, int ns, int push_bytes) {
    Pass r; VkDescriptorSetLayoutBinding lb[16];
    for (int i = 0; i < nb; i++) lb[i] = (VkDescriptorSetLayoutBinding){ i, vk_kind(&bind[i]), 1, VK_SHADER_STAGE_COMPUTE_BIT, 0 };
    VkDescriptorSetLayoutCreateInfo lc = { VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO, .bindingCount = nb, .pBindings = lb }; VkDescriptorSetLayout sl; CK(vkCreateDescriptorSetLayout(v->dev, &lc, 0, &sl));
    VkPushConstantRange pg = { VK_SHADER_STAGE_COMPUTE_BIT, 0, push_bytes };
    VkPipelineLayoutCreateInfo pc = { VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO, .setLayoutCount = 1, .pSetLayouts = &sl, .pushConstantRangeCount = push_bytes ? 1 : 0, .pPushConstantRanges = &pg }; CK(vkCreatePipelineLayout(v->dev, &pc, 0, &r.l));
    VkDescriptorSetAllocateInfo da = { VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO, .descriptorPool = v->pool, .descriptorSetCount = 1, .pSetLayouts = &sl }; CK(vkAllocateDescriptorSets(v->dev, &da, &r.s)); vk_bind(v, r.s, bind, nb);
    VkShaderModuleCreateInfo mc = { VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO, .codeSize = spn, .pCode = spv }; VkShaderModule md; CK(vkCreateShaderModule(v->dev, &mc, 0, &md));
    VkSpecializationMapEntry me[24]; for (int i = 0; i < ns; i++) me[i] = (VkSpecializationMapEntry){ i, i * 4, 4 };
    VkSpecializationInfo sz = { ns, me, ns * 4, spec };
    VkComputePipelineCreateInfo cp = { VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO, .stage = { VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO, .stage = VK_SHADER_STAGE_COMPUTE_BIT, .module = md, .pName = "main", .pSpecializationInfo = &sz }, .layout = r.l };
    CK(vkCreateComputePipelines(v->dev, v->cache, 1, &cp, 0, &r.p)); vkDestroyShaderModule(v->dev, md, 0); return r;
}

static void vk_dispatch(VkCommandBuffer cb, const Pass *p, const void *push, int push_bytes, int x, int y, int z) {
    vkCmdBindPipeline(cb, VK_PIPELINE_BIND_POINT_COMPUTE, p->p); vkCmdBindDescriptorSets(cb, VK_PIPELINE_BIND_POINT_COMPUTE, p->l, 0, 1, &p->s, 0, 0);
    if (push_bytes) vkCmdPushConstants(cb, p->l, VK_SHADER_STAGE_COMPUTE_BIT, 0, push_bytes, push);
    vkCmdDispatch(cb, x, y, z);
}
static void vk_barrier(VkCommandBuffer cb, int to_host) {               // every step may read what earlier steps wrote
    VkMemoryBarrier b = { VK_STRUCTURE_TYPE_MEMORY_BARRIER, .srcAccessMask = VK_ACCESS_SHADER_WRITE_BIT, .dstAccessMask = to_host ? VK_ACCESS_HOST_READ_BIT : VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_SHADER_WRITE_BIT };
    vkCmdPipelineBarrier(cb, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, to_host ? VK_PIPELINE_STAGE_HOST_BIT : VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, 0, 1, &b, 0, 0, 0, 0);
}
