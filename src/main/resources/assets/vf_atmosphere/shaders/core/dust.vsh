#version 330
#extension GL_ARB_separate_shader_objects : require

// Atmosphere: the dust in the air. One instance is one grain, drawn as a small square that faces the camera.
// A spawn is four vec4: place and age, speed and lifetime, colour and seed, light. Its grains fly straight with a
// slight fall, spread over a box around the spawn's path.

#include <minecraft:sample_lightmap.glsl>

layout(std140) uniform DustView {
    mat4 projection;
    mat4 viewRotation;
    vec4 originAndPartial;  // the packet's block minus the camera, and the part of the tick that has passed
    vec4 box;               // the box one spawn's grains are spread over
    ivec4 originBlock;      // the packet's block; w: the texel where the height map starts in DustData
    ivec4 kind;             // height of height value 0, 1 to hide grains under roofs, grains per spawn;
                            // w: the texel where this kind's spawns start in DustData
};

#ifdef ATMOSPHERE_RESIDENT_BUFFER
// One tick's spawns and height map in one buffer that stays on the graphics card. A texel is four 32-bit numbers;
// the floats are stored bit for bit, as the game's terrain shader reads its vertices.
uniform usamplerBuffer DustData;
vec4 grain(int index) { return uintBitsToFloat(texelFetch(DustData, kind.w + index)); }
uvec4 heightWords(int index) { return texelFetch(DustData, originBlock.w + index); }
#else
// The same, written anew on every frame: 256 spawns to a block, one draw call for each block.
layout(std140) uniform DustGrains { vec4 grains[1024]; };
layout(std140) uniform DustHeights { uvec4 heights[1024]; };
vec4 grain(int index) { return grains[index]; }
uvec4 heightWords(int index) { return heights[index]; }
#endif

uniform sampler2D Sampler2; // the game's light map

layout(location = 0) out float sphericalDistance;
layout(location = 1) out float cylindricalDistance;
layout(location = 2) out vec4 grainColor;

const float HALF_SIZE = 0.03125;    // half a pixel of a block texture
const float OPACITY = 0.85;
const float FALL = 0.00005;         // blocks per tick squared
const float NEAR_GONE = 1.0;        // closer to the camera than this, a grain is not drawn
const float NEAR_FULL = 3.0;        // from here on it is fully visible

float scatter(float seed, float n) {
    return fract(sin(seed * 12.9898 + n * 78.233) * 43758.5453);
}

void main() {
    // Until a grain is known to be visible, all four corners sit on one point outside the view.
    gl_Position = vec4(0.0, 0.0, 2.0, 1.0);
    sphericalDistance = 0.0;
    cylindricalDistance = 0.0;
    grainColor = vec4(0.0);

    int perSpawn = max(kind.z, 1);
    int spawn = gl_InstanceIndex / perSpawn;
    int piece = gl_InstanceIndex - spawn * perSpawn;
    vec4 place = grain(spawn * 4);
    vec4 flight = grain(spawn * 4 + 1);
    vec4 tint = grain(spawn * 4 + 2);
    vec4 light = grain(spawn * 4 + 3);

    float age = place.w + originAndPartial.w;
    float life = flight.w;
    if (life <= 0.0 || age >= life) {
        return;
    }

    vec3 centre = place.xyz + flight.xyz * age;
    centre.y -= FALL * age * age;
    float seed = tint.w + float(piece) * 0.618034;
    centre += (vec3(scatter(seed, 1.0), scatter(seed, 2.0), scatter(seed, 3.0)) - 0.5) * box.xyz;
    vec3 fromCamera = centre + originAndPartial.xyz;

    // Under a roof or below the ground: not drawn. The height map reaches 64 blocks from the camera.
    if (kind.y != 0 && abs(fromCamera.x) < 62.0 && abs(fromCamera.z) < 62.0) {
        ivec2 column = (originBlock.xz + ivec2(floor(centre.xz))) & 127;
        int index = column.x + 128 * column.y;
        uint word = heightWords(index >> 4)[(index >> 2) & 3];
        int top = kind.x + int((word >> uint((index & 3) * 8)) & 255u);
        if (float(originBlock.y) + centre.y < float(top)) {
            return;
        }
    }

    float done = age / life;
    float seen = smoothstep(0.0, 0.12, done) * (1.0 - smoothstep(0.7, 1.0, done));
    seen *= smoothstep(NEAR_GONE, NEAR_FULL, length(fromCamera));

    vec4 eye = viewRotation * vec4(fromCamera, 1.0);
    vec2 corner = vec2(gl_VertexIndex & 1, (gl_VertexIndex >> 1) & 1) * 2.0 - 1.0;
    eye.xy += corner * HALF_SIZE;
    gl_Position = projection * eye;

    sphericalDistance = length(fromCamera);
    cylindricalDistance = max(length(fromCamera.xz), abs(fromCamera.y));
    grainColor = vec4(tint.rgb * sample_lightmap(Sampler2, ivec2(light.yz)).rgb, OPACITY * seen);
}
