"""Minimal writer for DNG files with known content, used only by tests: a mosaic, or full colour (raw with three values per pixel), plain or packed."""
import struct, numpy as np

def write_dng(path, raw, cfa, black, white, cm1, cm2, fm1, fm2, neutral, noise, model="Film test chart", iso=100, exposure=(1, 50), fnum=(17, 10), focal=(63, 10), tiles=None, gps=None):
    """raw: uint16 (H, W). cfa: 4 ints (0=R 1=G 2=B). Illuminant 1 = D65, 2 = Standard A."""
    H, W = raw.shape[:2]; full = raw.ndim == 3; S = 3 if full else 1      # tiles = (size, function that packs one tile as lossless JPEG)
    rat = lambda v, d=10000: [(int(round(x * d)), d) for x in np.ravel(v)]
    T = {1: "B", 2: "s", 3: "H", 4: "I", 5: "II", 10: "ii", 12: "d", 7: "B"}
    exif = [(33434, 5, [exposure]), (33437, 5, [fnum]), (34855, 3, [iso]), (36867, 2, "2026:12:29 01:00:00"), (37386, 5, [focal])]
    main = [(254, 4, [0]), (256, 4, [W]), (257, 4, [H]), (258, 3, [16] * S), (259, 3, [7 if tiles else 1]), (262, 3, [34892 if full else 32803]), (270, 2, "synthetic test chart"),
            (271, 2, "Test"), (272, 2, model), (273, 4, [0]), (274, 3, [1]), (277, 3, [S]), (278, 4, [H]), (279, 4, [H * W * 2 * S]), (284, 3, [1]),
            (305, 2, "film engine tests"), (306, 2, "2026:12:29 01:00:00"), (33421, 3, [2, 2]), (33422, 1, cfa), (34665, 4, [0]),
            (50706, 1, [1, 4, 0, 0]), (50707, 1, [1, 1, 0, 0]), (50708, 2, model), (50710, 1, [0, 1, 2]), (50711, 3, [1]), (50713, 3, [1, 1] if full else [2, 2]),
            (50714, 3, [black] * (3 if full else 4)), (50717, 4, [white]), (50718, 5, [(1, 1), (1, 1)]), (50719, 4, [0, 0]), (50720, 4, [W, H]),
            (50721, 10, rat(cm1)), (50722, 10, rat(cm2)), (50728, 5, rat(neutral, 1000000)), (50730, 10, [(0, 1)]), (50778, 3, [21]), (50779, 3, [17]),
            (50829, 4, [0, 0, H, W]), (50964, 10, rat(fm1)), (50965, 10, rat(fm2)), (51041, 12, noise)]
    if full: main = [m for m in main if m[0] not in (33421, 33422, 50710, 50711)]
    if tiles:
        t = tiles[0]; blobs = [tiles[1](np.pad(raw[y:y + t, x:x + t], ((0, max(0, y + t - H)), (0, max(0, x + t - W))) + ((0, 0),) * (raw.ndim - 2), "edge")) for y in range(0, H, t) for x in range(0, W, t)]
        main = [m for m in main if m[0] not in (273, 278, 279)] + [(322, 4, [t]), (323, 4, [t]), (324, 4, [0] * len(blobs)), (325, 4, [len(b) for b in blobs])]
    if gps: main.append((34853, 4, [0]))
    def pack(entries, base):
        ent, blob = b"", b""; off = base + 2 + 12 * len(entries) + 4; pos = {}
        for tag, ty, v in sorted(entries):
            if ty == 2: d = v.encode() + b"\0"; n = len(d)
            elif ty in (5, 10): d = b"".join(struct.pack("<" + T[ty], *x) for x in v); n = len(v)
            else: d = struct.pack("<%d%s" % (len(v), T[ty]), *v); n = len(v)
            head = struct.pack("<HHI", tag, ty, n); pos[tag] = base + 2 + len(ent) + 8
            if len(d) <= 4: ent += head + d.ljust(4, b"\0")
            else:
                if (off + len(blob)) % 8: blob += b"\0" * (8 - (off + len(blob)) % 8)
                ent += head + struct.pack("<I", off + len(blob)); blob += d
        return struct.pack("<H", len(entries)) + ent + struct.pack("<I", 0) + blob, pos
    a, pos = pack(main, 8); eo = (8 + len(a) + 7) // 8 * 8; b, _ = pack(exif, eo); c = b""; go = (eo + len(b) + 7) // 8 * 8
    if gps: dms = lambda v: [(int(abs(v)), 1), (int(abs(v) * 60 % 60), 1), (int(round(abs(v) * 3600 % 60 * 10000)), 10000)]; c, _ = pack([(0, 1, [2, 3, 0, 0]), (1, 2, "NS"[gps[0] < 0]), (2, 5, dms(gps[0])), (3, 2, "EW"[gps[1] < 0]), (4, 5, dms(gps[1])), (5, 1, [int(gps[2] < 0)]), (6, 5, [(int(round(abs(gps[2]) * 100)), 100)])], go)
    data = (go + len(c) + 63) // 64 * 64
    buf = bytearray(struct.pack("<2sHI", b"II", 42, 8) + a); buf += b"\0" * (eo - len(buf)) + b; buf += b"\0" * (go - len(buf)) + c; buf += b"\0" * (data - len(buf))
    struct.pack_into("<I", buf, pos[34665], eo)
    if gps: struct.pack_into("<I", buf, pos[34853], go)
    if tiles: at = struct.unpack_from("<I", buf, pos[324])[0] if len(blobs) > 1 else pos[324]; struct.pack_into("<%dI" % len(blobs), buf, at, *(data + np.cumsum([0] + [len(b) for b in blobs])[:-1]).tolist())
    else: struct.pack_into("<I", buf, pos[273], data)
    with open(path, "wb") as f: f.write(buf); f.write(b"".join(blobs) if tiles else raw.astype("<u2").tobytes())
