// Shared by all engine shaders.
#extension GL_EXT_shader_explicit_arithmetic_types_float16 : require
#extension GL_EXT_shader_explicit_arithmetic_types_int16 : require
#extension GL_EXT_shader_16bit_storage : require
#extension GL_GOOGLE_include_directive : enable

// Reproducible random numbers: the same pixel and seed always give the same crystals.
uvec4 pcg4d(uvec4 v) {
    v = v * 1664525u + 1013904223u;
    v.x += v.y * v.w; v.y += v.z * v.x; v.z += v.x * v.y; v.w += v.y * v.z;
    v ^= v >> 16u;
    v.x += v.y * v.w; v.y += v.z * v.x; v.z += v.x * v.y; v.w += v.y * v.z;
    return v;
}

// Some sensors store 0 for everything below black, so the mean of a dark place is too bright by up to 0.4 times the noise. This is what to take off a mean of
// r times the noise; cut_mean in host/film.h has the reason, cut_excess the same formula.
vec4 cutExcess(vec4 r) { vec4 s = sqrt(max(r, vec4(0.02))); return exp(0.96483 + s * (-3.3484 + s * (1.3446 + s * (-1.145 - s * 0.10987)))); }
vec4 cutOff(vec4 mean, vec4 S, vec4 O, float pull) { vec4 sd = sqrt(O), x = max(mean - sd * cutExcess(mean / sd), vec4(0)); sd = sqrt(S * x + O); x = cutExcess(mean / sd); return sd * (x - pull * sqrt(x)); }      // noise = S * light + O; two steps, because the noise depends on the true value

// Small tables: lens shading, film curves, print colours, rainbow. Normally they are textures and the graphics chip interpolates them for free. On the Galaxy S24 Ultra (30 December 2026)
// textures came out wrong: random pure colours, with hard edges along the 16 x 12 cells of the lens shading map. With NOTEX the same tables lie in ordinary memory, four half-precision
// numbers in two whole ones, behind their size, and are interpolated here. The self-check (host/studio.h) finds out which way a phone needs.
#ifdef NOTEX
#define TABLE_DATA(NAME, AT) layout(set = 0, binding = AT, std430) readonly buffer NAME##Table { ivec4 NAME##Size; uvec2 NAME##Data[]; }; \
    vec4 NAME##Cell(int x, int y, int z) { ivec3 n = NAME##Size.xyz, p = clamp(ivec3(x, y, z), ivec3(0), n - 1); uvec2 v = NAME##Data[(p.z * n.y + p.y) * n.x + p.x]; return vec4(unpackHalf2x16(v.x), unpackHalf2x16(v.y)); } \
    vec4 NAME##Flat(vec2 q, int z) { ivec2 a = ivec2(floor(q)); vec2 f = q - vec2(a); return mix(mix(NAME##Cell(a.x, a.y, z), NAME##Cell(a.x + 1, a.y, z), f.x), mix(NAME##Cell(a.x, a.y + 1, z), NAME##Cell(a.x + 1, a.y + 1, z), f.x), f.y); }
#define TABLE2(NAME, AT) TABLE_DATA(NAME, AT) vec4 NAME##At(vec2 p) { return NAME##Flat(p * vec2(NAME##Size.xy) - 0.5, 0); }
#define TABLE3(NAME, AT) TABLE_DATA(NAME, AT) vec4 NAME##At(vec3 p) { vec3 q = p * vec3(NAME##Size.xyz) - 0.5; int z = int(floor(q.z)); return mix(NAME##Flat(q.xy, z), NAME##Flat(q.xy, z + 1), q.z - float(z)); }
#else
#define TABLE2(NAME, AT) layout(set = 0, binding = AT) uniform sampler2D NAME; vec4 NAME##At(vec2 p) { return textureLod(NAME, p, 0.0); }
#define TABLE3(NAME, AT) layout(set = 0, binding = AT) uniform sampler3D NAME; vec4 NAME##At(vec3 p) { return textureLod(NAME, p, 0.0); }
#endif
