#!/usr/bin/env python3
"""Compare the original animated resource-pack shader with native End Veil on a software GL context,
in both forms of the native shader: stars as tables in the shader, and stars read from a picture.

Requires moderngl + glcontext, EGL/OpenGL 3.3, the Minecraft 26.4.1 client jar, and the original Git commit.
Run at the repo root: python tools/compare_end_veil.py /path/to/26.4.1.jar
Tests six cube faces at four clock phases using the same inputs and RGBA8 render target.
The mod's pillars of light are its own (wide, soft, drifting); the comparison draws the native shader with the
define END_VEIL_PACK_PILLARS, which gives the pack's pillars, so it covers everything but the new pillars.
The star picture is built here from the table file, on its own, in the layout EndVeilStars documents.
"""
import argparse
from pathlib import Path
import re
import struct
import subprocess
import zipfile

import moderngl

BASE = "562dec24b25e455242173067175ba2f358a4cdae"
OLD = "src/main/resources/resourcepacks/end_veil/"
NEW = Path("src/main/resources/")
RESOLUTION = 128   # pixels along a cube face; --resolution sets another number
PHASES = (0.0, 0.125, 0.5, 0.99999)
# Tile entries before the first star, as the shader and EndVeilStars have it.
TILES = int(re.search(r"#define EV_TILES (\d+)", (NEW / "assets/vf_atmosphere/shaders/include/end_veil_sky.glsl").read_text()).group(1))
INCLUDE = re.compile(r"^\s*#include\s+<([^:>]+):([^>]+)>\s*$", re.M)


def old_file(path):
    return subprocess.check_output(["git", "show", f"{BASE}:{OLD}{path}"]).decode("utf-8")


def expand(text, game, old):
    def include(match):
        namespace, name = match.groups()
        path = f"assets/{namespace}/shaders/include/{name}"
        if namespace == "minecraft":
            content = game.read(path).decode("utf-8")
        elif old:
            content = old_file(path)
        else:
            content = (NEW / path).read_text(encoding="utf-8")
        return expand(content, game, old)

    return INCLUDE.sub(include, text)


def star_picture(ctx):
    """The two star tables as RGBA pixels: 128 in a row, tiles first, one 32-bit entry per pixel, low byte in red."""
    text = (NEW / "assets/vf_atmosphere/shaders/include/end_veil_tables.glsl").read_text(encoding="utf-8")
    entries = []
    for name, count in (("EV_TILE", TILES), ("EV_STARS", None)):
        body = re.search(r"const uvec4 %s\[\d+\] = uvec4\[\d+\]\((.*?);" % name, text, re.S).group(1)
        numbers = [int(n, 16) for n in re.findall(r"0x([0-9a-fA-F]+)u", body)]
        assert count is None or len(numbers) == count, (name, len(numbers))
        entries += numbers
    width = 128
    height = (len(entries) + width - 1) // width
    data = struct.pack("<%dI" % len(entries), *entries).ljust(width * height * 4, b"\0")
    texture = ctx.texture((width, height), 4, data)
    texture.filter = (moderngl.NEAREST, moderngl.NEAREST)
    return texture


def differences(a, b):
    """The channels that differ, as how much each differs. Two equal pictures are the usual case."""
    return [] if a == b else [abs(x - y) for x, y in zip(a, b) if x != y]


def with_define(text, name):
    """The game writes a pipeline's defines right after the #version line."""
    first, rest = text.split("\n", 1)
    assert first.startswith("#version")
    return f"{first}\n#define {name}\n{rest}"


def mat4(rows):
    # GLSL std140 matrices are column-major.
    return struct.pack("16f", *(rows[row][column] for column in range(4) for row in range(4)))


def add(a, b, c, u, v):
    return tuple(100 * (x + y * u + z * v) for x, y, z in zip(a, b, c))


def main():
    global RESOLUTION
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("client_jar")
    parser.add_argument("--resolution", type=int, default=RESOLUTION,
                        help="pixels along a cube face (default %(default)s); a face has 1024 places for stars")
    args = parser.parse_args()
    RESOLUTION = args.resolution
    ctx = moderngl.create_standalone_context(require=330, backend="egl")
    with zipfile.ZipFile(args.client_jar) as game:
        old = ctx.program(
            vertex_shader=expand(old_file("assets/minecraft/shaders/core/position_tex_color.vsh"), game, True),
            fragment_shader=expand(old_file("assets/minecraft/shaders/core/position_tex_color.fsh"), game, True))
        vertex = (NEW / "assets/vf_atmosphere/shaders/core/end_veil.vsh").read_text()
        fragment = (NEW / "assets/vf_atmosphere/shaders/core/end_veil.fsh").read_text()
        # The mod's pillars are its own since 26 December 2026; with this define the shader draws the pack's,
        # so that everything else of the sky can still be compared with the pack pixel by pixel.
        fragment = with_define(fragment, "END_VEIL_PACK_PILLARS")
        new = ctx.program(vertex_shader=expand(vertex, game, False), fragment_shader=expand(fragment, game, False))
        picture = ctx.program(
            vertex_shader=expand(with_define(vertex, "END_VEIL_STAR_TEXTURE"), game, False),
            fragment_shader=expand(with_define(fragment, "END_VEIL_STAR_TEXTURE"), game, False))
    identity = mat4(((1, 0, 0, 0), (0, 1, 0, 0), (0, 0, 1, 0), (0, 0, 0, 1)))
    transforms = ctx.buffer(reserve=160)
    proj = ctx.buffer(identity)
    globals_ = ctx.buffer(reserve=48)
    for program in (old, new, picture):
        for slot, uniform in enumerate(("DynamicTransforms", "Projection", "Globals")):
            program[uniform].binding = slot
    transforms.bind_to_uniform_block(0)
    proj.bind_to_uniform_block(1)
    globals_.bind_to_uniform_block(2)
    dummy = ctx.texture((1, 1), 4, bytes([255] * 4))
    dummy.use(0)
    old["Sampler0"].value = 0
    stars = star_picture(ctx)
    stars.use(1)
    picture["Sampler0"].value = 1
    fbo = ctx.simple_framebuffer((RESOLUTION, RESOLUTION), components=4, dtype="f1")
    fbo.use()
    ctx.disable(moderngl.DEPTH_TEST | moderngl.BLEND | moderngl.CULL_FACE)
    idx = ctx.buffer(struct.pack("6I", 0, 1, 2, 0, 2, 3))
    # A cube face as seen square-on. The direction interpolated by both vertex shaders is
    # Position * .01, so this covers the sphere face-by-face with the same derivatives.
    faces = [
        ((1, 0, 0), (0, 0, 1), (0, 1, 0)),
        ((-1, 0, 0), (0, 0, -1), (0, 1, 0)),
        ((0, 1, 0), (1, 0, 0), (0, 0, 1)),
        ((0, -1, 0), (1, 0, 0), (0, 0, -1)),
        ((0, 0, 1), (-1, 0, 0), (0, 1, 0)),
        ((0, 0, -1), (1, 0, 0), (0, 1, 0)),
    ]
    maximum = changed = total = 0
    picture_maximum = picture_changed = 0
    for normal, u, v in faces:
        rows = (tuple(x * .01 for x in u) + (0,), tuple(x * .01 for x in v) + (0,),
                (0, 0, 0, 0), (0, 0, 0, 1))
        # Non-white ColorModulator as an additional parity check for the original multiplication.
        transforms.write(mat4(rows) + identity + struct.pack("8f", .9, .8, .7, 1, 0, 0, 0, 0))
        data = bytearray()
        for x, y in ((-1, -1), (1, -1), (1, 1), (-1, 1)):
            data.extend(struct.pack("9f", *add(normal, u, v, x, y), (x + 1) * 8, (y + 1) * 8,
                                    40 / 255, 40 / 255, 40 / 255, 1.0))
        buf = ctx.buffer(bytes(data))
        old_vao = ctx.vertex_array(old, [(buf, "3f 2f 4f", "Position", "UV0", "Color")], idx)
        new_vao = ctx.vertex_array(new, [(buf, "3f 24x", "Position")], idx)
        picture_vao = ctx.vertex_array(picture, [(buf, "3f 24x", "Position")], idx)
        for phase in PHASES:
            globals_.write(struct.pack("3if3ff2f2i", 0, 0, 0, 0, 0, 0, 0, phase,
                                       RESOLUTION, RESOLUTION, 0, 0))
            fbo.clear()
            old_vao.render()
            a = fbo.read(components=4, alignment=1)
            fbo.clear()
            new_vao.render()
            b = fbo.read(components=4, alignment=1)
            if a == bytes(len(a)):
                raise AssertionError("Original shader rendered blank")
            deltas = differences(a, b)
            maximum = max(maximum, max(deltas, default=0))
            changed += len(deltas)
            total += len(a)
            fbo.clear()
            picture_vao.render()
            c = fbo.read(components=4, alignment=1)
            deltas = differences(a, c)
            picture_maximum = max(picture_maximum, max(deltas, default=0))
            picture_changed += len(deltas)
        old_vao.release()
        new_vao.release()
        picture_vao.release()
        buf.release()
    print(f"{ctx.info['GL_RENDERER']}: {len(faces) * len(PHASES)} comparisons")
    print(f"stars as tables:  {changed}/{total} channels differ, max delta {maximum}/255")
    print(f"stars as picture: {picture_changed}/{total} channels differ, max delta {picture_maximum}/255")
    assert maximum <= 1, "native sky does not match the original within one 8-bit channel level"
    assert picture_maximum == 0 and picture_changed == 0, "the star picture does not give the picture the tables give"


if __name__ == "__main__":
    main()
