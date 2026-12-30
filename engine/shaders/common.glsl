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
