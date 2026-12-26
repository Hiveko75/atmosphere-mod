# Atmosphere test notes

## Rewrite of 25 December 2026

The sandstorm was rewritten to follow the reference pack's storm (see [README.md](README.md)). **It has not run in the game.** What was checked without the game, on Linux with JDK 25:

| Check | Result |
| --- | --- |
| Compiles against the Minecraft 26.4.1 client and Fabric API 0.169.5+26.4.1 (`javac --release 25`) | no errors |
| `TestDust` with assertions | passes: wind speed within the gust range and always towards the west; the same wind for the same game time; spawn records relative to a near block, exact far from the world's centre; the oldest spawn replaced when full; height packing; a storm grain flies for its 90 ticks at up to 0.9 opacity with 85 % of the wind's speed, and after a wall it only gets fainter, slides down 1 to 5 blocks and is gone within 30 ticks Since 25 Dec, 22:45: a ground grain hops 0.088, 0.254, 0.516, 0.983 and 1.405 blocks high for the start speeds 0.033 to 0.176 (the figures worked out from the pack's rules on 14 Dec); after landing it stays on the ground and drifts on with the wind at about a third of its target speed for the rest of its life; a wall after landing ends it within 8 ticks. The floor and the wall are imitated. |
| `TestHaze` with assertions (25 Dec, evening) | passes: the chance of a puff per looked-at block for every biome, worked out by hand from the pack's emitter lines (at the player, 32 blocks away, at the cap, in fast flight, above the Nether's roof); a puff is kept for 120 ticks, written relative to the packet's block, and the oldest gives way when the list is full. With `--shaders`: the haze and the dust pipeline are accepted by the game's shader compiler, for both depth conventions |
| The haze shader drawn in software OpenGL (llvmpipe) and compared with hand-computed values, `tools/haze_shader_test.py` | 110 of 110: the strength for all eleven biome numbers at three places and three ages; place and size with the roll; mist 0.4 as high; nothing closer than 3 blocks, beyond a biome's height or far limit, or after its life; speed, the packet's origin and the part of a tick; colour times light; fog; three puffs in one call |
| `TestSky` with assertions (25 Dec, late evening) | passes: 1,500 values of 81 of the pack's sky, fog and cloud formulas, worked out by the mod's code from the table, equal the values `tools/make_sky_table.py` got straight from the pack's text with Python's arithmetic (to 1e-9); the table has 68 biomes, all seven values for an Overworld biome and three for a Nether biome; plains at noon and at midnight by hand; which table the settings pick |
| `TestClouds` with assertions (25 Dec, late evening) | passes: the four cloud pipelines have the state and bind groups of the game's own cloud pipelines, plus the block of values for the light; with `--shaders` all four are accepted by the game's shader compiler, for both depth conventions |
| Read from the game by running its classes | the seven sky and fog values depend on the place and are blended between biomes; a colour is four plain numbers, red, green, blue, alpha |
| Haze ring, black rain, sun and moon in the rain (25 Dec, night) | the code is Presentation Tweaks' own for 26.4, moved; every hooked method, field and call was read in the 26.4.1 jar (`WeatherEffectRenderer.prepareInstances` with one `ARGB.white`, `ParticleEngine.makeParticle`, `SingleQuadParticle.rCol/gCol/bCol`, `SkyRenderer.renderSunMoonAndStars`, `SkyRenderer.render`, `SkyRenderState.skybox` and `sunAngle`); `TestSky` reads the mod's own `haze.json` with the ring's reader and gets a ring for plains by day |
| Both dust shaders compiled to SPIR-V with glslang, with the game's `fog.glsl` and `sample_lightmap.glsl` included | no errors |
| The dust shader drawn in software OpenGL (llvmpipe) and compared with hand-computed values | 26 of 26: place on screen with flight, partial tick and origin offset; size; colour; light map texel; fades at both ends of life and near the camera; hidden under a roof and at the roof's edge, drawn above, beside and beyond the height map, also with negative coordinates; fog; four grains per spawn inside their box and the same every frame; the last of 256 spawns in a block |
| The texts of the 17 language files with `check_terms.py` | 0 errors, 0 warnings |
| AsyncParticles 26.4.2.0, read from its classes | it keeps the game's particle limits, and uses its fast drawing only for particles that do not override the drawing methods, which these grains do not |

Tumbleweeds and wind sounds (added later the same day) compile; the tumbleweed's rules were worked through by hand on flat ground and at a step (about 0.2 blocks per tick, hops up to 0.7 blocks, climbs a block). Hiveko tried test build 1 (the grains, before tumbleweeds and sounds) in the game: "looks promising".

Rain rings, rain look, bubbles and End Veil (added the same day) compile. Each of the five mixins was compared with its target: every target class has exactly one constructor and the handler's parameters match it. Every texture named by the mod's resource packs is in them. Not tried in the game.

### Native End Veil

The native mod replaces only the pipeline argument in Minecraft 26.4.1's existing End sky cube draw.
It no longer supplies the shared `position_tex_color` shader or the Essential no-clock overlay.
The standalone Atmosphere resource pack is unchanged and must be tested separately.

Local checks (JDK 25.0.5.1, original Minecraft 26.4.1 client, Fabric Loader 0.20.1,
Fabric API 0.170.1, Mod Menu 22.0.0-rc.3):

- `java Build.java` compiled the entire mod and ran `TestDust` and `TestEndVeil` successfully.
- `TestEndVeil` compares the pipeline render state and bind groups with the game's END_SKY pipeline
  and checks that the targeted bytecode has exactly one matching invocation.
- The optional `TestEndVeil --shaders` uses the actual game's compiler and SPIR-V reflection with
  both depth conventions; it accepted both shaders and the Globals, Projection and DynamicTransforms bindings.
  No real graphics device/pipeline was created by this check.
- `tools/compare_end_veil.py` compared both actual GLSL programs on Mesa llvmpipe at 128x128,
  at four clock phases, on all six faces, with a non-white ColorModulator.
  All 1,572,864 RGBA channels matched exactly. This is an offscreen parity check, not gameplay.

Still to verify in the game, on a disposable Creative copy: resource reloads/toggling and startup with
End Veil on/off; End after boss fog clears; same animation and camera; menus and portals; Essential;
Skyboxify/Atmospherics with no other End sky; Iris with shaders disabled and enabled; OpenGL and Vulkan.
Check the full crash log if any pipeline fails. No gameplay or installed profile was changed for this patch.

Checked again on Linux before the patch went in (JDK 25, Minecraft 26.4.1 client, Fabric API 0.169.5 modules,
Mod Menu 22.0.0-rc.1, MixinExtras 0.5.5 from Fabric Loader 0.20.1):

- The mod and both tests compile; `TestDust`, `TestEndVeil` and `TestEndVeil --shaders` pass.
- `tools/compare_end_veil.py`: 24 comparisons, none of 1,572,864 channels differ.
- Built for Vulkan the way the game does it (shaderc, Vulkan 1.2, no optimising), both shaders pass `spirv-val`. Drawn
  through Vulkan on Mesa's software driver, the sky matches the old shader drawn through OpenGL in 56 views at four
  times of day (largest difference 1 of 255).
- When the pipeline cannot be compiled the game throws from `RenderSystem.getCompiledPipeline` (read in the game's
  code), so the catch in the hook does lead back to the game's own sky.
- Of 53 mods of the 26.4.1 Creative pack looked at (Iris, Sodium, Atmospherics, Skyboxify, Axiom and Presentation
  Tweaks among them), none hooks the same call. Skyboxify injects around the call of `renderEndSky` from outside.

**Still open: the star tables.** Built for Vulkan, the two tables (25.6 KB) are filled in again for every pixel unless
the graphics driver removes that. The software driver does not: 695 ms for a 640 x 360 picture against 25 ms through
OpenGL. Whether NVIDIA's driver or the Mac's does is not known. End Veil has not been seen in the game at all.

### End Veil's stars as a picture

Added on top of the native End Veil (`0f858dd`) as a change of its own, so the two can be tested apart. A second
pipeline, `vf_atmosphere:pipeline/end_veil_star_texture`, builds the same shader with the define
`END_VEIL_STAR_TEXTURE`; the shader then reads a table entry from a picture of 128 x 51 pixels (6404 entries: 1536
tiles, then 4868 star entries), which a second hook binds in place of the End sky texture. `EndVeilStars` reads the
numbers from `end_veil_tables.glsl` when resources load, so the picture and the tables cannot differ.
`end_veil_stars=tables` in the settings file keeps the stars in the shader.

Checked on Linux (JDK 25, Minecraft 26.4.1 client), without the game running:

- The mod and the tests compile; `TestDust`, `TestEndVeil` and `TestEndVeil --shaders` pass. The game's own compiler
  accepts both pipelines with both depth conventions; the picture pipeline asks for `Sampler0`, the other does not.
- `TestEndVeil` reads the 6404 numbers a second way and compares them one by one, checks the layout numbers against
  the shader's text, and checks that the End sky draw has exactly one texture bind for the hook.
- The game's `NativeImage` puts an entry into a pixel byte for byte, lowest byte in red (tried with two entries).
- `tools/compare_end_veil.py`: 24 comparisons of each form with the old shader, none of 1,572,864 channels differ
  for the tables and none for the picture.
- With the tables, the shader built for Vulkan is the same file, byte for byte, as at `0f858dd` (without debug
  information). With the picture it has no table left but the 21 pillars.
- Drawn through Vulkan on Mesa's software driver, 640 x 360, 56 views: both forms match the old shader drawn through
  OpenGL (largest difference 1 of 255). One picture takes 600 ms with the tables and 27 to 41 ms with the star
  picture; OpenGL needs 23 ms. This says what a driver that removes nothing pays, not what a graphics card does.
- The game's Vulkan side frees a closed texture later (`queueForDestroy`), so replacing the picture at a resource
  reload is safe there. Read in the game's code.

Not tried in the game: the picture on a real graphics card, the switch between the two forms, a resource reload
while in the End.

Not checked: anything on screen in the game, both graphics back ends, frame times, shader packs, the storm next to Atmospherics, multiplayer.

The measurements below were made with the first prototype (source `fe70f21`), which drew one simplified kind of grain in two modes. They say nothing about the rewrite.

### Four changes for speed (26 December 2026)

After a review of the code at `bf07793`. None of the four changes what is drawn. Checked on Linux (JDK 25, Minecraft
26.4.1 client) without the game running; **nothing was measured and nothing ran in the game.**

1. **Dust and haze stay on the graphics card.** A tick's spawns, height map and puffs were written anew on every
   frame (at the limits 34 blocks of 16 KiB for the dust and 36 for the haze, one draw call each). Now they are
   written once a tick into a buffer of texels and drawn in two calls (dust) and one (haze). `ResidentBuffer` uses
   the game's `MappableRingBuffer` exactly as `CloudRenderer` does for its cloud faces (usage 258, `rotate()`, then
   `currentBuffer().map(false, true)`, bound whole), and the texel format of the game's terrain vertices
   (`RGBA32_UINT`, floats read with `uintBitsToFloat`). The dust needs 34,624 texels and the haze 36,000; the game
   reports the card's limit (`maxTexelBufferElements`), and the mod uses the old way when it is lower.
   - `TestHaze`: the layout of both buffers (bases, sizes, a float arrives bit for bit, the height word the shader
     reads); with `--shaders` the game's compiler accepts `pipeline/dust_resident` and `pipeline/haze_resident` in
     both depth conventions, with `DustData` / `HazeData` and without the blocks.
   - `tools/resident_buffer_test.py` draws both ways on Mesa llvmpipe and compares the pictures bit for bit: six
     dust cases (up to the most a packet can hold, with and without roofs in the height map) and four haze cases,
     largest difference 0 in all. Two more checks show that the height map in the buffer does hide grains.
   - `tools/haze_shader_test.py`: still 110 of 110 with the changed shader.
   - Not tried: a real graphics card, Vulkan, the Mac. `gpu_upload=frame` in the settings file is the old way.
2. **End Veil: tiles of 32 places for the star lookup** (64 before). A pixel goes through 1.03 stars on average,
   not 3.17; the most in one tile is 9, not 21. The picture is 128 x 98 pixels now (12,440 entries: 6,144 tiles, then
   6,296 star entries; 128 x 51 and 6,404 before).
   - `tools/retile_end_veil.py 32` wrote the tables from the old ones. Its result is the same text as the pack's
     generator (`VeilTables.java`) writes with `SIZE=32` (tried with a scratch copy of the generator; the pack's
     repository was not changed and still has 64). Run with 64 it leaves the old file as it was, byte for byte.
   - `TestEndVeil`: every tile lists exactly the stars in it and within 5 places of its edges, all 3,665 stars are
     there, and a star keeps its place in the order in every tile that lists it.
   - `tools/compare_end_veil.py` against the original shader: none of 1,572,864 channels differ at 128 x 128, and
     none of 100,663,296 at 1024 x 1024 (`--resolution 1024`, one pixel for every star place), for the tables and
     for the picture.
   - The tables inside the shader (`end_veil_stars=tables`) are about twice as long now.
3. **Rain rings alone: no looks while no water is in reach.** `GroundEmitter.waterNear` asks the chunk sections
   within 48 blocks twice a second whether their lists of blocks hold water (`LevelChunkSection.maybeHas`, read in
   the game's code: a section with a very long list always answers yes). Only compiled; it needs a world.
   The 16 blocks beyond the looks' reach cover half a second at up to 32 blocks a second; a faster flight can bring
   the first rings at the far edge up to half a second late.
4. **A rain ring looks its light up once a tick.** Before, each of its two sides did on every frame.
   `TestDust`: one lookup a tick over a ring's whole life at six frames a tick.

All five test programs pass with assertions on.

# Sandstorm prototype 0.1.0 (first prototype)

### The haze ring in four draw calls (26 December 2026)

Measured by Codex on the MacBook Air M5 (Vulkan through MoltenVK 1.4.2, test build 7, the same camera at
281 147 -139, time frozen at 23500, 32 chunks, 1470 x 924, Iris shaders off, 30 seconds each after loading):

| Run | ms a frame | fps |
| --- | ---: | ---: |
| Without the mod | 7.44 | 134 |
| The mod with its defaults | 19.17 | 52 |
| `haze_ring=false` (two runs) | 6.94 and 6.62 | 144 and 151 |
| `soft_clouds=false`, `cloud_light=false`, `overworld_haze=false`, `gpu_upload=frame` | 20.71 to 21.01 | 47.6 to 48.3 |

The runs differed in temperature and clock speeds, so the ring-off runs must not be read as faster than the game
without the mod. The ring alone cost about 12.5 ms a frame.

The cause, read in the source: every one of a band's 48 pieces was a triangle fan with a draw call of its own
(`pass.draw(4, 1, i * 4, 0)`) through the game's sunrise pipeline, 96 calls a frame and 192 while the twilight tint
is on. Why that is so dear on a Mac is Codex's hypothesis and not proven: Metal has no triangle fans and MoltenVK
converts each fan draw separately. No Metal capture was made, and nothing was measured on Windows.

The change: the ring has a pipeline of its own, `vf_atmosphere:pipeline/haze_ring`, which is the game's sunrise
pipeline with a list of triangles in place of a fan, and each band is one mesh of 288 vertices drawn with one call:
2 calls a frame, 4 with the twilight tint. The meshes are still made once.

| Check | Result |
| --- | --- |
| `TestSky` | the triangle list names, for all 48 pieces, the two triangles Vulkan's fan over the same four corners gives, in the same order; all triangles of a band turn the same way and both bands the same way as each other; the corners lie on the cylinder with the eased opacity |
| `TestSky`, the pipeline | shaders, defines, bind groups, vertex format, blend, depth, culling and polygon mode equal those of the game's `RenderPipelines.sky` SUNRISE_SUNSET pipeline; only the primitive and the name differ |
| `TestSky --shaders` | the game's shader compiler accepts the pipeline in both depth modes |
| The vertex bytes, compared once with the old mesh code of 4ed562b | all 18,432 bytes of the four bands equal the old fans' vertices, taken in the triangle list's order |
| All five test programs with `--shaders` and assertions | pass |

**Not checked:** anything on a graphics card or in the game: that the picture is the same, and how many
milliseconds the change gives back on the Mac. The 12.5 ms is what switching the ring off gave, not a measurement
of this change.

For comparison, the mod Atmospherics 2.6.9 (its classes read, nothing copied; its licence is all rights reserved)
draws its sky dome with a triangle list too, in one call, but builds the mesh of 6,912 vertices anew and makes a new
buffer on the graphics card on every frame. The ring keeps its four small meshes, so there was nothing further to
take over from it.

### Ring at dusk and dawn, the End flash, and the pack compared again (26 December 2026)

Two changes asked for after test build 8, and a second comparison of the whole mod with the Atmosphere resource
pack as it is in its repository (c296641, the revision the mod's numbers were taken from; it has not changed since).

**Haze ring at dusk and dawn.** Only numbers in `resourcepacks/sky_and_fog/assets/sky-fade/haze.json`: the violet
tint's top 30 to 45 degrees, its windows 12000-13500 to 11500-13500 and 22000-23500 to 22000-24000, the twilight
colour's windows 11800-13300 to 11300-13300 and 23100-600 to 23100-1100. The soft ends of a window are a quarter
of its length, so they are now 500 ticks long where they were 375. `TestSky` checks the windows at their ends and
middles and that the top reaches 45 degrees in plains and in the desert. The fog's own red tint (12000 to 13500
and 22000 to 23500 in `sky.json`) is unchanged, so the ring now turns before the fog at sunset and stays after it
at sunrise.

**The End flash behind the veil.** `SkyRendererMixin` has three more hooks, each checked against the 26.4.1 class
by `TestEndVeil` (one bind of per-draw values in `renderEndSky`, after the pipeline is chosen; one call of
`renderEndFlash` in `render`, after `renderEndSky`). The direction of the flash is the middle of the game's flash
picture: for eight pairs of angles `TestEndVeil` gets the same vector from the game's own `PoseStack` turns.
`tools/end_flash_test.py` draws the shader in software OpenGL (llvmpipe), 23 of 23: a zero vector gives the very
picture without a flash; a flash only adds light; under 1% of the pixels reach white; the most light is within 30
degrees of the flash and at most 8 of 255 levels are added 70 degrees away; half the strength gives a quarter of
the light (0.26 measured). `tools/compare_end_veil.py`, which draws with a zero vector, still finds 0 differing
channels against the pack's shader.

**The comparison with the pack**

| Part | How it was compared | Result |
| --- | --- | --- |
| Sky, fog, star and cloud colours | `tools/make_sky_table.py` run again on the pack | `sky.json` and `sky_expected.json` come out byte for byte as they are in the mod (90 formulas, three tables); `TestSky` gets the pack's 1,500 values |
| Cloud shaders | `tools/make_cloud_shaders.py` run again on the pack | the eight files come out byte for byte as they are in the mod |
| End Veil | the pack's five shader files against the ones `compare_end_veil.py` draws with; then the pictures | the files are identical; 0 of 1,572,864 channels differ at 128 pixels a face, 0 of 25,165,824 at 512 and 0 of 100,663,296 at 1024, for both star forms. (A first form of the flash code, which added the flash's zero inside the sum, changed 3 channels by one level at 512; the sum is now written as it was and the light added only where there is a flash.) |
| Haze: chance, rate, cap, share kept, size, colour, number, kind, start height, the Nether's roof rule, limits, lifetime | new `tools/compare_haze_table.py`, which reads the pack's emitters and particle files for 26.4.1 and the table in `Haze.java` | 11 hazes, 126 values, 0 different |
| Sandstorm, grains, tumbleweeds, rain rings, rain drops, bubbles | every number in the pack's files for 26.4.1 looked for in the mod's code | all found but four, which the mod writes in another form, each read by hand: `4.5 * q` and `5.5 * q` are `(i - 0.5) * step`; `r.rand(0.68, 0.84)` is `0.68 + 0.16 * random`; the ring's height `0.405` above the middle of the block is `+ 0.905` |
| Files taken over as they are (textures, sounds, particle files, the rain look, the bubbles, the settings for Atmospherics) | byte comparison with the pack's file of the same name | 33 identical; the eight rain ring pictures equal the eight frames of the pack's sheet; `dust.png` equals the pack's `grain.png` |
| Texts | the 578 texts whose key the pack also has, in 17 languages | 561 identical; the 17 others are the End Veil description, which names no Minecraft versions in the mod |
| Haze ring settings | `haze.json` against the pack's | identical until this change; now different in the five numbers above, on purpose |

What this comparison is not: the sandstorm's and the rain's formulas were not worked out again from the pack's
expressions (their numbers were only looked for; `TestDust` and the two shader tests cover them as before), the
mod's dust and haze shaders are its own and were not compared pixel by pixel with the pack's Polytone-based ones,
and nothing here ran in the game.

**Where the mod differs from the pack on purpose or still lacks something**

- The haze ring at dusk and dawn (above) and the End flash behind the veil: asked for on 26 December.
- The pack's band of fog colour at the horizon (its sky shader) is not in the mod.
- The number and size of the stars are the game's, not the pack's.
- End Veil's star tables are tiled 32 by 32 where the pack's are 64 by 64; the picture is the same.
- End Veil's pillars of light are the mod's own since 26 December (next section).
- A haze puff is the haze of the biome it stands in; the pack's keeps the colour of the block it started from, up
  to 30 blocks back along the flight. Asked for on 26 December after blue puffs in the Nether's red biomes
  (`Haze.placed`, checked in `TestHaze`). A puff whose place has no haze, or a haze of another family, is not
  started.
- The pack's cloud blur exists only for Minecraft 26.1.2 and 26.2 and is not in the mod.

### End Veil's beams: soft curtains of light (26 December 2026)

Asked for in three steps the same morning. First, with a screenshot of the End sky: "wide and soft and drift
slowly, changing with and height slowly" (written as 21 wide pillars, test build 9). Then "they are too long, the
maximum lenght could be about 30 degrees up and 30 down". Then, the screenshot being from the shader pack
Complementary Unbound: "A version but should look closer to unbound", A being a picture on the sky shaped by noise.

How that pack does it, read in its r5.10.1 (`shaders/lib/atmospherics/volumetricLight/enderBeams.glsl`): its beams
are volumes of light in the world, found by walking along each pixel's view ray; noise over the world's ground plan
says where columns stand, stronger noise stands taller, and the noise slides slowly. Its licence (Complementary
License Agreement 1.8) reserves all rights outside its grants, so none of its code or textures is in the mod; only
the idea was taken, for a picture on the sky.

The mod's beams now (`evCurtain` and `evPillars` in `end_veil_sky.glsl`): three curtains of light over each other,
a broad, a middle and a fine one. For each, the shader's own smooth noise around the horizon says where light
stands and how strong; a column is as long as its light is strong, the strongest of the broad curtain ending 30
degrees above and below the horizon; a second, finer noise draws soft shafts into it. Each curtain turns around the
sky (one turn in 24,000 ticks, the middle one the other way, the fine one two turns) while its noise changes on a
rhythm of 6 minutes 40 seconds. The pack's pillars are kept behind the define `END_VEIL_PACK_PILLARS`.

| Check | Result |
| --- | --- |
| `tools/compare_end_veil.py`, which draws the native shader with `END_VEIL_PACK_PILLARS` | everything but the beams is still the pack's picture: 0 differing channels at 128 and at 512 pixels a face, both star forms |
| `tools/end_pillars_test.py` (software OpenGL, the whole horizon) | 7 of 7: the sky closes when the 24,000 ticks start over; no step where the angle around the sky jumps, at five times; the low sky differs between the start and a quarter of the way |
| `tools/end_flash_test.py` with the new beams | 23 of 23 |
| `TestEndVeil --shaders` | the game's shader compiler accepts the shader in both depth modes |

**Not checked:** the look in the game (software-rendered previews were looked at and sent), how close it is to that
shader pack in motion, and the cost on a graphics card: below 30 degrees a pixel now works out nine more noise
values (three curtains of two octaves and one for the shafts); above, nothing.

### Clouds in the End (26 December 2026)

Reported from test build 10 with two screenshots of one End world: clouds at 220 58 -126, none at 132 58 -92.
The cause, read in the code and the game's data, not seen in the game: the game draws clouds only while the cloud
colour is not fully transparent (`LevelExtractor`), the colour's default is transparent, and only the dimension
types `overworld` and `overworld_caves` set one (`#ccffffff`). The mod set its cloud colour by the biome at the
place, in any dimension, so a place in the End with one of the 58 Overworld biomes of the sky table (a map whose
builder painted biomes there) got an opaque cloud colour and with it clouds. In the mod since the cloud colours
came in (test build 5). Now `Sky.apply` leaves a fully transparent cloud colour alone (`Sky.noClouds`, checked in
`TestSky`). The fog and sky colours still follow the biome in every dimension, as the game's own biome colours do.
Whether the resource pack shows the same clouds in such a place is not known (Polytone's code is not read here).

### The End's fog and the time of day (26 December 2026)

Reported from test build 11 at the outer End islands (943 57 -352): the fog is not the pack's purple, and "There
should be no time of day at the end"; also a big lag on reaching the islands.

What reading gave. The pack's End fog is a fixed colour and two fixed distances (`#2c202b`, -50, 350, in its five
End biome files), and the mod's table has exactly these for the five End biomes: `TestSky` now works them out at
six times of day, also in rain, and gets the same every time. The End haze has the pack's colour, size and strength
formula. So nothing the mod does for an End biome follows the time of day. The only way its fog there can change
with the time, or be an Overworld colour, is a biome of the Overworld being named at the camera: the game names
plains for every chunk that has not arrived yet (`ClientChunkCache`'s empty chunk, read in 26.4.1), and a map can
have painted biomes. The plains row is light blue by day and follows the time.

The change: in a dimension without the Overworld's sky, a biome of the Overworld (one with a sky colour in the
table) counts for nothing (`Sky.rowIn`), and in every dimension a chunk that has not arrived counts for nothing.
There the game's own value stays for that share of the blend.

**Not known:** whether this is what he saw. The screenshot was taken standing on loaded ground, where the eight
blocks around the camera that the game blends over are loaded; if the fog is still off in the next build, the cause
is elsewhere (the Biome line of F3 at that spot, and whether `/time set` changes the fog there, would tell). The
lag was not looked into: no log or profile of it here; new chunks being made at the outer islands is a guess.

## RTX 5090, Minecraft 26.4.1

Ran the client with Fabric Loader 0.20.1, Fabric API 0.170.0+26.4.1, Sodium 0.9.4 and AsyncParticles 26.4.2.0 on Windows, NVIDIA driver 621.47. An isolated test client created a fresh flat world for each run. No Iris, Polytone, custom shader pack or full modpack was loaded. The offline test profile logged expected account and Realms errors.

Both timed runs used a 3840 × 2160 window, VSync off, uncapped frame rate, inactivity limit set to Minimized, render distance 6 and simulation distance 5. The camera faced a sandstone corner, a fence and slabs. Rain was requested and 30 vanilla flame particles were emitted per tick during the test. Async weather and AsyncParticles GPU acceleration were enabled. The test client captured a screenshot during each of the first two legs.

| Backend / async tick | Leg | Frame p50 / p95 / p99, ms | Atmosphere CPU tick p95, ms | Frames sampled |
| --- | --- | --- | --- | --- |
| Vulkan / SPLIT | 1 GPU | 0.39 / 0.79 / 1.08 | 0.093 | 27,435 |
| Vulkan / SPLIT | 2 Hybrid | 0.35 / 0.72 / 1.03 | 0.147 | 29,881 |
| Vulkan / SPLIT | 3 Hybrid | 0.34 / 0.70 / 1.02 | 0.123 | 30,536 |
| Vulkan / SPLIT | 4 GPU | 0.35 / 0.69 / 1.07 | 0.085 | 29,799 |
| OpenGL / SEQUENTIAL | 1 GPU | 0.50 / 0.78 / 1.12 | 0.104 | 22,324 |
| OpenGL / SEQUENTIAL | 2 Hybrid | 0.44 / 0.76 / 1.00 | 0.134 | 24,500 |
| OpenGL / SEQUENTIAL | 3 Hybrid | 0.44 / 0.77 / 0.98 | 0.131 | 24,630 |
| OpenGL / SEQUENTIAL | 4 GPU | 0.44 / 0.83 / 0.98 | 0.088 | 24,501 |

Every leg averaged 3,452 submitted grains. Timings are world render callback intervals, not GPU timestamps or isolated draw costs. Compare modes **within a run**. Backend and async tick policy varied together between runs. GPU mode used less client tick time. Hybrid had similar or slightly shorter median frame intervals. The stationary view favours hybrid's collision cache. These runs cannot establish a winner for flight, a full pack or another GPU.

The Vulkan SPLIT run also exercised rapid mode switching, teleports, a resource reload and a Nether round trip. Three shorter smoke tests switched through GPU, hybrid, natural and off with the following configurations. All five clients exited normally with no observed Atmosphere rendering or AsyncParticles tick failures.

| Backend | AsyncParticles tick | AsyncParticles GPU acceleration |
| --- | --- | --- |
| OpenGL | SPLIT | off |
| Vulkan | DISABLE | on |
| Vulkan | mod absent | n/a |

## Reproduction and parity

Run `java Build.java` for the CPU fixture. It checks mask layout, collisions, frame isolation, benchmark sampling and hybrid caching against a full trajectory replay.

The optional `tools/CheckGpu.java` test (removed with the rewrite of 25 December, like `TestStorm`) used OpenGL transform feedback. Compile it after the main build with `build/classes`, `build/tests`, LWJGL core, GLFW and OpenGL 3.4.1 on the classpath. Run `vf.atmosphere.CheckGpu` with those dependencies, its output directory and platform native jars. On macOS use the JVM first-thread flag. It adapts the built-in vertex indices to desktop GL naming and exposes two additional outputs from the original shader. It compared 322,601 endpoint pairs and opacity values to hybrid results exactly on the RTX 5090, including changes to grid origin and obstacles.

## Creative compatibility smoke test

The separate Creative test instance ran at 3840 × 2160 on Vulkan and the RTX 5090. It included 143 enabled profile jars and one test probe. Fabric reported 281 loaded mods, including nested components. The pack's memory check stopped the first launch at 7 GB. The copy completed the script and shut down with a 12 GB heap. This records the successful test setup, not a minimum memory requirement for Atmosphere.

The test used the same Atmosphere jar as the installed 26.4.1 Creative test profile. The SHA-256 was `ad1ab27cc6eb534a3c72cd45b850ff56e260e011f89161a405a7b0c0b088b67b`.

The setup included AsyncParticles 26.4.2.0 in SPLIT mode, GPU acceleration, async weather and light caching enabled, and a particle limit of 8,192. Atmospherics 2.6.9, Skyboxify 3.6.2, Sodium 0.9.4 and Iris 1.12.5 were present. Shader packs were disabled. The pack's Atmospherics and AsyncParticles compatibility fixes were active.

The script requested rain and vanilla flame particles and switched through GPU, hybrid, natural and off. This was a short coexistence check. The timed four-leg benchmark, sustained flight, visual comparison and active shader test in Creative are still open.

## Nether haze and flight reference

The first [Nether pack experiment](https://github.com/Hiveko75/vanilla-finest-atmosphere/commit/58c9c402) used a standalone RTX 5090 OpenGL fixture at 1080p with 24 seeded layouts per case. The linked commit identifies the reference pack. The experimental variant reduced puff probability, increased additive strength and capped movement-related spawns. These are isolated haze draw times for simulated Nether wastes.

| Scene | Original ms | Experiment ms |
| --- | ---: | ---: |
| Stationary, 50% air | 0.1304 | 0.0763 |
| Above the bedrock roof | 0.0560 | 0.0319 |
| Flight at 1.15 blocks/tick, 50% air | 0.0891 | 0.0513 |
| Open cavern, 95% air | 0.2225 | 0.1411 |
| Flight at 1.15 blocks/tick, 95% air | 0.1684 | 0.0950 |
| Flight at 2.5 blocks/tick, 50% air | 0.0745 | 0.0436 |

In open flight, mean red-channel brightness changed from 78.97 to 79.51. In the stationary cavern, spatial variation increased and individual wisps were more distinct. Both open-flight cases exceeded 4,000 spawns over 120 ticks. Check for early replacement of live particles. The 4,000-entry reference buffer is separate from the prototype's 4,096-grain sandstorm cap.

| Reference biome | Spawn probability retained before cap | Cap per sampled block | Puff strength |
| --- | ---: | ---: | ---: |
| Nether wastes | 55% | 15% | 1.80× |
| Crimson forest | 60% | 12% | 1.667× |
| Warped forest | 80% | 13% | 1.25× |
| Soul sand valley | 65% | 9% | 1.54× |
| Basalt deltas | 60% | 12% | 1.667× |

Treat these as starting points. Two earlier 26.3 flight profiles attributed about 3.0–3.3% of sampled render-thread stacks to Polytone, with roughly 44% of those samples involving particles or emitters. This includes other effects and cannot establish the savings from replacing any single emitter.

## Sandstorm pack reference

At full storm intensity and 100% floating dust, the earlier pack experiment reduced requested groups per tick from 122 to 93.5 at rest and from 816 to 310 at 3 blocks/tick. These are expected requests before environmental rejection. Group sizes changed, so do not equate requests with visible grains or compare them directly with Atmosphere's submitted instance count.

The pack harness exercised 321 expression entries, nine CPU collision cases and sixteen sheltered-wall cases. Repeat the behaviours in the [native regression checks](ROADMAP.md#dust-regression-checks). The pack results do not validate native collisions. Sheltered dust at speed remains a priority.

## Earlier Polytone haze reference

These are historical standalone measurements of the reference pack and its optimized particle assets. Atmosphere 0.1.0 has no haze implementation. The results are useful for planning comparisons only.

The RTX 5090 OpenGL fixture used 1080p, 16 seeds, flat terrain, fixed light, a 70° field of view and forward movement at 1.15 blocks per tick for the moving case. The figures measure isolated GPU draws in milliseconds with no live world, terrain occlusion or shader pack.

| Scene | Stationary original | Stationary optimized | Moving original | Moving optimized |
| --- | ---: | ---: | ---: | ---: |
| End haze | 0.0516 | 0.0356 | 0.0315 | 0.0216 |
| Pale Garden mist | 0.0163 | 0.0126 | 0.0110 | 0.0082 |
| Mangrove mist | 0.0075 | 0.0060 | 0.0053 | 0.0042 |
| Swamp haze | 0.0088 | 0.0086 | 0.0064 | 0.0063 |

Source is the local Vanilla Finest Atmosphere particle review for pack revision [22832dd](https://github.com/Hiveko75/vanilla-finest-atmosphere/tree/22832dd07b47cfe335f7822340bb261095e97c0f). The earlier Mangrove summary paired stationary and moving baselines. Compare like-for-like columns. The optimization reduced spawn rates and increased puff strength in the first three scenes. Check visual density, especially on stacked islands and under mangrove canopy. In-game 4K haze costs remain unmeasured.

### Later pack revision

The subsequent review of [24ec0f7](https://github.com/Hiveko75/vanilla-finest-atmosphere/commit/24ec0f71eded3362423609eb36d5072e844eb31c) recorded a different tuning pass. Keep this comparison separate from the experimental table above. The later Mangrove variant increased spawn rate and puff strength.

| Effect | Previous pack ms | Revised pack ms |
| --- | ---: | ---: |
| End | 0.0515 | 0.0488 |
| Pale Garden | 0.0162 | 0.0159 |
| Swamp | 0.0088 | 0.0087 |
| Mangrove | 0.0076 | 0.0128 |

The earlier review found missing `dust_grain` and `haze_puff` shader messages while the pack was disabled. The enabled reload completed without them. Verify active packs and reload order before diagnosing a shader failure. Record the exact reference revision and its visual density for every future comparison.

## Next checks

Follow the [project roadmap](ROADMAP.md) for the full sequence and acceptance checks. Repeat the timed test in Creative and on the MacBook Air M5, then compare moving scenes separately. Record the actual resolution, caps, mode and shader configuration. Include diagonal flight through a shelter, narrow collision shapes, active Unbound EP, resource reloads, dimension changes and long-session memory and frame times. Automatic mode selection is still proposed. Compatibility has been demonstrated only for the configurations exercised above.
