#ifndef END_VEIL_CLOCK_GLSL
#define END_VEIL_CLOCK_GLSL

#include <minecraft:globals.glsl>

// 0 to 1 in 24000 ticks (20 minutes), then from 0 again.
//
// The game refuses a pipeline whose shader uses a uniform that the pipeline does not declare. Its own pipelines with
// position_tex_color declare Globals; those of UniversalCraft, Essential's interface library, do not. With Essential
// installed, Fabric API therefore loads no_clock/ from this pack, where this file has no uniform and the sky stands
// still.
float end_veil_time() {
    return GameTime;
}

#endif
