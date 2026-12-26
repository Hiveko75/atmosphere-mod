#!/usr/bin/env python3
"""Rewrites End Veil's star tables for a smaller tile size, without changing a star.

The sky is six cube faces of 1024 x 1024 places. To find the stars near a pixel the shader looks up the tile the
pixel lies in; a tile lists every star in it and within 5 places of its edges, in the order the stars were made.
Smaller tiles list fewer stars, so the shader has fewer to go through for every pixel, and draws the same sky:
a star further than 5 places from a pixel adds nothing, and the ones within 5 keep their order.

Every new tile (with its 5 places of margin) lies inside one old tile (with its margin), so a new tile's list is
the old tile's list without the stars outside the new tile. That is what the generator of the tables
(VeilTables.java in the Atmosphere resource pack's repository) writes for the smaller size.

Run at the repo root: python3 tools/retile_end_veil.py 32
Then set the same size in end_veil_sky.glsl (EV_TILE_SIZE and the two numbers beside it) and in EndVeilStars.
"""
import re
import sys
from pathlib import Path

FILE = Path("src/main/resources/assets/vf_atmosphere/shaders/include/end_veil_tables.glsl")
PLACES, BORDER = 1024, 5
TABLE = r"const uvec4 %s\[\d+\] = uvec4\[\d+\]\(\n(.*?)\);\n"


def numbers(text, name):
    body = re.search(TABLE % name, text, re.S).group(1)
    return [int(n, 16) for n in re.findall(r"0x([0-9a-fA-F]{8})u", body)]


def emit(name, data):
    data = data + [0] * (-len(data) % 4)
    lines = ["const uvec4 %s[%d] = uvec4[%d](" % (name, len(data) // 4, len(data) // 4)]
    for i in range(0, len(data), 4):
        lines.append("    uvec4(" + ", ".join("0x%08xu" % n for n in data[i:i + 4]) + ")" + (");" if i + 4 == len(data) else ","))
    return "\n".join(lines) + "\n"


def main():
    size = int(sys.argv[1])
    text = FILE.read_text(encoding="utf-8")
    tiles, stars = numbers(text, "EV_TILE"), numbers(text, "EV_STARS")
    old_across = round((len(tiles) / 6) ** 0.5)
    assert 6 * old_across * old_across == len(tiles), "the tile table is not six square faces"
    old_size = PLACES // old_across
    assert old_size % size == 0 and PLACES % size == 0, f"{size} does not divide the present tile size {old_size}"
    across, step = PLACES // size, old_size // size
    ranges, listed = [], []
    for face in range(6):
        for j in range(across):
            for k in range(across):
                old = tiles[(face * old_across + j // step) * old_across + k // step]
                first, count = old & 0xffffff, old >> 24
                mine = [s for s in stars[first:first + count]
                        if ((s >> 10 & 1023) - BORDER) // size <= j <= ((s >> 10 & 1023) + BORDER) // size
                        and ((s & 1023) - BORDER) // size <= k <= ((s & 1023) + BORDER) // size]
                assert len(mine) <= 255 and len(listed) <= 0xffffff
                ranges.append(len(listed) | len(mine) << 24)
                listed += mine
    text = re.sub(TABLE % "EV_TILE", lambda m: emit("EV_TILE", ranges), text, flags=re.S)
    text = re.sub(TABLE % "EV_STARS", lambda m: emit("EV_STARS", listed), text, flags=re.S)
    FILE.write_text(text, encoding="utf-8")
    print(f"tiles of {old_size} -> {size} places: {len(tiles)} -> {len(ranges)} tiles, {len(stars)} -> {len(listed)} "
          f"star entries, {sum(t >> 24 for t in tiles) / len(tiles):.3f} -> {len(listed) / len(ranges):.3f} stars a tile, "
          f"most in one tile {max(t >> 24 for t in ranges)}, {4 * (len(ranges) + len(listed))} bytes")


if __name__ == "__main__":
    main()
