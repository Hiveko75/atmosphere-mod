#version 330
#extension GL_ARB_separate_shader_objects : require

// Atmosphere: the dust in the air (see dust.vsh). A plain square in the grain's colour, faded into the game's fog.

#include <minecraft:fog.glsl>

layout(location = 0) in float sphericalDistance;
layout(location = 1) in float cylindricalDistance;
layout(location = 2) in vec4 grainColor;

layout(location = 0) out vec4 fragColor;

void main() {
    if (grainColor.a < 0.004) {
        discard;
    }
    fragColor = apply_fog(grainColor, sphericalDistance, cylindricalDistance, FogEnvironmentalStart,
            FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
