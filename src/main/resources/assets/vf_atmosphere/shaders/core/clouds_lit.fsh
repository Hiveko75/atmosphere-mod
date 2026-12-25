#version 330
#extension GL_ARB_separate_shader_objects : require

// Fluffy Fancy Clouds - Thinner by Water_puddle (MIT), ported to 26.4, with softer edges and sun and moon light added
// (include/fluffy_soft_edges.glsl, include/atmosphere_cloud_light.glsl). See LICENSE-Fluffy-Fancy-Clouds.txt.
// The 26.4 game's clouds.fsh has no OIT code.

#include <minecraft:fog.glsl>
#include <vf_atmosphere:fluffy_soft_edges.glsl>
#include <vf_atmosphere:atmosphere_cloud_light.glsl>

layout(location = 0) in float vertexDistance;
layout(location = 1) in vec4 vertexColor;
layout(location = 2) in vec3 Pos;
layout(location = 3) in vec3 PlayerPos;
layout(location = 4) flat in vec3 FaceNormal;
layout(location = 5) in float FaceY;
layout(location = 6) flat in float CloudsLeft;
layout(location = 7) flat in vec4 AtmosphereWeather;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 color = vertexColor;

    color = clamp(mix(color, FogColor, 0.5), 0.0, 0.9);

    color.a *= 1.0f - linear_fog_value(vertexDistance, 0, FogCloudsEnd);

    float fadeDirection = -10.0;
    float fadeIntensity = abs(PlayerPos.y / 40.0);

    float topFadeHeight = 1.0 - ((10.0 - Pos.y) / 10.0);
    float bottomFadeHeight = 1.0 - (Pos.y / 20.0);
    float fadeHeight = mix(topFadeHeight, bottomFadeHeight, clamp(fadeDirection, 0.2, 1.0));
    float fadeFinal = mix(1.0, fadeHeight, clamp(fadeIntensity, 0.0, 1.0));

    vec3 topColor = mix(vec3(1.3), FogColor.rgb, 0.25);
    vec3 bottomColor = mix(vec3(0.85, 0.9, 1.3), FogColor.rgb, 0.25);

    color.rgb *= mix(bottomColor, topColor, fadeFinal);
    color.a *= mix(1.0, 0.75, fadeFinal);
    color.a *= fluffySoftEdges(FaceNormal, FaceY, PlayerPos);

    color.rgb = atmosphereCloudLight(color.rgb, color.a, PlayerPos, AtmosphereWeather);
    color.a *= CloudsLeft; // clear weather in the desert and the badlands: faint clouds

    fragColor = color;
}
