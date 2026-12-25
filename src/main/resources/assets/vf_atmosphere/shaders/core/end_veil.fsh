#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:globals.glsl>
#include <vf_atmosphere:end_veil_sky.glsl>

layout(location = 0) in vec3 skyDirection;
layout(location = 0) out vec4 fragColor;

void main() {
    // Same vanilla GameTime (normalized 24,000-tick phase) and ColorModulator as the animated resource pack.
    // The vanilla draw still binds its Sampler0, but the procedural sky does not sample the portal texture.
    fragColor = vec4(end_veil_sky(skyDirection, GameTime), 1.0) * ColorModulator;
}
