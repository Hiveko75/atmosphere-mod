#version 330
#extension GL_ARB_separate_shader_objects : require

// Atmosphere: the haze puffs (see haze.vsh). The picture times the puff's colour and strength, faded into the
// game's fog. The puffs are added onto what is there (colour x alpha), so a pixel whose alpha is under half a
// step of 8-bit colour adds nothing and is left out.

#include <minecraft:fog.glsl>

uniform sampler2D Sampler0;

layout(location = 0) in float sphericalDistance;
layout(location = 1) in float cylindricalDistance;
layout(location = 2) in vec2 texCoord;
layout(location = 3) in vec4 puffColor;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 colour = texture(Sampler0, texCoord) * puffColor;
    if (colour.a < 0.5 / 255.0) {
        discard;
    }
    fragColor = apply_fog(colour, sphericalDistance, cylindricalDistance, FogEnvironmentalStart,
            FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
