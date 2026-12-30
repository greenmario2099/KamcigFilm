"""Tries changed recipes in the engine: writes film files under new names. change(id, new name, function on the list of numbers)"""
import struct, subprocess, os, numpy as np
E = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")); H, L = 32, 32
def offsets(b): n = struct.unpack("<8i", b[4:36]); at = 36 + 2 * 81 * 12 + n[0] * 356 + n[1] * 356 + n[2] * 356 + n[3] * (32 + 4096) + n[4] * (36 + 8 * 96) + n[5] * (32 + 12 + 512 + 1536 + 324 + 972 + 972); return at, n[6], 136 + 4 * 260
def change(jobs, to=None):
    """jobs: (built-in film, new id, function(numbers) -> None)"""
    b = open(E + "/assets/library.bin", "rb").read(); at, n, size = offsets(b); assert at + n * size == len(b), (at, n, size, len(b)); F = {b[at + i * size:][:24].split(b"\0")[0].decode(): b[at + i * size:at + (i + 1) * size] for i in range(n)}; o = []
    for old, new, f in jobs: v = np.frombuffer(F[old][136:], "<f4").copy(); f(v); o.append(new.encode().ljust(24, b"\0") + F[old][24:136] + v.tobytes())
    p = E + "/build/try.bin"; open(p, "wb").write(b[:28] + struct.pack("<i", len(o)) + b[32:at] + b"".join(o)); subprocess.run([E + "/build/makefilm.exe", p, to or E + "/assets/stocks"], check=True, stdout=subprocess.DEVNULL)
