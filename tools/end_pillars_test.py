#!/usr/bin/env python3
"""End Veil's pillars of light (the mod's own: wide, soft, drifting), drawn on a software GL context and checked.

Requires moderngl + glcontext, numpy, EGL/OpenGL 3.3 and the Minecraft 26.4.1 client jar.
Run at the repo root: python tools/end_pillars_test.py /path/to/26.4.1.jar [--picture preview.png]

Draws the four side faces of the sky cube (the whole horizon) with the shader the game gets. Checked:
  - the sky closes when the 24,000 ticks start over: the picture just before the end equals the one at the start
    to within a few levels;
  - no step where the angle around the sky jumps from +180 to -180 degrees, at five times;
  - the pillars are on the move: the low part of the sky differs between the start and a quarter of the way.
With --picture, a preview is saved (needs Pillow): the horizon with the pack's pillars on top, then the mod's at
the start, after 2.5 minutes and after 5 minutes.
"""
import argparse
from pathlib import Path
import re
import struct
import zipfile

import moderngl
import numpy as np

NEW = Path("src/main/resources/")
INCLUDE = re.compile(r"^\s*#include\s+<([^:>]+):([^>]+)>\s*$", re.M)
SIZE = 256
# normal, right, up of the four side faces as seen from inside, going round to the right from +z
SIDES = (((0, 0, 1), (-1, 0, 0), (0, 1, 0)), ((-1, 0, 0), (0, 0, -1), (0, 1, 0)),
         ((0, 0, -1), (1, 0, 0), (0, 1, 0)), ((1, 0, 0), (0, 0, 1), (0, 1, 0)))


def expand(text, game):
    def include(match):
        namespace, name = match.groups()
        path = f"assets/{namespace}/shaders/include/{name}"
        content = game.read(path).decode("utf-8") if namespace == "minecraft" else (NEW / path).read_text(encoding="utf-8")
        return expand(content, game)
    return INCLUDE.sub(include, text)


def with_define(text, name):
    first, rest = text.split("\n", 1)
    return f"{first}\n#define {name}\n{rest}"


def mat4(rows):
    return struct.pack("16f", *(rows[row][column] for column in range(4) for row in range(4)))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("client_jar")
    parser.add_argument("--picture")
    args = parser.parse_args()
    ctx = moderngl.create_standalone_context(require=330, backend="egl")
    with zipfile.ZipFile(args.client_jar) as game:
        vertex = expand((NEW / "assets/vf_atmosphere/shaders/core/end_veil.vsh").read_text(), game)
        fragment = (NEW / "assets/vf_atmosphere/shaders/core/end_veil.fsh").read_text()
        mod = ctx.program(vertex_shader=vertex, fragment_shader=expand(fragment, game))
        pack = ctx.program(vertex_shader=vertex, fragment_shader=expand(with_define(fragment, "END_VEIL_PACK_PILLARS"), game))
    identity = mat4(((1, 0, 0, 0), (0, 1, 0, 0), (0, 0, 1, 0), (0, 0, 0, 1)))
    transforms = ctx.buffer(reserve=160)
    projection = ctx.buffer(identity)
    globals_ = ctx.buffer(reserve=48)
    for program in (mod, pack):
        for slot, uniform in enumerate(("DynamicTransforms", "Projection", "Globals")):
            program[uniform].binding = slot
    transforms.bind_to_uniform_block(0)
    projection.bind_to_uniform_block(1)
    globals_.bind_to_uniform_block(2)
    fbo = ctx.simple_framebuffer((SIZE, SIZE), components=4, dtype="f1")
    fbo.use()
    ctx.disable(moderngl.DEPTH_TEST | moderngl.BLEND | moderngl.CULL_FACE)
    index = ctx.buffer(struct.pack("6I", 0, 1, 2, 0, 2, 3))

    def horizon(program, phase):
        """The four side faces next to each other: 360 degrees, +z in the first quarter."""
        globals_.write(struct.pack("3if3ff2f2i", 0, 0, 0, 0, 0, 0, 0, phase, SIZE, SIZE, 0, 0))
        faces = []
        for normal, right, up in SIDES:
            rows = (tuple(x * .01 for x in right) + (0,), tuple(x * .01 for x in up) + (0,), (0, 0, 0, 0), (0, 0, 0, 1))
            transforms.write(mat4(rows) + identity + struct.pack("8f", 1, 1, 1, 1, 0, 0, 0, 0))
            corners = bytearray()
            for x, y in ((-1, -1), (1, -1), (1, 1), (-1, 1)):
                corners.extend(struct.pack("3f", *(100 * (n + r * x + u * y) for n, r, u in zip(normal, right, up))))
            buffer = ctx.buffer(bytes(corners))
            vao = ctx.vertex_array(program, [(buffer, "3f", "Position")], index)
            fbo.clear()
            vao.render()
            faces.append(np.frombuffer(fbo.read(components=3, alignment=1), dtype=np.uint8)
                         .reshape(SIZE, SIZE, 3)[::-1].astype(float))
            vao.release()
            buffer.release()
        return np.concatenate(faces, 1)

    start = horizon(mod, 0.0)
    assert start.max() > 40, "the sky came out blank"
    end = horizon(mod, 0.99999)
    loop = np.abs(end - start)
    assert loop.max() <= 6 and loop.mean() < 0.2, f"the sky does not close: up to {loop.max()} levels, {loop.mean():.2f} on average"
    # The angle jumps in the middle of the third face (looking towards -z).
    seam = 2 * SIZE + SIZE // 2
    worst = 0.0
    for phase in (0.0, 0.11, 0.25, 0.5, 0.83):
        picture = horizon(mod, phase)
        low = slice(SIZE // 4, SIZE // 2 + SIZE // 8)          # from 27 degrees above to 14 degrees below the horizon
        across = np.abs(picture[low, seam] - picture[low, seam - 1]).mean()
        beside = np.abs(picture[low, seam + 9] - picture[low, seam + 8]).mean()
        worst = max(worst, across - beside)
        assert across < beside + 1.0, f"a step at the seam at {phase}: {across:.2f} levels against {beside:.2f} beside it"
    quarter = horizon(mod, 0.25)
    moved = np.abs(quarter - start)[SIZE // 4:SIZE // 2].mean()
    assert moved > 1.0, f"the pillars hardly move: {moved:.2f} levels between the start and a quarter of the way"
    print(f"closes to within {loop.max():.0f} levels ({loop.mean():.3f} on average); "
          f"seam at most {worst:.2f} levels above its neighbours; moved {moved:.1f} levels after a quarter")
    if args.picture:
        from PIL import Image
        crop = slice(SIZE // 8, SIZE // 2 + SIZE // 8)
        rows = [horizon(pack, 0.0)[crop], start[crop], horizon(mod, 0.125)[crop], quarter[crop]]
        Image.fromarray(np.concatenate(rows, 0).astype(np.uint8)).save(args.picture)
        print("preview saved:", args.picture)
    print(f"{ctx.info['GL_RENDERER']}: 7 of 7 checks passed")


if __name__ == "__main__":
    main()
