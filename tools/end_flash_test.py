#!/usr/bin/env python3
"""The End flash as light behind End Veil, drawn on a software GL context and checked.

Requires moderngl + glcontext, numpy, EGL/OpenGL 3.3 and the Minecraft 26.4.1 client jar.
Run at the repo root: python tools/end_flash_test.py /path/to/26.4.1.jar [--picture preview.png]

The shader gets the flash in ModelOffset: its direction, as long as the flash is strong (0 to 1). Checked for
three flashes (in the veil, at the horizon, in empty sky) on the cube face they lie on:
  - a zero vector gives the very picture without a flash;
  - a flash only adds light, and never drives a channel past white on more than a few pixels;
  - the most light is added near the flash, and at most 8 of 255 levels (under 2 on average) 70 degrees away from it;
  - half the strength adds about a quarter of the light, as the game's own flash picture does.
With --picture, a preview is saved (needs Pillow): per flash a row of no flash, half strength, full strength,
and the game's way (its flash picture added on top) for comparison.
"""
import argparse
import math
from pathlib import Path
import re
import struct
import zipfile

import moderngl
import numpy as np

NEW = Path("src/main/resources/")
INCLUDE = re.compile(r"^\s*#include\s+<([^:>]+):([^>]+)>\s*$", re.M)
SIZE = 256
FACE = ((0, 0, 1), (-1, 0, 0), (0, 1, 0))   # the +z face, seen from inside: normal, right, up
# The game's angles of a flash (degrees): xAngle -60 to 10, yAngle -180 to 180 (EndFlashState).
FLASHES = (("in the veil", -25.0, 0.0), ("at the horizon", -5.0, 20.0), ("in empty sky", -40.0, -25.0))


def expand(text, game):
    def include(match):
        namespace, name = match.groups()
        path = f"assets/{namespace}/shaders/include/{name}"
        content = game.read(path).decode("utf-8") if namespace == "minecraft" else (NEW / path).read_text(encoding="utf-8")
        return expand(content, game)
    return INCLUDE.sub(include, text)


def mat4(rows):
    return struct.pack("16f", *(rows[row][column] for column in range(4) for row in range(4)))


def direction(x_angle, y_angle):
    """EndVeilRenderer.flashDirection: the middle of the game's flash picture."""
    x, y = math.radians(x_angle), math.radians(y_angle)
    return np.array((-math.cos(x) * math.sin(y), -math.sin(x), math.cos(x) * math.cos(y)))


def rays():
    normal, right, up = (np.array(v, dtype=float) for v in FACE)
    ys, xs = np.mgrid[0:SIZE, 0:SIZE]
    px = (xs + .5) / SIZE * 2 - 1
    py = 1 - (ys + .5) / SIZE * 2
    ray = normal + right * px[..., None] + up * py[..., None]
    return ray / np.linalg.norm(ray, axis=-1, keepdims=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("client_jar")
    parser.add_argument("--picture")
    args = parser.parse_args()
    ctx = moderngl.create_standalone_context(require=330, backend="egl")
    with zipfile.ZipFile(args.client_jar) as game:
        program = ctx.program(
            vertex_shader=expand((NEW / "assets/vf_atmosphere/shaders/core/end_veil.vsh").read_text(), game),
            fragment_shader=expand((NEW / "assets/vf_atmosphere/shaders/core/end_veil.fsh").read_text(), game))
        flash_picture = None
        if args.picture:
            from PIL import Image
            flash_picture = np.asarray(Image.open(game.open(
                "assets/minecraft/textures/environment/celestial/end_flash.png")).convert("RGB")).astype(float)
    identity = mat4(((1, 0, 0, 0), (0, 1, 0, 0), (0, 0, 1, 0), (0, 0, 0, 1)))
    transforms = ctx.buffer(reserve=160)
    projection = ctx.buffer(identity)
    globals_ = ctx.buffer(reserve=48)
    for slot, uniform in enumerate(("DynamicTransforms", "Projection", "Globals")):
        program[uniform].binding = slot
    transforms.bind_to_uniform_block(0)
    projection.bind_to_uniform_block(1)
    globals_.bind_to_uniform_block(2)
    globals_.write(struct.pack("3if3ff2f2i", 0, 0, 0, 0, 0, 0, 0, 0.125, SIZE, SIZE, 0, 0))
    fbo = ctx.simple_framebuffer((SIZE, SIZE), components=4, dtype="f1")
    fbo.use()
    ctx.disable(moderngl.DEPTH_TEST | moderngl.BLEND | moderngl.CULL_FACE)
    normal, right, up = FACE
    corners = bytearray()
    for x, y in ((-1, -1), (1, -1), (1, 1), (-1, 1)):
        corners.extend(struct.pack("3f", *(100 * (n + r * x + u * y) for n, r, u in zip(normal, right, up))))
    vao = ctx.vertex_array(program, [(ctx.buffer(bytes(corners)), "3f", "Position")],
                           ctx.buffer(struct.pack("6I", 0, 1, 2, 0, 2, 3)))
    rows = (tuple(x * .01 for x in right) + (0,), tuple(x * .01 for x in up) + (0,), (0, 0, 0, 0), (0, 0, 0, 1))

    def draw(flash):
        # mat4 ModelViewMat, mat4 TextureMat, vec4 ColorModulator, vec3 ModelOffset
        transforms.write(mat4(rows) + identity + struct.pack("8f", 1, 1, 1, 1, *flash, 0))
        fbo.clear()
        vao.render()
        return np.frombuffer(fbo.read(components=3, alignment=1), dtype=np.uint8).reshape(SIZE, SIZE, 3)[::-1].astype(float)

    ray = rays()
    plain = draw((0, 0, 0))
    assert plain.max() > 40, "the sky came out blank"
    assert np.array_equal(plain, draw((0.0, 0.0, 0.0)))
    checks = 0
    preview = []
    for name, x_angle, y_angle in FLASHES:
        towards = direction(x_angle, y_angle)
        angle = np.degrees(np.arccos(np.clip(ray @ towards, -1, 1)))
        assert angle.min() < 2, f"{name}: the flash is not on the face drawn"
        full = draw(tuple(towards))
        half = draw(tuple(0.5 * towards))
        added = full - plain
        assert added.min() >= 0, f"{name}: a flash took light away ({added.min()})"
        assert (half - plain).min() >= 0 and (full - half).min() >= 0, f"{name}: more flash, less light"
        white = (full >= 255).any(-1).mean()
        assert white < 0.01, f"{name}: {white:.1%} of the pixels reach white"
        brightest = np.unravel_index(added.sum(-1).argmax(), added.shape[:2])
        assert angle[brightest] < 30, f"{name}: the most light is {angle[brightest]:.0f} degrees from the flash"
        near = added[angle < 10].mean()
        far = added[angle > 70]
        assert near > 15, f"{name}: only {near:.1f} levels near the flash"
        assert far.size == 0 or (far.max() <= 8 and far.mean() < 2), f"{name}: up to {far.max()} levels 70 degrees away"
        # Half the strength is a quarter of the light, where the holding back near white plays no part.
        low = (added.max(-1) > 4) & (added.max(-1) < 24)
        share = (half - plain)[low].sum() / added[low].sum()
        assert 0.2 < share < 0.32, f"{name}: half strength gives {share:.2f} of the light"
        checks += 7
        print(f"{name}: up to {added.max():.0f} levels added, {near:.0f} on average within 10 degrees, "
              f"{white:.2%} at white, half strength {share:.2f} of the light")
        if args.picture:
            # The game's picture: a square reaching 60 to each side at a distance of 100, added times strength squared.
            a = np.cross((0, 1, 0), towards)
            a /= np.linalg.norm(a)
            b = np.cross(towards, a)
            c = ray @ towards
            s = np.where(c > 1e-6, (ray @ a) / np.maximum(c, 1e-6) / 0.6, 9)
            t = np.where(c > 1e-6, (ray @ b) / np.maximum(c, 1e-6) / 0.6, 9)
            inside = (abs(s) < 1) & (abs(t) < 1)
            ix = np.clip(((s + 1) / 2 * 64).astype(int), 0, 63)
            iy = np.clip(((1 - (t + 1) / 2) * 64).astype(int), 0, 63)
            game_way = np.clip(plain + flash_picture[iy, ix] * inside[..., None], 0, 255)
            preview.append(np.concatenate((plain, half, full, game_way), 1))
    if args.picture:
        from PIL import Image
        Image.fromarray(np.concatenate(preview, 0).astype(np.uint8)).save(args.picture)
        print("preview saved:", args.picture)
    print(f"{ctx.info['GL_RENDERER']}: {checks + 2} of {checks + 2} checks passed")


if __name__ == "__main__":
    main()
