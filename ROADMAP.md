# Atmosphere project notes and next steps

## Where to resume

The sandstorm was rewritten on 25 December 2026 to follow the reference pack's storm: four kinds of grains, the pack's wind, amounts, colours and lifetimes, the game's light and fog. It compiles and passes [the checks without the game](TESTING.md#rewrite-of-25-december-2026), but has not run in the game yet. Start by building it and looking at it in a desert in clear weather, rain and thunder, next to the pack's storm on 26.3. Then run `/atmosphere test` in 26.4.1 Creative on the RTX 5090 and on the MacBook Air M5. Keep AsyncParticles enabled with its normal settings. Dust is on after installing. Use [the commands and build instructions](README.md).

The first prototype compared two ways of computing one simplified kind of grain (GPU and hybrid). Those modes and their measurements are history now; the notes that only apply to them are marked below.

The goal is to bring the atmosphere effects used in Vanilla Finest into a client mod that can run independently of Polytone. Particle quality, performance and compatibility with AsyncParticles are required before migrating existing effects. Keep the existing pack available as the visual reference and fallback. The current build covers sandstorms only.

## Development order

| Step | Work | Condition for moving on |
| --- | --- | --- |
| 1 | Particle architecture and mandatory AsyncParticles compatibility | Verify thread ownership, bounded work and independent operation with and without AsyncParticles. Repeat the checks for every new effect. |
| 2 | Desert sandstorms: the four kinds of grains, tumbleweeds and wind sounds (written 25 Dec) | Compare with the reference pack by eye, at rest and in motion, in clear weather, rain and thunder. Measure with `/atmosphere test` on the RTX 5090 and M5. Resolve collision and shelter defects. |
| 3 | Nether haze, End haze, Overworld haze and mist (written 25 Dec, evening; not tried in the game) | Compare density, visibility, transitions and cost in each environment, including stacked islands and dense canopy. |
| 4 | Rain rings and bubbles, plus existing rain droplets (written 25 Dec, ahead of the haze, because Atmospherics lacks them) | Check impact placement, water surfaces, particle packs and duplicate effects. |
| 5 | Sky, fog, lighting and clouds (sky and fog values, soft clouds and their light written 25 Dec, late evening; not tried in the game; the horizon band and the stars' number and size are open) | Check integration with Atmospherics, existing pack features and shader packs. |
| 6 | Sky Fade integration and an original End sky | Refine End Veil from motion reference and demonstrate the intended atmosphere with Iris and shaders absent. |

Dedicated particle rain and snow are a follow-up experiment once sandstorms pass. Their scheduling is open. The same simulation could later support falling leaves. Capture the End reference whenever convenient, but prioritize particles before further sky work.

**Polytone replacement criterion.** Keep Polytone wherever the reference pack needs it until side-by-side comparisons demonstrate equal visual quality and equal or better frame times at comparable density. Test effects individually and in combination. Avoid running two sources of the same effect. A prototype that loads without Polytone establishes independence for that effect only.

### What a complete migration must preserve

The initial idea was a sky-only port to Sky Fade. The project moved to a standalone **Atmosphere** mod because removing Polytone also requires the particles. Develop in stages, then check every active pack and dependency before removing Polytone from an edition. The earlier dependency inventory only covered the profiles checked at the time.

* **Creative** should be able to run particles with Atmospherics owning the sky, fog and clouds. Allow the corresponding Atmosphere visuals to be disabled independently. Avoid duplicate mist, stars and weather.
* **Essential** should retain the option to use the atmosphere effects without Presentation Tweaks. Keep Presentation Tweaks independent for FXAA, glowing trims, fire alignment and name tags. Keep gameplay features in Convenience Tweaks.
* **Pack authorship** remains open. One proposal keeps the Vanilla Finest colours, textures and configuration in a separate resource pack, with the mod providing the renderer. Test enabling, disabling and reloading that pack. Existing Sky Fade users should see no unsolicited sky changes. Decide later whether terrain fading and horizon blending move into Atmosphere.
* **Sky parity** includes biome sky and fog colours, sunrise, sunset, night, rain and thunder transitions, star colour and brightness, soft clouds, cloud lighting and horizon haze. Check full thunder as well as ordinary rain. The reference cloud shader allowed for colour rounding at maximum thunder with a 202.5 threshold. Preserve the visual result if the data encoding changes.

## What exists

* **Atmosphere 0.1.0** uses mod ID `vf_atmosphere`, Java 25, Fabric and Minecraft 26.4.1. Since the rewrite of 25 December it has the commands `/atmosphere`, `on`, `off` and `test`, and keeps its settings in `config/atmosphere.properties`. It is on after installing and follows the weather in deserts, badlands and savannas.
* **Storm grains and ground grains** are ordinary particles of the game with the reference pack's rules. The game's particle engine ticks, collides, lights and draws them; AsyncParticles handles them like any other particle. They are spawned from random blocks around the player, as often as the game looks at blocks for its own effects.
* **Dust in the air** (open and sheltered) is drawn by the mod: a spawn is recorded once and the vertex shader computes the flight. A height map of 128 × 128 columns hides open grains under roofs. The game's light map and fog apply.
* **Tumbleweeds and wind sounds** follow the reference pack too: tumbleweeds are game particles with their own collisions, drawn as two crossed squares with the dead bush texture; the wind sounds are the pack's nine files.
* **Settings screen** on the game's own options screen, opened from Mod Menu or `/atmosphere settings`, with the pack's names and descriptions. It also has the switch for the pack's Atmospherics settings, which the mod carries as a built-in resource pack.
* **Rain rings, rain look, water-coloured bubbles and End Veil** (25 Dec): rings are game particles on still water; rain drops and bubbles are coloured by five small mixins on the game's particle classes; the textures ship as resource packs inside the mod, each with a switch. End Veil uses its own shader pipeline for the existing vanilla sky cube and retains the built-in pack as a switch.
* The code was written from the pack's numbers and the game's own code, without Polytone's code.
* **End Veil 0.1** is a separate experimental End sky pack that currently requires Skyboxify. Its procedural generator, interactive 360° preview and test pack are outside this repository. The original review recorded a continuity check across all twelve cube edges. In-game verification is still open. The experimental art is now used by the native End Veil renderer; haze and the other sky effects remain separate.

## Particle design and how it evolved

Seven of the reference pack's ten custom particle definitions already use Polytone's GPU path. Preserve that advantage. The original plan kept collision-heavy ground and storm grains on the CPU. The revised plan tests those grains on the GPU too, keeping hybrid as a measured alternative. AsyncParticles rendering acceleration alone does not provide collision physics.

| Effect | Reference implementation | Intended simulation and rendering |
| --- | --- | --- |
| End haze, Nether haze | Two GPU types | Batched GPU effects with depth and overdraw checks |
| Overworld haze and mist | Two GPU types | Batched GPU effects with biome and terrain coverage |
| Open airborne dust | GPU | GPU motion and rendering with cached terrain |
| Sheltered dust | GPU | GPU obstacle prediction and reduced exposure behind cover |
| Ground dust | CPU | Compare GPU contact and bounce against hybrid CPU collisions, both drawn on the GPU |
| Storm grains | CPU | Compare GPU wall response and settling against hybrid, both drawn on the GPU |
| Tumbleweeds | CPU | CPU physics initially, GPU rendering where compatible |
| Rain rings | GPU | GPU rendering and motion at surface impacts |
| Bubbles and ordinary rain drops | Minecraft particles modified by the pack | Retain the normal Minecraft particle path and AsyncParticles eligibility |
| Future particle rain and snow | Proposed | Test GPU simulation and rendering separately from existing droplets |

Since 25 December the mod has the four grain kinds of the table as separate things: open and sheltered dust in the air on the GPU, ground and storm grains and tumbleweeds as ordinary CPU particles of the game. The GPU grains are computed from their spawn record each frame; nothing is kept on the device.

### Sandstorm physics and cost controls

*These notes were written for the first prototype, which fed a block mask to the shader. The rewrite lets the game collide the grains that need it. They are kept as ideas for cost control.*

* Feed a small terrain representation from loaded columns to the GPU. The prototype uses a 32 × 16 × 32 block volume, a 16 KiB half-block occupancy mask, immediate updates for entering columns and an eight-tick rotation for existing columns. Measure upload and reconstruction cost during fast flight and frequent terrain changes.
* Use wind, gusts, turbulence, gravity and lifetime fading. Horizontal impact should remove horizontal velocity and let grains slide down walls. Ground impacts can bounce or settle. Shelter should reduce incoming dust. Check slabs, stairs, fences, corners, roofs, thin and moving blocks. Track false impacts, tunnelling and particles appearing through cover. Avoid position readback.
* Replace per-grain expression evaluation with compiled Java and shader calculations. Cache environmental data, precompute parameters, batch updates and avoid individual Java objects and world queries per grain.
* The prototype allows 128 spawn candidates per tick, a 32-tick lifetime and batches of 512. Test bounded, motion-aware spawning during Elytra flight, including diagonal travel and reversals. Keep visual coverage stable at high speed.
* Profile distance-based density, frustum culling with a margin for moving effects, and transparent haze overdraw. Keep separately adjustable effect densities. Measure allocations and try fixed-size reusable buffers only where lifetime ownership is clear. The current implementation publishes fresh frame arrays and uses transient GPU memory. Never overwrite data still in use by rendering.

### Dust regression checks

These are regression cases from the Polytone pack. Test the resulting behaviour in each native mode, even where the implementation differs.

| Case | Expected behaviour |
| --- | --- |
| Diagonal flight, braking and reversal | Use one prediction time across all three axes. Cap the lead so a fast turn does not leave a gap or concentrate grains far off course. Check both open and sheltered dust. |
| Low density and clear weather | Preserve fractional spawn rates over time. Check that very low nonzero settings still emit occasionally. Reject ineligible weather and biome cases before expensive light, sky and neighbour probes. |
| Zero wind on one axis | A zero velocity component alone must never trigger a wall slide. Test motion parallel to a wall and actual impact separately. |
| Impact late in a grain's life | Keep opacity continuous or falling. A fading grain at 0.18 opacity once jumped to 0.90 on contact. Verify slide, bounce, settling and removal. |
| Sheltered flight | Test fractional positions on both sides of a block boundary, including negative coordinates. Check near-wall samples at distances 1–8 blocks, corners and thin shapes. Prevent tunnelling and flashes when a grain emerges from behind cover. |
| Heavy rain and thunder | The old pack could reach its highest storm budget in heavy rain. Compare heavy rain and full thunder separately. Check grouped grains for visible clustering. |

### Nether haze has first priority within the haze stage

The original visual preference allows **fewer puffs if the overall haze stays similar**. Start with open caverns above lava lakes and high-speed Elytra flight. Compare the same camera and route after at least six seconds of fill time. Inspect patchiness, brightness, visibility, colours, size, motion, lifetime and fades. A similar mean brightness can hide conspicuous gaps.

Try a lower spawn rate with more intensity per puff, tuned per biome. Use cheap rejection before expensive calculations. Profile emitter evaluation, biome checks and light sampling separately from translucent overdraw. Track how rapidly live puffs are displaced when the buffer fills. See [the reference measurements](TESTING.md#nether-haze-and-flight-reference).

## AsyncParticles compatibility

Keep the mod usable with AsyncParticles present or absent. Compatibility means both systems can operate concurrently, with no change to the user's AsyncParticles configuration. Atmosphere manages its own dust. AsyncParticles does not schedule or cap these grains.

### Reference profile settings

| Setting | 26.3 reference | 26.4.1 Creative |
| --- | --- | --- |
| AsyncParticles version | 26.3.2.4 | 26.4.2.0 |
| Particle tick mode | SEQUENTIAL | SPLIT |
| GPU acceleration | Enabled | Enabled |
| Async weather | Enabled | Enabled |
| Particle light cache | Enabled | Enabled |
| Particle limit per render type | 8,192 | 8,192 |

The 26.3 column records the old pack baseline. Atmosphere 0.1.0 targets 26.4.1 only. The 26.4.1 values match Creative's packaged defaults and the isolated Creative smoke test. Verify effective settings after launch. Do not write these values into a user's configuration.

### Thread safety and integration

1. Read loaded terrain on the client tick only. Never force chunk loads or pass live world objects to a worker. Publish an immutable frame to Fabric's level render state. Draw that frame on the rendering path.
2. Keep dust separate from vanilla particle queues, AsyncParticles internals and its weather hooks. Avoid additional worker pools and particle engine mixins. Keep GPU and hybrid work bounded. The current cap is 4,096 grains with a 32-tick lifetime.
3. Keep the off switch and clear stale state across level changes. Check pause, world exit, rejoin, resource reload, teleport, dimension travel and rapid switching. Confirm an active benchmark cancels when the level changes.
4. Repeat checks with concurrent vanilla particles and weather. Cover SPLIT, SEQUENTIAL and DISABLE tick modes, GPU acceleration on and off, and a control without AsyncParticles in separate test instances. Record only the combinations actually exercised. Check for crashes, concurrent access errors, flicker, duplicate emissions, missing particles and persistent buffers.
5. Before expanding beyond the prototype, decide how the vanilla particle slider and an Atmosphere density control should interact. Current dust bypasses vanilla and AsyncParticles budgets. Check combined load, including the cost of other mods' effects.
6. Design for concurrent particle groups in SPLIT mode. Use no shared mutable particle state across workers, no unnecessary locks in particle updates and no OpenGL or Vulkan calls from workers. No AsyncParticles optimization should need to be disabled for normal use.
7. Prefer standard Minecraft particle classes for conventional CPU effects. Check which render methods AsyncParticles supports before overriding them, and verify acceleration eligibility on each target version. Leave ordinary particle scheduling and rendering to Minecraft and AsyncParticles. Keep custom GPU draws independent and batched.
8. For the reference pack, keep Polytone's separate `custom_particles_async` setting at its recorded value of off during the baseline. Check that the actual shader render pass is available before emitting into it. Test a disabled or failed pass and resource reloads so invisible effects cannot keep consuming work.

## Proposed user controls

The following settings are design proposals from the time of the first prototype. Version 0.1.0 has the settings file and the commands in [README.md](README.md); the processing modes below no longer exist.

| Particle Processing | Behaviour |
| --- | --- |
| Auto | Calibrate supported implementations, remember a stable choice and allow manual override. |
| GPU | Reconstruct particle trajectories and draw on the GPU. The client supplies terrain and spawn data. |
| Hybrid | Compute collisions on the client tick and interpolate and draw on the GPU. |
| CPU | Optional conventional Minecraft particle simulation, compatible with AsyncParticles when installed. Prototype only if needed. |

**Particle Density** is a separate proposed 25–200% slider with independent per-effect controls. Compare processing modes at the same requested and actual density. Never silently reduce density to win a benchmark. Define how higher settings interact with the current 4,096-grain cap and report any saturation.

**Auto selection** comes after measurements on both machines. Check device and backend capabilities, warm up each supported option and compare at equal load. Use client CPU time, frame consistency and GPU time when reliable timestamps are available. The current benchmark supplies no GPU timestamps. Include still and moving scenes. Store the preferred choice by hardware and graphics backend. Offer recalibration after significant changes to hardware, resolution, shaders or graphics settings. Keep the current mode when differences are within run-to-run variation. Avoid switching during a storm or constantly benchmarking in gameplay.

## Evidence so far

* [Isolated RTX 5090 results](TESTING.md) cover Vulkan and OpenGL, AsyncParticles 26.4.2.0 and an absent-mod control. GPU mode used less client tick time. Hybrid had similar or slightly shorter median frame intervals in the stationary scene. GPU and hybrid agreed on 322,601 endpoint and opacity comparisons in the OpenGL fixture. This does not predict full-pack frame pacing or Apple GPU performance.
* **Creative smoke test** completed with the 143 enabled profile jars and a test probe on Vulkan at 4K. [The test record](TESTING.md#creative-compatibility-smoke-test) distinguishes the jar count from Fabric's loaded mod count. Sustained performance, visual parity, active shaders and compatibility without the pack's fixes remain open.

## Test sequence

*Written for the first prototype. Where it names `/atmosphere bench`, `gpu`, `hybrid` or `natural`: the command is now `/atmosphere test` (dust off, on, on, off), and the storm always follows the weather. Use `/weather` in a test world to change it.*

1. **Establish a baseline.** Record the device, OS, renderer, actual framebuffer size, render and simulation distances, cap, VSync, shader, AsyncParticles configuration and pack versions. On the Mac record power mode and any resolution scaling. Use a copy of the same scene, camera and route. Check for duplicate dust emitters. Record an off run separately with the same frame-time capture tool used for the active modes.
2. **Compare stationary modes.** Face a wall, corner, fence and slabs outdoors. Keep the window active. Run `/atmosphere bench` several times. Each run uses GPU, hybrid, hybrid, GPU with identical seeds, 300 ticks per leg and the first 60 excluded. Save chat or `logs/latest.log`. Compare p50, p95 and p99 frame intervals, CPU tick p95, grain counts and sample counts within each device. Frame intervals cover the game and are not GPU timestamps. The command turns dust off at the end.
3. **Repeat in motion.** Use `/atmosphere gpu` and `/atmosphere hybrid` separately. Fly diagonally, reverse, turn past a wall, pass under a roof and cross narrow gaps and moving terrain. Check for dust indoors, sparse turns, streaks, flashes, tunnelling, abrupt fades and visible jumps when the grid shifts. Use `/atmosphere natural` to check clear weather, rain, thunder, biome transitions and leaving the Overworld. Use `/atmosphere off` to stop.
4. **Check rendering compatibility.** Compare shaders off with Complementary Unbound + Euphoria Patches and other target shaders where available. Check fog, glass, water, depth, transparency, lighting and night scenes. Test Atmospherics haze alongside dust. Check Sky Fade and Skyboxify separately if the sky or horizon changes. Keep other settings fixed within each pair.
5. **Repeat on the MacBook Air M5.** Include sustained runs after the machine warms up. Compare the two algorithms on each machine before drawing conclusions across devices. Record unsupported renderer or shader combinations explicitly.
6. **Choose defaults after measurements.** Keep manual selection. An optional automatic mode is a proposal. If a repeatable advantage appears, test short calibration runs at matched density, prefer stable frame pacing and retain a manual override. Avoid frequent switches and changes during a visible storm. If results are inconclusive, leave the choice manual.

### Release checks

Test every supported processing mode on both machines. On Windows include 4K and high-density stress tests on the RTX 5090. On the MacBook Air M5 record native Retina framebuffer dimensions, efficiency and sustained performance under thermal load. Cover OpenGL and Vulkan wherever supported. Report unavailable combinations separately. Include Sodium, Iris with shaders disabled, and Iris with the target Unbound EP configuration. Do not assume which mode will win.

For long sessions, record memory and allocation trends, frame-time spikes, render and particle tick errors, stale state and concurrency failures. Repeat reloads, teleports, mode changes and dimension transitions under load. Capture the off baseline, current Polytone reference where available, and replacement in the same scene. Save the build, settings, route, sample counts, visual observations, frame p50/p95/p99, CPU tick p95 and any available GPU timestamps. Separate initial loading costs from sustained play. Investigate regressions before enabling an effect by default.

## End sky motion reference

Use **Complementary Unbound r5.10.1 + Euphoria Patches 1.11.7** with the existing custom settings. The target is an original interpretation with animated nebulae, three star layers, twinkling and volumetric-looking light beams that works without requiring Iris or a shader pack. A still frame cannot show how these layers move relative to one another.

Record a continuous **45–60 second** F1 clip, ideally at **4K, 60 FPS**. Keep the shader settings and FOV consistent. The timings below allow a full minute.

| Time | Camera action | What to compare |
| --- | --- | --- |
| 0–10 s | Stand still facing the horizon. | Nebula drift, star twinkle and beam movement |
| 10–18 s | Slowly look straight up. | Horizon transition, star layers and zenith |
| 18–35 s | Slowly rotate 360°. | Continuity, seams and apparent depth |
| 35–52 s | Fly between outer islands. | Island silhouettes, fog, beam occlusion and motion |
| 52–60 s | Look down into the void. | Lower sky, contrast and fade |

Keep the settings file with the clip. Selected reference values from Creative's Unbound EP preset are recorded below to help reproduce the visual target. These are shader reference values, not Atmosphere defaults.

```properties
END_NEBULA=15
END_NEBULA_ANIMATION_SPEED=3.5
END_NEBULA_COLOR_2_INTENSITY=0.60
END_NEBULA_COVERAGE=3
END_NEBULA_GRAININESS=0.10
END_NEBULA_QUALITY=3
END_NEBULA_RESOLUTION=12
END_NEBULA_STAR_BRIGHTNESS=6
END_STAR_AMOUNT=2
END_STAR_BRIGHTNESS=0.25
END_STAR_SIZE=0.8
END_TWINKLING_STARS=5
END_BEAM_CENTER_ALT=-32
END_BEAM_DIRECTION_BIAS=100
END_BEAM_HEIGHT=0.80
END_BEAM_INTENSITY=0.80
END_BEAM_SCALE=5.0
END_PORTAL_BEAM=true
```

## Later work and open decisions

* **Particle rain and snow** come after sandstorm quality and performance are accepted. Prototype them separately. Verify roof and biome checks, wind, impacts, water and rain rings. Establish a single source for each weather effect to prevent duplicate precipitation with vanilla, shader packs or AsyncParticles. Re-run the compatibility matrix for weather itself.
* **Polytone migration** needs effect-by-effect comparisons of dust, ambient particles, ground impacts and Overworld, Nether and End haze. Compare against the existing pack at matching density and in flight. Preserve the existing pack until replacements are ready. Keep the independent mod usable without Polytone.
* **Sky comparison** should separate sky colour from vignette banding. Match camera and time, including 6,000 and 23,000 ticks. Record the active Atmosphere pack, CBBG sky and cloud precision, FXAA provider and vignette fix. The earlier Essential comparison had differences in these components. Check actual builds and settings before attributing the result to one effect.
* **End sky** should keep the End dark, with a smooth violet horizon, narrow light pillars, slowly shifting nebulae, shimmering stars, violet-magenta environmental lighting, matching distance fog and drifting End haze. Compare island silhouettes, the void and seams with and without shaders. Use Esperial End Sky and Better End Sky only as visual references. Keep third-party textures external.
* **Skyboxify scope** is limited to evaluating a native renderer for this original End sky. The custom End-only reference uses background, beam and star layers. These are separate from the three star layers in the Unbound EP motion reference. Select the End by dimension directly, avoid guessing from fog colours and prevent double rendering when another sky is active. General OptiFine skybox compatibility is outside the proposed scope.

For each new test, add the build, settings, scene, observations and remaining gaps to TESTING.md. Keep untested ideas separate from measured results.
