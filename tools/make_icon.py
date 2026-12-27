#!/usr/bin/env python3
"""Draw the mod icon: a rail of steps climbing to a marked goal."""
import pathlib, struct, zlib
N, S = 16, 8
bg, edge, mint, dim, gold = (18, 21, 26), (42, 48, 59), (127, 216, 180), (52, 84, 76), (232, 180, 90)
px = [[bg] * N for _ in range(N)]
for i in range(N):
    for a, b in ((0, i), (15, i), (i, 0), (i, 15)): px[a][b] = edge
for c, (x, h) in enumerate(((2, 3), (5, 5), (8, 7), (11, 9))):
    for y in range(h):
        for d in range(2): px[13 - y][x + d] = mint if c < 3 else dim
for y, x in ((3, 11), (3, 12), (2, 11), (2, 12), (4, 11)): px[y][x] = gold
rows = b"".join(b"\0" + b"".join(bytes(px[y // S][x // S]) for x in range(N * S)) for y in range(N * S))
chunk = lambda t, d: struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d))
out = pathlib.Path(__file__).resolve().parent.parent / "src/main/resources/assets/progressionmaster/icon.png"
out.write_bytes(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", N * S, N * S, 8, 2, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(rows, 9)) + chunk(b"IEND", b""))
