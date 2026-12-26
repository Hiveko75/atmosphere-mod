#version 330
#extension GL_ARB_separate_shader_objects : require

// Atmosphere: the haze puffs of the Nether, the End and the Overworld. One instance is one puff, drawn as a
// square that faces the camera and slowly turns. A puff is four vec4: place and age, speed and size, colour and
// biome number, light and shape. Its strength is worked out for every frame:
// - it fades in over the first 10 ticks and out over the last 40 of its life;
// - it fades out close to you (by the distance along x plus the distance along z) and far away (by the square of
//   the flat distance, up to a limit per biome);
// - it is not drawn when the height difference to you reaches the biome's limit, or closer than 3 blocks.
// Biome numbers: 0 nether wastes, 1 crimson forest, 2 warped forest, 3 soul sand valley, 4 basalt deltas,
// 5 the End, 6 pale garden, 7 swamp, 8 mangrove swamp, 9 sulfur caves, 10 ice caves.

#include <minecraft:sample_lightmap.glsl>

layout(std140) uniform HazeView {
    mat4 projection;
    mat4 viewRotation;
    vec4 originAndPartial;  // the packet's block minus the camera, and the part of the tick that has passed
};

#ifdef ATMOSPHERE_RESIDENT_BUFFER
// One tick's puffs in a buffer that stays on the graphics card. A texel is four 32-bit numbers; the floats are
// stored bit for bit, as the game's terrain shader reads its vertices.
uniform usamplerBuffer HazeData;
vec4 puff(int index) { return uintBitsToFloat(texelFetch(HazeData, index)); }
#else
// The same, written anew on every frame: 256 puffs to a block, one draw call for each block.
layout(std140) uniform HazePuffs { vec4 puffs[1024]; };
vec4 puff(int index) { return puffs[index]; }
#endif

uniform sampler2D Sampler2; // the game's light map

layout(location = 0) out float sphericalDistance;
layout(location = 1) out float cylindricalDistance;
layout(location = 2) out vec2 texCoord;
layout(location = 3) out vec4 puffColor;

const float RISE = 10.0;       // ticks to full strength
const float FALL = 40.0;       // last ticks of the life, fading out
const float NEAR_GONE = 3.0;   // closer to the camera than this, a puff is not drawn
const float NEAR_FULL = 6.0;   // from here on it is fully visible
// The part of haze.png (512 x 512) that has any alpha: columns 49 to 451, rows 63 to 450. Only that part is drawn.
const vec2 UV_MIN = vec2(49.0, 63.0) / 512.0;
const vec2 UV_MAX = vec2(452.0, 451.0) / 512.0;

void main() {
    // Until a puff is known to be visible, all four corners sit on one point outside the view.
    gl_Position = vec4(0.0, 0.0, 2.0, 1.0);
    sphericalDistance = 0.0;
    cylindricalDistance = 0.0;
    texCoord = vec2(0.0);
    puffColor = vec4(0.0);

    vec4 place = puff(gl_InstanceIndex * 4);
    vec4 flight = puff(gl_InstanceIndex * 4 + 1);
    vec4 tint = puff(gl_InstanceIndex * 4 + 2);
    vec4 shape = puff(gl_InstanceIndex * 4 + 3);

    float life = shape.w;
    float age = place.w + originAndPartial.w;
    if (life <= 0.0 || age >= life) {
        return;
    }

    // Per biome: strength factor, near distance, far limit (squared), height limit, base strength.
    int biome = int(tint.w + 0.5);
    float factor = 1.6024;
    float nearRange = 10.0;
    float farLimit = 15625.0;
    float heightLimit = 150.0;
    float base = 0.16;
    if (biome == 0) { base *= 1.80; }
    else if (biome == 1) { factor = 1.4005; base *= 1.667; }
    else if (biome == 2) { factor = 1.0; nearRange = 1.5163; farLimit = 156.25; heightLimit = 15.0; base *= 1.25; }
    else if (biome == 3) { factor = 1.3522; base *= 1.54; }
    else if (biome == 4) { factor = 1.4033; farLimit = 8445.64; heightLimit = 110.28; base *= 1.20; }
    else if (biome == 5) { factor = 2.0; base = 0.18; }
    else if (biome == 6) { factor = 1.7; heightLimit = 40.0; base *= 1.30; }
    else if (biome == 7) { factor = 1.0; heightLimit = 40.0; base *= 1.40; }
    else if (biome == 8) { factor = 1.0; heightLimit = 40.0; base *= 1.23; }
    else { factor = 1.0; heightLimit = 40.0; }

    vec3 fromCamera = place.xyz + flight.xyz * age + originAndPartial.xyz;
    float range = length(fromCamera);
    if (abs(fromCamera.y) >= heightLimit || range < NEAR_GONE) {
        return;
    }

    float close = exp(-2.0 * (abs(fromCamera.x) + abs(fromCamera.z)) / nearRange);
    float flat2 = fromCamera.x * fromCamera.x + fromCamera.z * fromCamera.z;
    float away = flat2 <= farLimit ? (farLimit - flat2) / (farLimit - 1.0) : 0.0;
    float envelope = smoothstep(0.0, RISE, age) * clamp((life - age) / FALL, 0.0, 1.0);
    float strength = clamp((1.0 - close) / (1.0 + close) * away * base * envelope * factor, 0.0, 1.0)
            * smoothstep(NEAR_GONE, NEAR_FULL, range);
    // The picture's strongest alpha is 49 of 255: below this strength no pixel would pass the test in haze.fsh.
    if (strength < 0.01) {
        return;
    }

    // The corner within the full picture, from -1 to 1, turned by the puff's roll: 0.001 at the start and 0.001
    // more each tick.
    vec2 corner = vec2(gl_VertexIndex & 1, (gl_VertexIndex >> 1) & 1);
    vec2 uv = mix(UV_MIN, UV_MAX, vec2(corner.x, 1.0 - corner.y));
    vec2 offset = vec2(uv.x * 2.0 - 1.0, 1.0 - uv.y * 2.0);
    float roll = 0.001 + 0.001 * age;
    float c = cos(roll);
    float s = sin(roll);
    vec2 turned = vec2(offset.x * c - offset.y * s, offset.x * s + offset.y * c);

    vec4 eye = viewRotation * vec4(fromCamera, 1.0);
    eye.xy += vec2(turned.x, turned.y * shape.z) * flight.w;
    gl_Position = projection * eye;

    vec3 corner3 = (transpose(mat3(viewRotation)) * eye.xyz);
    sphericalDistance = length(corner3);
    cylindricalDistance = max(length(corner3.xz), abs(corner3.y));
    texCoord = uv;
    puffColor = vec4(tint.rgb * sample_lightmap(Sampler2, ivec2(shape.xy)).rgb, strength);
}
