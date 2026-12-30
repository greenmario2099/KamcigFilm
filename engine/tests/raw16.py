"""Reads the sensor values of an uncompressed RAW file as Android writes it, and its most important facts."""
import struct, numpy as np
SIZE = {1: 1, 2: 1, 3: 2, 4: 4, 5: 8, 7: 1, 9: 4, 10: 8, 11: 4, 12: 8}; FORM = {1: "B", 3: "H", 4: "I", 9: "i", 11: "f", 12: "d"}
def load(p):
    b = open(p, "rb").read(); e = "<" if b[:2] == b"II" else ">"; T = {}; o = struct.unpack(e + "I", b[4:8])[0]
    def ifd(o):
        for k in range(struct.unpack(e + "H", b[o:o + 2])[0]):
            t, y, c = struct.unpack(e + "HHI", b[o + 2 + 12 * k:o + 10 + 12 * k]); z = SIZE.get(y, 1) * c; q = o + 10 + 12 * k if z <= 4 else struct.unpack(e + "I", b[o + 10 + 12 * k:o + 14 + 12 * k])[0]; r = b[q:q + z]
            T[t] = [n / (d or 1) for n, d in zip(*[iter(struct.unpack(e + ("I" if y == 5 else "i") * 2 * c, r))] * 2)] if y in (5, 10) else r if y in (2, 7) else list(struct.unpack(e + FORM[y] * c, r))
    ifd(o)
    if 34665 in T: ifd(T[34665][0])
    w, h = T[256][0], T[257][0]; a = np.frombuffer(b, "<u2" if e == "<" else ">u2", w * h, T[273][0]).reshape(h, w).astype(np.uint16)
    return a, dict(black=T[50714], white=T[50717][0], cfa=list(T[33422]), noise=T.get(51041), neutral=T.get(50728), iso=(T.get(34855) or T.get(50935) or [0])[0], time=(T.get(33434) or [0])[0])
