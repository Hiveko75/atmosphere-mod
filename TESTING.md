# Sandstorm prototype 0.1.0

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

The optional `tools/CheckGpu.java` test uses OpenGL transform feedback. Compile it after the main build with `build/classes`, `build/tests`, LWJGL core, GLFW and OpenGL 3.4.1 on the classpath. Run `vf.atmosphere.CheckGpu` with those dependencies, its output directory and platform native jars. On macOS use the JVM first-thread flag. It adapts the built-in vertex indices to desktop GL naming and exposes two additional outputs from the original shader. It compared 322,601 endpoint pairs and opacity values to hybrid results exactly on the RTX 5090, including changes to grid origin and obstacles.

## Next checks

Repeat the in-game benchmark on the MacBook and in a representative modpack world. Record actual resolution and caps. Check diagonal flight through a shelter, changes to narrow collision shapes, dimension changes, shader pack interactions and sustained frame times. There is no automatic mode selection yet. These tests establish compatibility for the configurations above only.
