#!/usr/bin/env python3
"""Generate a valid pixel-art RGBA atlas for Frieren's Blockbench staff model."""
import math
import pathlib
import struct
import zlib

SIZE = 256
pixels = bytearray(SIZE * SIZE * 4)

def put(x, y, color):
    if 0 <= x < SIZE and 0 <= y < SIZE:
        i = (y * SIZE + x) * 4
        pixels[i:i+4] = bytes((*color, 255))

def band(y, ranges, color):
    for x in range(SIZE):
        if any(a <= x < b for a, b in ranges):
            put(x, y, color)

# Rich dark-crimson lacquer with subtle pixel-grain.
for y in range(SIZE):
    for x in range(SIZE):
        grain = ((x * 13 + y * 7 + (x // 5) * 11) % 17)
        base = (66 + grain, 7 + grain // 3, 19 + grain // 2)
        if x % 32 in (0, 1):
            base = (max(0, base[0] - 18), max(0, base[1] - 2), max(0, base[2] - 4))
        if x % 32 in (2, 3):
            base = (min(255, base[0] + 20), min(255, base[1] + 2), min(255, base[2] + 4))
        put(x, y, base)

# Gold ferrules and engraved trim bands.
for y in range(SIZE):
    if 12 <= y <= 16 or 44 <= y <= 48 or 92 <= y <= 96 or 156 <= y <= 160 or 224 <= y <= 228:
        band(y, [(0, SIZE)], (115, 67, 24))
    if 17 <= y <= 19 or 49 <= y <= 51 or 97 <= y <= 99 or 161 <= y <= 163 or 229 <= y <= 231:
        band(y, [(0, SIZE)], (245, 197, 91))
    if 20 <= y <= 21 or 52 <= y <= 53 or 100 <= y <= 101 or 164 <= y <= 165 or 232 <= y <= 233:
        band(y, [(0, SIZE)], (255, 226, 150))

# Fine inlaid gold filigree and alternating ruby facets.
for y in range(SIZE):
    for x in range(SIZE):
        if (x + 2 * y) % 29 in (0, 1) and 58 < y < 218:
            put(x, y, (171, 105, 39))
        if 8 < x < 72 and 8 < y < 72:
            dx, dy = x - 40, y - 40
            if dx * dx + dy * dy < 25 * 25:
                shade = max(0, min(40, (dx - dy) // 2))
                put(x, y, (185 + shade, 15 + shade // 3, 40 + shade // 2))
        if 176 < x < 248 and 8 < y < 72:
            dx, dy = x - 212, y - 40
            d = math.sqrt(dx * dx + dy * dy)
            if 20 < d < 31 and not (dx > 6 and abs(dy) < 16):
                put(x, y, (235, 218, 173) if (x + y) % 4 else (255, 246, 218))

# Small bright accents make the atlas read as magical metal in motion.
for y in range(0, SIZE, 16):
    for x in range(0, SIZE, 16):
        put(x, y, (255, 218, 130))
        put(x + 1, y, (151, 83, 31))

def chunk(kind, data):
    return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xffffffff)

raw = bytearray()
for y in range(SIZE):
    raw.append(0)
    start = y * SIZE * 4
    raw.extend(pixels[start:start + SIZE * 4])

png = b"\x89PNG\r\n\x1a\n"
png += chunk(b"IHDR", struct.pack(">IIBBBBB", SIZE, SIZE, 8, 6, 0, 0, 0))
png += chunk(b"IDAT", zlib.compress(bytes(raw), 9))
png += chunk(b"IEND", b"")
target = pathlib.Path("src/main/resources/assets/frieren/textures/item/red_crescent_magic_staff.png")
target.parent.mkdir(parents=True, exist_ok=True)
target.write_bytes(png)
print(f"Generated {target} ({len(png)} bytes, RGBA)")
