// One block of numbers for the whole chain. Must match film_params in host/film.h and params() in film/pack.py.
layout(set = 0, binding = 0, std140) uniform Params {
    ivec4 size;            // width, height, colour filter pattern (2 bits per position; bit 8 = rebuild burnt-out highlights), seed
    vec4 black;            // per Bayer position
    vec4 scale;            // 1 / (white - black) / white balance, per Bayer position
    vec4 clipAt;           // value at which each position saturates after scaling (before lens shading)
    vec4 noiseS;           // shot noise per position, relative to scaled values
    vec4 noiseO;           // read noise per position
    vec4 gainMap;          // offset x, y and scale x, y of the lens shading map in texture coordinates
    vec4 cam2exp[3];       // rows: white-balanced camera RGB -> light in the film layers, middle grey = 1; cam2exp[0].w = what values are lifted by from raw.comp to expose.comp,
                           // cam2exp[1].w = how much more the noise varies over larger areas than from pixel to pixel: at high ISO the S22 smooths its RAW frames itself (results/evidence/phones.txt)
    vec4 coupler[3];       // rows: receiving layer; how much each layer's dye holds it back (log2 exposure per density)
    vec4 glow;             // halation strength per layer, w = how much brighter burnt-out lamps are than recorded
    vec4 curve;            // log2 exposure at the start of the curve table, 1 / range, table width, how much of a colour speck reaches the pixel beside it
    vec4 look;             // density at the start of the look table, 1 / range, table size, 1 = black-and-white film, + 2 = a film made from a recipe (host/maker.h)
    vec4 cloud[3];         // how one crystal's dye cloud covers its own pixel, a side pixel and a corner pixel, per layer; cloud[0].w = noise filter strength, cloud[1].w = colour share of the grain, cloud[2].w = how much less a wide bright sky glows
    vec4 across[10];       // emulsion scatter as two pairs of one-dimensional blurs: weights by distance 0..4, pair 0 then pair 1
    vec4 down[10];
    vec4 scanShift;        // change of print exposure, expressed as a density offset per layer
    vec4 grain;            // grain strength per layer (1 / pixel size already included); w = punch: 0 natural print, 1 punchy print
    vec4 overlap[3];       // rows: how much each film layer also sees of its neighbours' light; w = faint fog added to that layer
    vec4 burnt;            // how much brighter each layer sees pixels where every colour is burnt out, in stops (0 = as recorded); w = 1: the glow finds nothing but black outside the frame
    ivec4 source;          // width and height of the RAW photo, sensor pixels averaged into one picture pixel along each side (1 = full quality), 1 = long exposure: look for hot pixels + 2 = the sensor cut off everything below black + 4 = high ISO
    // a filter in front of the lens (filter.comp); size.z bit 9 tells the film steps that it is there
    vec4 filterAll[3];     // rows: camera colour -> light in the film layers behind the filter, for light as a whole
    vec4 filterPart[3];    // the same for its polarised part
    vec4 filterPlace;      // offset x, y and scale x, y: pixel -> place in the whole photo, 0 to 1
    vec4 filterDelay[2];   // the plastic's delay in nm over the whole photo: weights of 1, x, y, xx and xy, yy
    vec4 filterTurn;       // cosine and sine of twice the filter's angle, strength, 1 = plastic
    vec4 filterBase;       // photos measured with a polariser: cosine and sine of twice its angle in the picture that is developed
    vec4 filterMap;        // offset x, y and scale x, y: pixel -> cell of the map of polarised light
    ivec4 filterGrid;      // cells across and down, 1 = measured map, sensor pixels per cell
    vec4 filterWhite;      // colour of the clouds, length 1
    vec4 missed;           // what a sensor that cuts off black has taken off too much, scaled like the light, per Bayer position (film_black in host/film.h)
    vec4 gone;             // small pictures of films made from recipes: the grain that averaging has taken away, as a factor for the grain table, per layer; 0 at full size
};
// Cell sizes of the glow map (8 sensor pixels) and the inhibitor map (4), in picture pixels
#define GLOW_CELL max(8 / source.z, 1)
#define INHIB_CELL max(4 / source.z, 1)
// The glow: how far it reaches in cells, and how many products "across times down" describe it
#define REACH 24
#define PAIRS 5
#define HALF_SCALE 0.0625          // row sums of the glow are kept in half precision, which ends at 65504; the brightest possible sum is 420000
// camera colour (already white balanced; w grows to 1 over the last stop before every colour is burnt out) -> light in the three film layers. Behind a filter the first half is already
// done, and w also carries the mark of pixels whose green the sensor could not measure any more (+2)
#define FILTERED ((size.z & 512) != 0)
float lost(vec4 c) { return FILTERED ? step(1.5, c.w) : step(0.97, c.y); }
vec3 toFilm(vec4 c) {
    vec3 e; if (FILTERED) { e = c.xyz; c.w -= 2.0 * step(1.5, c.w); } else e = max(vec3(dot(cam2exp[0].xyz, c.xyz), dot(cam2exp[1].xyz, c.xyz), dot(cam2exp[2].xyz, c.xyz)), vec3(0));
    return clamp(vec3(dot(overlap[0].xyz, e), dot(overlap[1].xyz, e), dot(overlap[2].xyz, e)) * exp2(burnt.xyz * c.w), vec3(1e-4), vec3(6e4));
}
// Colour needs light: how much of it to keep where the mean green light is y and its noise variance is o. Where there is practically none, what looks like colour is error. In photos merged
// from many frames noise is smaller, that error is not, so it reaches further there
#ifndef LIT
#define LIT 0.1
#endif
#ifndef LITMANY
#define LITMANY 0.3
#endif
float lit(float y, float o) { float k = (source.w & 8) != 0 ? LITMANY : LIT; y = max(y, 0.0); return y * y / (y * y + k * k * o + 1e-12); }
