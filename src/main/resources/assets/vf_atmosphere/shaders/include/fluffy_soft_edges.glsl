// Softer cloud edges for Fluffy Fancy Clouds, without a post effect and without Polytone.
// The game only draws the outer walls of a cloud where the neighbouring cell is empty, so the walls are the cloud's
// outline seen from the side. They fade towards their top and bottom edges and when seen almost edge-on.
// Top and bottom faces are left alone: the shader cannot know where a cloud ends on them.

#ifndef FLUFFY_SOFT_EDGES_GLSL
#define FLUFFY_SOFT_EDGES_GLSL

const float SOFT_GRAZING = 0.8;  // how much of a wall disappears when seen edge-on (0 = none)
const float SOFT_VERTICAL = 0.0; // how much a wall fades at its top and bottom edge (0 = none; was 0.6, off since
                                 // 12 Dec: the walls must meet the bottom and top faces in the same colour)
const float SOFT_BAND = 0.35;    // share of the wall's height over which it fades in, from each edge

// faceNormal: the face's direction (flat); faceY: 0 at the bottom, 1 at the top of the face (interpolated);
// toCloud: position relative to the camera. Returns the factor for the alpha.
float fluffySoftEdges(vec3 faceNormal, float faceY, vec3 toCloud) {
    if (abs(faceNormal.y) > 0.5) {
        return 1.0;
    }
    float facing = abs(dot(faceNormal, normalize(toCloud)));
    float grazing = mix(1.0 - SOFT_GRAZING, 1.0, smoothstep(0.0, 0.35, facing));
    float h = clamp(faceY, 0.0, 1.0);
    float band = smoothstep(0.0, SOFT_BAND, h) * smoothstep(0.0, SOFT_BAND, 1.0 - h);
    float vertical = mix(1.0 - SOFT_VERTICAL, 1.0, band);
    return grazing * vertical;
}

// Face directions in the order the game stores them: bottom, top, north, south, west, east.
vec3 fluffyFaceNormal(int direction) {
    const vec3[] normals = vec3[](
        vec3(0.0, -1.0, 0.0),
        vec3(0.0, 1.0, 0.0),
        vec3(0.0, 0.0, -1.0),
        vec3(0.0, 0.0, 1.0),
        vec3(-1.0, 0.0, 0.0),
        vec3(1.0, 0.0, 0.0)
    );
    return normals[direction];
}

#endif
