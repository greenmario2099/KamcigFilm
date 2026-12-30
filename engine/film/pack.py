"""Turns a film stock and a photo's metadata into the exact bytes the shaders read (see shaders/params.glsl)."""
import numpy as np, struct
import stock as st, reference as ref

def params(m, s, exposure=1.0, grain=1.0, halation=1.0, noise_filter=1.0, seed=1, look_range=(-.15, 2.25, 33), curve_n=st.NT, scan=0.0, cloud=(3., 3., 5.), matrix=None, punch=0.0, long=0):
    n = np.array(m["neutral"], float); c = list(m["cfa"]); rng = np.array(m["white"] - np.array(m["black"], float)); M, t = ref.camera_to_xyz(m)
    f = [struct.pack("<4i", m["w"], m["h"], c[0] | c[1] << 2 | c[2] << 4 | c[3] << 6 | 256, seed)]; v4 = lambda *a: f.append(np.array(a, np.float32).tobytes())
    v4(*m["black"]); v4(*[1 / rng[i] / n[c[i]] for i in range(4)]); v4(*[1 / n[c[i]] for i in range(4)])
    v4(*[m["noise"][2 * c[i]] / n[c[i]] for i in range(4)]); v4(*[m["noise"][2 * c[i] + 1] / n[c[i]] ** 2 for i in range(4)])
    if m["gm"][0]: v4(*[(-m["gm_org"][1 - k] / m["gm_step"][1 - k] + .5) / m["gm"][k] for k in (0, 1)], *[1 / m["gm_step"][1 - k] / m["gm"][k] for k in (0, 1)])
    else: v4(.5, .5, 0, 0)
    X = s["xyz2exp"] @ M * exposure / .18 if matrix is None else matrix
    for i, r in enumerate(X): v4(*r, 3 * max(m["noise"][2 * c[k] + 1] / n[c[k]] ** 2 for k in range(4)) ** .5 if i == 0 else float(i == 1))
    L2 = np.log2(10)
    for r in st.COUPLER.T: v4(*(r * L2), 0)
    v4(*(s["hal"] * halation), 0)
    lo, hi = st.LE0 * L2, st.LE1 * L2; v4(lo, 1 / (hi - lo), curve_n, 2.0 ** -(s["pix"] / 8.82) ** 2); v4(look_range[0], 1 / (look_range[1] - look_range[0]), look_range[2], scan); c3 = cloud_weights(np.array(cloud), s["pix"]); v4(*c3[0], noise_filter); v4(*c3[1], grain_layers(grain)[3]); v4(*c3[2], 0)
    U, V = split_scatter(s["scatter"]); [v4(*r, 0) for r in U.reshape(10, 3)]; [v4(*r, 0) for r in V.reshape(10, 3)]
    v4(*scan_shift(s, scan), 0); v4(*grain_layers(grain)[:3], punch); [v4(*r, 0) for r in np.eye(3)]; v4(0, 0, 0, 0); f.append(struct.pack("<4i", m["w"], m["h"], 1, long)); f.append(bytes(15 * 16))      # no filter in front of the lens (14 entries, tests/check_filter.py fills them in), black not missed
    return b"".join(f)

def grain_layers(g, mono=False):
    """Grain strength per layer, then the colour share. Up to 1 it is real film as Kodak measured it. Beyond that red and green grow
    faster than blue, until all three are equally strong, and colour grows a little less than brightness; see film.h."""
    k = np.full(3, .55) if mono else np.array([1.10, 1.0, .16]); return np.r_[np.full(3, float(g)) if g <= 1 else 1 + (g - 1) * k, 1 - .25 * np.clip((g - 1) / 1.8, 0, 1)]

def scan_shift(s, stops):
    """a brighter or darker print equals a constant density offset. One stop = as much density as one more stop of light would give around middle grey,
    so the slider means the same for every film, and brighter light with a darker print cancel out"""
    h = np.log10(2) / 2; return stops * np.array([np.interp(h, s["logE"], s["D"][:, c]) - np.interp(-h, s["logE"], s["D"][:, c]) for c in range(3)])

def curve_table(s):
    """rows 0-2: dye with couplers held back (used for the inhibitor), rows 3-5: final dye, grain per pixel, skew"""
    from fit import ndtr
    up = np.sqrt(st.A48) / s["pix"]; T = np.zeros((2, st.NT, 4), np.float32); T[0, :, :3] = s["D"]
    dens = np.stack([s["before"][:, c] @ s["amps"][c] for c in range(3)], 1); T[1, :, :3] = dens
    sg = np.stack([np.interp(dens[:, c], s["D"][:, c], s["sigma48"][:, c]) for c in range(3)], 1) * up; R = np.zeros((3, st.NT, 4), np.float32); R[0], R[1] = T; R[2, :, :3] = sg; return R

def gain_table(m):
    if not m["gm"][0]: return np.ones((1, 1, 4), np.float32)
    return np.stack([np.array(g, np.float32).reshape(m["gm"][1], m["gm"][0]) for g in m["gain"]], -1)


def split_scatter(K):
    """best rank-2 split of each 9x9 blur into (across, down) one-dimensional pairs; returns weights [pair, distance, layer]"""
    U, V = np.zeros((2, 5, 3)), np.zeros((2, 5, 3))
    for c in range(3):
        u, z, v = np.linalg.svd(K[c]); a = [u[:, k] for k in (0, 1)]; b = [z[k] * v[k] for k in (0, 1)]; tot = sum(x.sum() * y.sum() for x, y in zip(a, b))
        for k in (0, 1): U[k, :, c] = a[k][4:]; V[k, :, c] = b[k][4:] / tot
    return U, V

SCANNER = 0.3            # optical blur of the scan, in pixels (gaussian sigma)
def cloud_weights(um, pix):
    """share of a dye cloud falling on its own pixel, each side neighbour and each corner; layers in columns"""
    a = np.exp(-.5 / ((um / pix) ** 2 + SCANNER ** 2)); c = 1 / (1 + 2 * a); return np.stack([c * c, c * c * a, c * c * a * a])
