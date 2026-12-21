# Atmosphere

Client-side sandstorm prototype for Vanilla Finest, Minecraft Java 26.4.1.
This build compares two ways of computing dust motion against the same terrain.
Dust starts **off**. Everything is local to the client and resets on restart.

See the [project roadmap](ROADMAP.md) for AsyncParticles compatibility, next tests and proposed effects.

## Try it

Use Java 25, Fabric Loader 0.20.1 and Fabric API 0.170.0+26.4.1. Put the Atmosphere jar in the profile's mods folder.
Keep AsyncParticles enabled with your normal settings. Polytone and Skyboxify are optional and have no role in this mod.
If a separate resource pack already draws dust, turn off its dust for this comparison to avoid seeing two storms.

| Client command | Effect |
| --- | --- |
| `/atmosphere gpu` | Force full dust locally. Compute paths in the vertex shader. |
| `/atmosphere hybrid` | Force the same storm. Compute collisions on the client tick and interpolate in the shader. |
| `/atmosphere natural` | Keep the selected mode and follow rain and thunder in deserts, badlands and savannas. Defaults to GPU from off. |
| `/atmosphere bench` | Run four timed legs in the current scene and then turn dust off. |
| `/atmosphere off` | Stop dust and cancel any test. |

For a comparison, stand outdoors with a wall, a slab and a fence in view. Keep the camera still during the benchmark.
It takes 1,200 client ticks, about a minute. It forces dust locally, leaves the world's weather alone and uses the order
GPU, hybrid, hybrid, GPU. Each leg starts from the same seed. The first 60 of 300 ticks let the particles fill in.
Results go to chat and `logs/latest.log`. Frame values are intervals between world render callbacks, including the rest
of the game. CPU tick measures only Atmosphere's grid, spawn and simulation work. Both are in milliseconds.
Lower is better. The grain count is submitted instances before distance fading and depth rejection.

Compare modes on the same machine, with the same resolution, render distance, frame cap, shader settings and world.
Keep the window visible. A frame cap, VSync or inactivity throttling can mask a difference.
For a separate flight check, try each forced mode while crossing a shelter, flying diagonally and reversing.
The benchmark does not change your graphics or AsyncParticles settings.

## How it works

The client tick samples loaded columns in a 32 × 16 × 32 volume. A 16 KiB bitmap records half-block occupancy.
New columns refresh on entry. Existing columns rotate over eight ticks. Each tick spawns up to 128 candidates
with a 32-tick lifetime. A quarter start on exposed ground. Collision masks affect wall drops, ground bounces
and fading on impact. Packets passed to Fabric's level render state are immutable after publication.

GPU mode reconstructs each trajectory from its seed in a vertex shader. No position readback or compute extension
is required. Hybrid mode caches the previous CPU endpoint while the grid stays fixed and replays the path if the
grid changes. Both draw through Minecraft's RenderPearl API in batches of 512, using a depth-tested translucent pass.
There are no particle engine mixins, additional worker pools, AsyncParticles internals or shared vanilla particle queues.
The independent dust budget is capped at 4,096 and is outside AsyncParticles' per-type particle limit and vanilla's particle slider.

This is a prototype. Thin shapes use conservative half-block coverage. Moving blocks, fast flight and updated terrain
can cause discontinuities as paths are reconstructed. Lighting is a biome tint. Transparent surfaces, custom shader
packs and third-party rendering passes need further testing. The regular weather and other Atmosphere effects are unchanged.
See [test notes](TESTING.md) for measured compatibility.

## Build from a local Modrinth installation

Run `java Build.java` at the repository root with the JDK 25 tools on PATH. The offline builder uses an existing
ModrinthApp installation with version `26.4.1-0.20.1` and Fabric API. It searches the standard Windows and macOS locations.
For a custom location use `java Build.java "/path/to/ModrinthApp" "/path/to/fabric-api-0.170.0+26.4.1.jar"`.
It compiles, runs the CPU tests with assertions and creates `build/atmosphere-0.1.0+26.4.1.jar`.
Only Atmosphere code and its shaders and metadata go into that jar.
