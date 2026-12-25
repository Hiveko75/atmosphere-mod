#version 330
#extension GL_ARB_separate_shader_objects : require

// The game's own shader (26.3 and 26.4.1) with one addition: the End sky cube is recognised by its vertices.
// The game draws its whole textured interface with this shader too, so everything else has to stay as it is.

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec4 Color;

layout(location = 0) out vec2 texCoord0;
layout(location = 1) out vec4 vertexColor;

// SkyRenderer.buildEndSky: a cube from -100 to 100 around the camera, texture coordinates 0 or 16, colour #282828.
// No fog colour, texture size or biome is looked at, so other packs can change those.
bool end_veil_is_end_sky() {
    bvec3 corner = lessThan(abs(abs(Position) - 100.0), vec3(0.01));
    bvec2 repeat16 = lessThan(abs(abs(UV0 - 8.0) - 8.0), vec2(0.001));
    bvec4 tint = lessThan(abs(Color - vec4(vec3(40.0 / 255.0), 1.0)), vec4(0.002));
    return all(corner) && all(repeat16) && all(tint);
}

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    texCoord0 = UV0;
    vertexColor = Color;

    // An alpha below zero marks the End sky; the colour then carries the direction (vertex colours are never negative).
    // No new output: mods combine this file with fragment shaders of their own, and the other way round.
    if (end_veil_is_end_sky()) {
        vertexColor = vec4(Position * 0.01, -1.0);
    }
}
