"""Proves the lossless-JPEG reader with files whose every sample is known: all 7 predictors, 1 and 2 components, 10 to 16 bits,
short and maximum-length (16 bit) codes, 1 to 8 threads."""
import sys, os, struct, subprocess, json, numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); import gpu
def encode(a, nc, prec, pred, lens):
    """a: (h, w*nc) samples -> lossless JPEG stream using a prefix code with the given code length per category"""
    h, wn = a.shape; w = wn // nc; order = sorted(range(17), key=lambda s: (lens[s], s)); code, c, prev = {}, 0, lens[order[0]]
    for s in order: c <<= lens[s] - prev; prev = lens[s]; code[s] = (c, lens[s]); c += 1
    x = a.astype(np.int64).reshape(h, w, nc); A = np.zeros_like(x); A[:, 1:] = x[:, :-1]; B = np.zeros_like(x); B[1:] = x[:-1]; C = np.zeros_like(x); C[1:, 1:] = x[:-1, :-1]
    p = {1: A, 2: B, 3: C, 4: A + B - C, 5: A + ((B - C) >> 1), 6: B + ((A - C) >> 1), 7: (A + B) >> 1}[pred].copy(); p[0, 1:] = A[0, 1:]; p[0, 0] = 1 << (prec - 1); p[1:, 0] = B[1:, 0]
    d = ((x - p + 32768) % 65536 - 32768).ravel(); d = np.where(d == -32768, 32768, d); out = []
    for v in d.tolist():
        s = abs(v).bit_length(); cc, l = code[s]; out.append(format(cc, f"0{l}b"))
        if 0 < s < 16: out.append(format(v if v > 0 else v + (1 << s) - 1, f"0{s}b"))
    b = "".join(out); b += "1" * (-len(b) % 8); raw = int(b, 2).to_bytes(len(b) // 8, "big").replace(b"\xff", b"\xff\0"); bits = [sum(1 for s in range(17) if lens[s] == l) for l in range(1, 17)]; dht = bytes([0]) + bytes(bits) + bytes(order); seg = lambda m, q: struct.pack(">HH", m, len(q) + 2) + q
    return b"\xff\xd8" + seg(0xffc4, dht) + seg(0xffc3, struct.pack(">BHHB", prec, h, w, nc) + b"".join(bytes([i, 0x11, 0]) for i in range(nc))) + seg(0xffda, bytes([nc]) + b"".join(bytes([i, 0]) for i in range(nc)) + bytes([pred, 0, 0])) + raw + b"\xff\xd9"
def dng(a, tile, enc):
    H, W = a.shape; t = [enc(a[y:y + tile, x:x + tile]) for y in range(0, H, tile) for x in range(0, W, tile)]; n = len(t); E = [(254, 4, [0]), (256, 4, [W]), (257, 4, [H]), (258, 3, [16]), (259, 3, [7]), (262, 3, [32803]), (274, 3, [1]), (277, 3, [1]), (322, 4, [tile]), (323, 4, [tile]), (324, 4, [0] * n), (325, 4, [len(q) for q in t]), (33421, 3, [2, 2]), (33422, 1, [0, 1, 1, 2]), (50706, 1, [1, 4, 0, 0]), (50717, 4, [65535]), (50721, 10, [1, 1, 0, 1, 0, 1, 0, 1, 1, 1, 0, 1, 0, 1, 0, 1, 1, 1])]
    base = 8; data = base + 2 + 12 * len(E) + 4; blob = b""; pos = {}; ent = b""
    for tag, ty, v in E:
        q = struct.pack("<%d%s" % (len(v), {1: "B", 3: "H", 4: "I", 10: "i"}[ty]), *v); cnt = len(v) // 2 if ty == 10 else len(v); ent += struct.pack("<HHI", tag, ty, cnt)
        if len(q) <= 4: pos[tag] = None; ent += q.ljust(4, b"\0")
        else: pos[tag] = data + len(blob); ent += struct.pack("<I", pos[tag]); blob += q
    start = data + len(blob); off = np.cumsum([start] + [len(q) for q in t])[:-1]; blob = bytearray(blob); struct.pack_into("<%dI" % n, blob, pos[324] - data, *off); return struct.pack("<2sHI", b"II", 42, base) + struct.pack("<H", len(E)) + ent + b"\0\0\0\0" + bytes(blob) + b"".join(t)
if __name__ == "__main__":
    rng = np.random.default_rng(5); short = [4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 5, 6, 7, 8]; long_ = [16, 16, 15, 14, 13, 12, 11, 10, 9, 8, 7, 6, 5, 4, 3, 2, 2]; n = bad = 0; env = dict(os.environ, PATH=r"C:\cygwin\bin;" + os.environ["PATH"])
    assert abs(sum(2.0 ** -l for l in short)) < 1 and sum(2.0 ** -l for l in long_) <= 1.0001
    long_[15] = 3; long_[16] = 3
    for prec in (10, 14, 16):
        base = np.clip((np.linspace(.1, .8, 128)[None] * np.linspace(.3, 1, 128)[:, None] + rng.normal(0, .01, (128, 128))) * (2 ** prec - 1), 0, 2 ** prec - 1).astype(np.uint16); base[::17, ::13] = 0; base[::19, ::11] = 2 ** prec - 1
        for pred in range(1, 8):
            for nc in (1, 2):
                for lens in (short, long_):
                    p = os.path.join(gpu.W, "lj.dng"); open(p, "wb").write(dng(base, 64, lambda q: encode(q, nc, prec, pred, lens))); r = subprocess.run([os.path.join(gpu.R, "build", "dngdump.exe"), "run/lj.dng", "run/lj.u16", str(1 + n % 8)], cwd=os.path.join(gpu.R, "build"), env=env, capture_output=True, text=True); n += 1
                    if r.returncode or not np.array_equal(np.fromfile(os.path.join(gpu.W, "lj.u16"), np.uint16).reshape(128, 128), base): bad += 1; print("WRONG", prec, pred, nc, "long codes" if lens is long_ else "short codes", r.stderr.strip())
    print(f"[lossless RAW decoder] {n} files, every sample checked: {n - bad} exact, {bad} wrong")
