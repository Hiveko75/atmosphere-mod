"""Draws the dust and the haze both ways with a software OpenGL renderer and compares the two pictures.

The two ways: a tick's data in uniform blocks of 256 entries, one draw call a block (written on every frame), and
the same data in one buffer of texels that stays on the graphics card, one draw call for all of it. They have to
give the same picture, bit for bit.

Run from the repository's folder:
    PYOPENGL_PLATFORM=egl python3 tools/resident_buffer_test.py <path to the Minecraft 26.4.1 client jar>
Needs moderngl, PyOpenGL and numpy and an EGL software renderer (llvmpipe). The game's shader includes are read
from the jar; the sizes are read from the mod's Java source.
"""
import math, random, re, struct, sys, zipfile
import moderngl, numpy as np
from OpenGL import GL

W = H = 512
BLOCK = 16384
jar = zipfile.ZipFile(sys.argv[1])
JAVA = 'src/main/java/vf/atmosphere/'


def constant(file, name):
    return int(re.search(r'\b' + name + r' = (\d+)', open(JAVA + file).read()).group(1))


OPEN_LIMIT, SHELTERED_LIMIT = constant('AirDust.java', 'OPEN_LIMIT'), constant('AirDust.java', 'SHELTERED_LIMIT')
HAZE_LIMIT = sum(constant('Haze.java', n) for n in ('DEEP_LIMIT', 'HAZE_LIMIT', 'MIST_LIMIT'))
SHELTERED_BASE = OPEN_LIMIT * 4
HEIGHTS_BASE = SHELTERED_BASE + SHELTERED_LIMIT * 4
DUST_TEXELS = HEIGHTS_BASE + 1024
DEFINE = re.search(r'RESIDENT_DEFINE = "(\w+)"', open(JAVA + 'DustRenderer.java').read()).group(1)

ctx = moderngl.create_standalone_context(backend='egl')


def source(name, ext, resident):
    def include(text):
        return re.sub(r'#include <([^:>]+):([^>]+)>',
                      lambda m: include(jar.read(f'assets/{m.group(1)}/shaders/include/{m.group(2)}').decode()), text)
    text = include(open(f'src/main/resources/assets/vf_atmosphere/shaders/core/{name}.{ext}').read())
    text = text.replace('gl_InstanceIndex', 'gl_InstanceID').replace('gl_VertexIndex', 'gl_VertexID')
    # The game puts a pipeline's defines right after the #version line.
    return re.sub(r'(#version[^\n]*\n)', r'\1#define ' + DEFINE + '\n', text, count=1) if resident else text


def program(name, resident):
    return ctx.program(vertex_shader=source(name, 'vsh', resident), fragment_shader=source(name, 'fsh', resident))


def perspective(fov, near, far):
    f = 1 / math.tan(fov / 2)
    m = np.zeros((4, 4), 'f4')
    m[0, 0] = f; m[1, 1] = f; m[2, 2] = (far + near) / (near - far); m[2, 3] = 2 * far * near / (near - far); m[3, 2] = -1
    return m


P = perspective(math.radians(70), 0.05, 400)
light = np.zeros((16, 16, 4), 'f4')
for sky in range(16):
    for block in range(16):
        light[sky, block] = (0.2 + 0.8 * block / 15, 0.2 + 0.8 * sky / 15, 1, 1)
lightmap = ctx.texture((16, 16), 4, light.tobytes(), dtype='f4')
lightmap.filter = (moderngl.LINEAR, moderngl.LINEAR); lightmap.repeat_x = lightmap.repeat_y = False
puff_picture = np.ones((8, 8, 4), 'f4')
for y in range(8):
    for x in range(8):
        puff_picture[y, x, 3] = 0.3 + 0.1 * ((x + y) % 5)
picture = ctx.texture((8, 8), 4, puff_picture.tobytes(), dtype='f4')
fog = struct.pack('4f', 0.6, 0.5, 0.4, 1) + struct.pack('6f', 20, 60, 30, 70, 0, 0) + b'\0' * 8
target = ctx.framebuffer([ctx.texture((W, H), 4, dtype='f4')])
texel_texture = GL.glGenTextures(1)


def bind_blocks(prog, blocks):
    """blocks: name -> bytes. Each gets its own binding point."""
    kept = []
    for point, (name, data) in enumerate(blocks.items()):
        buffer = ctx.buffer(data)
        prog[name].binding = point
        buffer.bind_to_uniform_block(point)
        kept.append(buffer)
    return kept


def bind_texels(prog, name, data, unit=5):
    buffer = ctx.buffer(data)
    GL.glActiveTexture(GL.GL_TEXTURE0 + unit)
    GL.glBindTexture(GL.GL_TEXTURE_BUFFER, texel_texture)
    GL.glTexBuffer(GL.GL_TEXTURE_BUFFER, GL.GL_RGBA32UI, buffer.glo)
    GL.glUseProgram(prog.glo)
    GL.glUniform1i(GL.glGetUniformLocation(prog.glo, name), unit)
    return buffer


def start(prog, blend, samplers):
    for unit, (name, texture) in enumerate(samplers.items()):
        texture.use(unit)
        prog[name].value = unit
    target.use()
    target.clear(0.1, 0.2, 0.3, 1.0)
    ctx.disable(moderngl.DEPTH_TEST | moderngl.CULL_FACE)
    ctx.enable(moderngl.BLEND)
    ctx.blend_func = blend


def picture_drawn():
    return np.frombuffer(target.read(components=4, dtype='f4'), 'f4').reshape(H, W, 4).copy()


def instances(prog, count):
    ctx.vertex_array(prog, []).render(moderngl.TRIANGLE_STRIP, vertices=4, instances=count)


# --- the dust -------------------------------------------------------------------------------------------------------
TRANSLUCENT = (moderngl.SRC_ALPHA, moderngl.ONE_MINUS_SRC_ALPHA, moderngl.ONE, moderngl.ONE_MINUS_SRC_ALPHA)
LIGHTNING = (moderngl.SRC_ALPHA, moderngl.ONE)
ORIGIN = (3, 70, -5)          # the packet's block
OFFSET = (0.3, -1.2, 0.4)     # the packet's block minus the camera
HEIGHT_BASE = 60


def dust_view(box, per_spawn, hide, grain_base, partial):
    data = P.T.tobytes() + np.eye(4, dtype='f4').tobytes() + struct.pack('4f', *OFFSET, partial)
    data += struct.pack('4f', *box, 0) + struct.pack('4i', *ORIGIN, HEIGHTS_BASE) + struct.pack('4i', HEIGHT_BASE, hide, per_spawn, grain_base)
    assert len(data) == 192
    return data


def spawns(rng, count):
    out = []
    for _ in range(count):
        place = (rng.uniform(-14, 14), rng.uniform(-6, 8), rng.uniform(-30, -3))
        life = rng.uniform(40, 120)
        out.append(struct.pack('16f', *place, rng.uniform(0, life * 1.05), rng.uniform(-.1, .1), rng.uniform(-.02, .02),
                               rng.uniform(-.1, .1), life, rng.random(), rng.random(), rng.random(), rng.uniform(0, 100),
                               0, rng.randrange(16) * 16, rng.randrange(16) * 16, 0))
    return out


def dust(open_spawns, sheltered_spawns, heights, partial, resident, hide=1):
    kinds = (((3, 1.5, 3), 4, hide, 0, open_spawns), ((1, 0.5, 1), 3, 0, SHELTERED_BASE, sheltered_spawns))
    prog = program('dust', resident)
    start(prog, TRANSLUCENT, {'Sampler2': lightmap})
    if resident:
        data = bytearray(DUST_TEXELS * 16)
        data[0:len(open_spawns) * 64] = b''.join(open_spawns)
        data[SHELTERED_BASE * 16:SHELTERED_BASE * 16 + len(sheltered_spawns) * 64] = b''.join(sheltered_spawns)
        data[HEIGHTS_BASE * 16:] = heights
        kept = bind_texels(prog, 'DustData', bytes(data))
        for box, per_spawn, hides, base, records in kinds:
            if records:
                kept = [kept] + bind_blocks(prog, {'DustView': dust_view(box, per_spawn, hides, base, partial), 'Fog': fog})
                instances(prog, len(records) * per_spawn)
    else:
        for box, per_spawn, hides, base, records in kinds:
            for first in range(0, len(records), 256):
                part = records[first:first + 256]
                grains = b''.join(part)
                kept = bind_blocks(prog, {'DustView': dust_view(box, per_spawn, hides, 0, partial), 'Fog': fog,
                                          'DustGrains': grains + b'\0' * (BLOCK - len(grains)), 'DustHeights': heights})
                instances(prog, len(part) * per_spawn)
    return picture_drawn()


# --- the haze -------------------------------------------------------------------------------------------------------
def haze_view(partial):
    data = P.T.tobytes() + np.eye(4, dtype='f4').tobytes() + struct.pack('4f', *OFFSET, partial)
    assert len(data) == 144
    return data


def puffs(rng, count):
    out = []
    for _ in range(count):
        place = (rng.uniform(-30, 30), rng.uniform(-6, 8), rng.uniform(-60, -4))
        out.append(struct.pack('16f', *place, rng.uniform(0, 125), rng.uniform(-.01, .01), rng.uniform(-.01, .01),
                               rng.uniform(-.01, .01), rng.uniform(2, 5), rng.random(), rng.random(), rng.random(),
                               rng.randrange(11), rng.randrange(16) * 16, rng.randrange(16) * 16, rng.choice((1.0, 0.4)), 120))
    return out


def haze(records, partial, resident):
    prog = program('haze', resident)
    start(prog, LIGHTNING, {'Sampler0': picture, 'Sampler2': lightmap})
    if resident:
        data = bytearray(HAZE_LIMIT * 64)
        data[0:len(records) * 64] = b''.join(records)
        kept = [bind_texels(prog, 'HazeData', bytes(data))] + bind_blocks(prog, {'HazeView': haze_view(partial), 'Fog': fog})
        instances(prog, len(records))
    else:
        for first in range(0, len(records), 256):
            part = b''.join(records[first:first + 256])
            kept = bind_blocks(prog, {'HazeView': haze_view(partial), 'Fog': fog, 'HazePuffs': part + b'\0' * (BLOCK - len(part))})
            instances(prog, len(part) // 64)
    return picture_drawn()


# --- the comparisons ------------------------------------------------------------------------------------------------
ok = True
checks = 0


def check(name, passed, info=''):
    global ok, checks
    ok &= bool(passed)
    checks += 1
    print(('pass ' if passed else 'FAIL ') + name, info)


def changed(image):
    return int((np.abs(image[..., :3] - np.array([0.1, 0.2, 0.3], 'f4')).max(axis=2) > 1e-6).sum())


rng = random.Random(26041)
low_roofs = struct.pack('4096I', *[rng.choice((0, 0x0c0c0c0c, 0x10100808, 0xffffffff)) for _ in range(4096)])
open_air = b'\0' * BLOCK
for name, n_open, n_sheltered, heights, partial in (
        ('a few spawns, one block each', 40, 25, open_air, 0.0),
        ('three and two blocks, roofs in the height map', 700, 300, low_roofs, 0.3),
        ('exactly full blocks', 512, 256, low_roofs, 0.75),
        ('only open spawns', 300, 0, low_roofs, 0.5),
        ('only sheltered spawns', 0, 300, open_air, 0.5),
        ('the most a packet can hold', OPEN_LIMIT, SHELTERED_LIMIT, low_roofs, 0.9)):
    o, s = spawns(rng, n_open), spawns(rng, n_sheltered)
    per_frame, kept_on_card = dust(o, s, heights, partial, False), dust(o, s, heights, partial, True)
    check(f'dust, {name}: same picture', np.array_equal(per_frame, kept_on_card) and changed(per_frame) > 30,
          f'{changed(per_frame)} pixels drawn, largest difference {float(np.abs(per_frame - kept_on_card).max())}')
o, s = spawns(rng, 700), spawns(rng, 0)
roofed, unroofed = dust(o, s, low_roofs, 0.3, True), dust(o, s, open_air, 0.3, True)
check('dust: the height map in the buffer hides grains under roofs', changed(roofed) < changed(unroofed),
      f'{changed(roofed)} pixels with roofs, {changed(unroofed)} without')
check('dust: without hiding, roofs change nothing', np.array_equal(dust(o, s, low_roofs, 0.3, True, hide=0), unroofed))

for name, count, partial in (('a few puffs', 30, 0.0), ('three blocks', 600, 0.4), ('exactly two full blocks', 512, 0.8),
                             ('the most a packet can hold', HAZE_LIMIT, 0.2)):
    records = puffs(rng, count)
    per_frame, kept_on_card = haze(records, partial, False), haze(records, partial, True)
    check(f'haze, {name}: same picture', np.array_equal(per_frame, kept_on_card) and changed(per_frame) > 30,
          f'{changed(per_frame)} pixels drawn, largest difference {float(np.abs(per_frame - kept_on_card).max())}')

print(('ALL PASS' if ok else 'SOME FAILED'), checks, 'checks')
sys.exit(0 if ok else 1)
