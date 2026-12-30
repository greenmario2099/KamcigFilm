// A clipped colour is rebuilt from the colours that still hold detail, in the proportions of the light right beside the burnt-out area. Where nothing holds detail, the
// light stays as bright as it was at the edge. So there is no step anywhere, neither at the start of the damage nor at its core (tests/check_bands.py).
// TINT_AT: free binding of the shader that includes this.
layout(set = 0, binding = TINT_AT, std430) readonly buffer Tint { vec4 tint[]; };      // colour of the light near burnt-out areas per 16 x 16 sensor pixels, sum 1 (film_tint in host/film.h)
vec3 tintAt(vec2 p) {                                                                   // p: place in sensor pixels
    ivec2 n = (source.xy + 15) / 16; vec2 t = clamp(p / 16.0 - 0.5, vec2(0), vec2(n - 1)); ivec2 a = ivec2(t), b = min(a + 1, n - 1); t -= vec2(a);
    return max(mix(mix(tint[a.y * n.x + a.x].xyz, tint[a.y * n.x + b.x].xyz, t.x), mix(tint[b.y * n.x + a.x].xyz, tint[b.y * n.x + b.x].xyz, t.x), t.y), vec3(0.01));
}
vec4 repair(vec4 v, vec4 gain, vec2 p) {
    if ((size.z & 256) == 0) return v;
    vec4 lim = clipAt * gain, w = smoothstep(vec4(0.92), vec4(0.99), v / lim);
    if (all(equal(w, vec4(0)))) return v;
    ivec4 c = ivec4(size.z, size.z >> 2, size.z >> 4, size.z >> 6) & 3;
    vec3 k = tintAt(p), s = vec3(0), n = vec3(0), u = vec3(0);
    for (int i = 0; i < 4; ++i) { s[c[i]] += v[i]; n[c[i]] += 1.0; u[c[i]] = max(u[c[i]], w[i]); }
    s = max(s / n, vec3(0)); vec3 f = max(k, vec3(0.2)), e = u * s / f; float low = max(e.x, max(e.y, e.z)), few = 1e-3 * dot(k, f);      // f: a colour with a tiny share must not decide alone how bright it was. low: at least this bright, says every clipped colour
    float bright = max((dot((1.0 - u) * s, k) + few * low) / (dot((1.0 - u) * k, f) + few), low);
    for (int i = 0; i < 4; ++i) v[i] = mix(v[i], max(v[i], k[c[i]] * bright), w[i]);
    return v;
}
// How far a pixel is on its last stop before every colour is burnt out, 0 to 1: r = its colours compared with the sensor's limits.
float ending(float r) { return smoothstep(-1.0, 0.0, log2(max(r, 1e-6))); }
