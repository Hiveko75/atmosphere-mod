#version 330
#extension GL_ARB_separate_shader_objects : require

// The game's own shader (26.3 and 26.4.1) plus the End sky; see position_tex_color.vsh.

#include <minecraft:dynamictransforms.glsl>
#include <end_veil:clock.glsl>
#include <end_veil:sky.glsl>

uniform sampler2D Sampler0;

layout(location = 0) in vec2 texCoord0;
layout(location = 1) in vec4 vertexColor;

layout(location = 0) out vec4 fragColor;

void main() {
    if (vertexColor.a < -0.5) {
        // Sampler0 is not read: end_sky.png stays the game's, because portals and gateways are drawn with it.
        fragColor = vec4(end_veil_sky(vertexColor.rgb, end_veil_time()), 1.0) * ColorModulator;
        return;
    }

    vec4 color = texture(Sampler0, texCoord0) * vertexColor;
    if (color.a == 0.0) {
        discard;
    }
    fragColor = color * ColorModulator;
}
