#version 330
#extension GL_ARB_separate_shader_objects : require

// Fluffy Fancy Clouds - Thinner by Water_puddle (MIT), ported to 26.3. See LICENSE-Fluffy-Fancy-Clouds.txt.

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <vf_atmosphere:atmosphere_globals.glsl>
#include <vf_atmosphere:atmosphere_weather.glsl>
#include <vf_atmosphere:fluffy_soft_edges.glsl>

const int FLAG_MASK_DIR = 7;
const int FLAG_INSIDE_FACE = 1 << 4;
const int FLAG_USE_TOP_COLOR = 1 << 5;
const int FLAG_EXTRA_Z = 1 << 6;
const int FLAG_EXTRA_X = 1 << 7;

layout(std140) uniform CloudInfo {
    vec4 CloudColor;
    vec3 CloudOffset;
    vec3 CellSize;
};

uniform isamplerBuffer CloudFaces;

layout(location = 0) out float vertexDistance;
layout(location = 1) out vec4 vertexColor;
layout(location = 2) out vec3 Pos;
layout(location = 3) out vec3 PlayerPos;
layout(location = 4) flat out vec3 FaceNormal;
layout(location = 5) out float FaceY;
layout(location = 6) flat out float CloudsLeft; // how much of the clouds is left (0 to 1)
layout(location = 7) flat out vec4 AtmosphereWeather;

// Same cube vertex table as vanilla 26.3 (packed bits instead of a const array)
const int packedX = 0xF03CC3;
const int packedY = 0x6666F0;
const int packedZ = 0xC3F066;

vec3 vertex(int index) {
    vec3 pos = vec3(0);
    pos.x = float((packedX >> index) & 1);
    pos.y = float((packedY >> index) & 1);
    pos.z = float((packedZ >> index) & 1);
    return pos;
}

const vec4[] faceColors = vec4[](
    // Bottom face
    vec4(0.7, 0.7, 0.7, 0.8),
    // Top face
    vec4(1.0, 1.0, 1.0, 0.8),
    // North face
    vec4(0.8, 0.8, 0.8, 0.8),
    // South face
    vec4(0.8, 0.8, 0.8, 0.8),
    // West face
    vec4(0.9, 0.9, 0.9, 0.8),
    // East face
    vec4(0.9, 0.9, 0.9, 0.8)
);

void main() {
    int quadVertex = gl_VertexIndex % 4;
    int index = (gl_VertexIndex / 4) * 3;

    int cellX = texelFetch(CloudFaces, index).r;
    int cellZ = texelFetch(CloudFaces, index + 1).r;
    int dirAndFlags = texelFetch(CloudFaces, index + 2).r;
    int direction = dirAndFlags & FLAG_MASK_DIR;
    bool isInsideFace = (dirAndFlags & FLAG_INSIDE_FACE) == FLAG_INSIDE_FACE;
    bool useTopColor = (dirAndFlags & FLAG_USE_TOP_COLOR) == FLAG_USE_TOP_COLOR;
    cellX = (cellX << 1) | ((dirAndFlags & FLAG_EXTRA_X) >> 7);
    cellZ = (cellZ << 1) | ((dirAndFlags & FLAG_EXTRA_Z) >> 6);
    vec3 faceVertex = vertex((direction * 4) + (isInsideFace ? 3 - quadVertex : quadVertex));

    vec3 realCellSize = CellSize;
    realCellSize.y *= 1.0; // 1 is vanilla thickness
    vec3 pos = (faceVertex * realCellSize) + (vec3(cellX, 0, cellZ) * realCellSize) + CloudOffset;
    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);

    vertexDistance = fog_spherical_distance(pos);
    // Side faces run smoothly from the bottom face colour at their lower edge to the top face colour at their upper
    // edge, so the sides join the bottom and the top without a step.
    vec4 faceColor = faceColors[direction];
    if (useTopColor) {
        faceColor = faceColors[1];
    } else if (direction >= 2) {
        faceColor = mix(faceColors[0], faceColors[1], faceVertex.y);
    }
    AtmosphereWeather = atmosphereWeather(CloudColor.a);
    // The biome files put one number into the alpha of the cloud colour. It holds two things, one after the other, so
    // that every value the game blends between two biomes or two moments is a valid one too:
    //    up to 4   no clouds
    //   19         clear weather in the desert and the badlands: a quarter of the clouds' opacity is left (17 to 19
    //              arrive, 23 to 27 %)
    //    4 to 60   the clouds fade in; still no rain
    //   64         clear weather everywhere else
    //   64 to 200  rain: 132 full rain, 200 full thunder (read in include/atmosphere_weather.glsl)
    // The gaps leave room for the whole steps the game stores a colour in. Above 202.5 it is not set (the game's own
    // 0.8 is 204, also without Polytone): all clouds. It is never 0, because then the game draws no clouds at all and
    // the ones of a shader pack would go out from one moment to the next.
    float cloudNumber = CloudColor.a * 255.0;
    CloudsLeft = cloudNumber <= 202.5 ? clamp((cloudNumber - 4.0) / 56.0, 0.0, 1.0) : 1.0;
    if (CloudsLeft <= 0.0) {
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0); // nothing to draw: every corner outside the picture
    }
    vec4 cloudColor = vec4(CloudColor.rgb, 0.9);
    vertexColor = faceColor * cloudColor;
    vertexColor = (vertexColor * 0.5) + (cloudColor * 0.5);

    PlayerPos = pos;
    Pos = vec3(faceVertex * realCellSize) + (vec3(cellX, 0, cellZ) * realCellSize);
    FaceNormal = fluffyFaceNormal(direction);
    FaceY = faceVertex.y;
}
