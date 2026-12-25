// Atmosphere: sun and moon light on the game's clouds.
// Used by core/clouds.fsh (26.3) and core/rendertype_clouds.fsh (26.2, 26.1.2) after the Fluffy Fancy Clouds colours.
// Needs Polytone: it fills PolyGlobals (sun angle, day time) every frame, and its biome files put the rain value into
// the alpha of the cloud colour (decoded in the vertex shader).

#ifndef ATMOSPHERE_CLOUD_LIGHT_GLSL
#define ATMOSPHERE_CLOUD_LIGHT_GLSL

// Strength of each part; change these to tune the look.
// Sunlight is added to the clouds towards the sun. By day: a strong light right in front of the sun with a very
// small halo (CORE, the higher SUN_CORE_FOCUS the smaller) and a weak wide glow (HALO). While the sun is at the
// horizon the LOW values are used instead: a wide, strong, warm glow (the look of 12 Dec 17:58 at 23200); between the
// horizon and about 13 degrees up the two are blended. The added light stops where the cloud has come SUN_CLOUD_MAX
// of the way from its own colour to white, so a cloud in front of the sun glows but does not turn as white as the
// sun and keeps its outline. The sun itself may shine through a cloud, as the moon does.
// By day that limit leaves almost nothing: a day cloud is light blue with its blue already full, so the added light
// only makes it a paler blue (220/241/255 on screen at 18:51 on 12 Dec, against 255/237/218 at sunrise). So once the
// sun is clear of the horizon, a cloud around it turns towards SUN_FRONT_COLOUR, a slightly warm white. Nothing of
// this below about 1.7 degrees, all of it from about 7 degrees.
const float SUN_CORE = 0.7;            // by day, right in front of the sun
const float SUN_CORE_FOCUS = 80.0;     // by day: half strength about 7.5 degrees from the sun (24 = about 14 degrees)
const float SUN_HALO = 0.18;           // by day, wide glow
// By day the round light around the sun is this warm white alone, fading from the sun outwards the way the moon's
// light does (powers of the angle, no flat part): SUN_FRONT is how far a cloud right at the sun turns to
// SUN_FRONT_COLOUR, a narrower part (SUN_FRONT_FOCUS) joined with a wide one (SUN_FRONT_HALO, SUN_FRONT_HALO_FOCUS;
// a lower FOCUS = wider). 17 Dec (Hiveko: start at least 30 % weaker, 50 % bigger, weaker from the centre to the
// edge): a cloud red channel, from its own colour to white, 0.65 of the way at the sun's edge (was 0.96), 0.50 at
// 20 degrees, 0.29 at 40, 0.15 at 60 (was 0.56, 0.23, 0.04). Until 17 Dec: SUN_FRONT 1 with focus 80,
// halo 0.40 with focus 6, and the day core added on top up to SUN_CLOUD_MAX, which made a flat white disc.
const float SUN_FRONT = 0.62;
const float SUN_FRONT_FOCUS = 10.0;
const vec3 SUN_FRONT_COLOUR = vec3(1.0, 0.985, 0.92);
const float SUN_FRONT_HALO = 0.6;
const float SUN_FRONT_HALO_FOCUS = 1.3;
// By day only this share of the core and halo light above is added (the warm white does the rest). While the sun
// is low all of it is added.
const float SUN_DAY_ADD = 0.05;
const float SUN_INNER = 0.6;            // the square in front of the sun: how far the cloud turns to its colour
const float SUN_INNER_SIZE = 0.07;     // half its width, as a tangent; the sun on screen is about 0.08 (20:20 screenshot)
const vec3 SUN_INNER_COLOUR = vec3(1.0, 0.98, 0.90);     // by day
const vec3 SUN_INNER_LOW_COLOUR = vec3(1.0, 0.90, 0.76); // sun at the horizon
const float SUN_LOW_CORE = 0.9;        // sun at the horizon
const float SUN_LOW_HALO = 0.39;       // sun at the horizon, wide glow
const float SUN_SHINE_THROUGH = 0.18;  // while the sun is low: how much thinner the clouds get towards it
const float SUN_CLOUD_MAX = 0.65;      // 1 = clouds may turn pure white in front of the sun (as at 15:58)
// By day a cloud is drawn over a bright sky, so light added to its colour hardly shows where the cloud is thin: the
// screen gets at most its opacity of it. The day glow therefore also lifts the opacity, in the same shape as the
// light (sunFront): this share of the way to opaque where sunFront is 1, so at the sun about 0.62 of it. On screen
// (a light day cloud over the plains sky, red channel): 212 at the sun, 199 at 20 degrees, 179 at 40, 168 at 60,
// against 159 far from the sun. Until 17 Dec the clouds got thinner towards the sun by day as well, which took the
// light away again (173 at the sun, 180 at 12 degrees, 169 at 40), and a hard cover made them opaque right around
// the sun (round, later square; both left a visible edge).
const float SUN_GLOW_OPACITY = 1.0;
const float MOON_CORE = 0.55;
const float MOON_HALO = 0.14;
const float MOON_SHINE_THROUGH = 0.18; // how much thinner the clouds get towards the moon
const float NEW_MOON_NIGHT = 0.65; // night cloud brightness at new moon (1 = unchanged)
const float FULL_MOON_NIGHT = 1.35; // night cloud brightness at full moon
const float FULL_MOON_LIFT = 0.035; // moonlight added to every night cloud at full moon
// Sunset tint: while the sun is near the horizon, clouds low in the view take on the fog colour in every
// direction (0 = off). The fog colour is the pack's own, with its red phase at sunrise and sunset.
const float SUNSET_TINT = 0.0;

// rgb: cloud colour after the Fluffy Fancy Clouds steps; alpha: its opacity; toCloud: position relative to the
// camera (the vertex shader's pos before the view matrix).
vec3 atmosphereCloudLight(vec3 rgb, inout float alpha, vec3 toCloud, vec4 weather) {
    vec3 view = normalize(toCloud);
    vec3 sunDir = vec3(weather.xy, 0.0);
    vec3 moonDir = -sunDir; // the Overworld moon stands opposite the sun

    float clear = weather.w;
    float sunUp = smoothstep(-0.10, 0.06, sunDir.y);
    float moonUp = smoothstep(-0.10, 0.06, moonDir.y);
    float night = 1.0 - smoothstep(-0.22, 0.04, sunDir.y);
    float moon = weather.z;

    float towardsSun = max(dot(view, sunDir), 0.0);
    // The game's sun is a square: its edges run along the world Z axis and along the sun's path. sunSquare is the
    // larger of the two angles (as tangents) along those edges, so a limit on it gives a square the shape of the sun.
    vec3 sunEdgeA = vec3(0.0, 0.0, 1.0);
    vec3 sunEdgeB = normalize(cross(sunDir, sunEdgeA));
    float sunSquare = max(abs(dot(view, sunEdgeA)), abs(dot(view, sunEdgeB))) / max(dot(view, sunDir), 1.0e-4);
        float towardsMoon = max(dot(view, moonDir), 0.0);

    // 1 while the sun is within a few degrees of the horizon, 0 when it is about 20 degrees up or down.
    float lowSun = 1.0 - smoothstep(0.05, 0.35, abs(sunDir.y));
    // The same for the shape of the sun glow, gone sooner: 1 up to about 3 degrees, 0 from about 13 degrees.
    float sunLow = 1.0 - smoothstep(0.06, 0.22, abs(sunDir.y));
    float sunGlow = (mix(SUN_CORE, SUN_LOW_CORE, sunLow) * pow(towardsSun, mix(SUN_CORE_FOCUS, 24.0, sunLow))
            + mix(SUN_HALO, SUN_LOW_HALO, sunLow) * pow(towardsSun, mix(4.0, 3.0, sunLow))) * sunUp * clear;
    float moonGlow = (MOON_CORE * pow(towardsMoon, 32.0) + MOON_HALO * pow(towardsMoon, 6.0))
            * moonUp * clear * moon;

    // Warm light while the sun is low, nearly white when it is high.
    vec3 sunTint = mix(vec3(1.0, 0.60, 0.32), vec3(1.0, 0.97, 0.90), smoothstep(0.0, 0.35, sunDir.y));
    vec3 moonTint = vec3(0.72, 0.80, 1.0);

    // Night clouds follow the moon phase: darker at new moon, lighter at full moon.
    rgb *= mix(1.0, mix(NEW_MOON_NIGHT, FULL_MOON_NIGHT, moon), night);
    rgb += moonTint * FULL_MOON_LIFT * moon * night * clear;

    // The most sunlight this cloud takes: the amount that lifts its last colour channel SUN_CLOUD_MAX of the way to
    // white.
    vec3 sunRoom = SUN_CLOUD_MAX * max(vec3(1.0) - rgb, vec3(0.0)) / sunTint;
    float sunMost = max(sunRoom.r, max(sunRoom.g, sunRoom.b));
    rgb += sunTint * min(sunGlow * mix(SUN_DAY_ADD, 1.0, sunLow), sunMost) + moonTint * moonGlow;
    // By day: the cloud right in front of the sun turns to a warm white (see SUN_FRONT above).
    // Only as far as the day shape of the glow is used (1 - sunLow): while the sun is low the warm horizon glow is
    // already strong, and the two together washed out the clouds at sunset.
    // The small core and the wide halo are joined so that the light only ever gets weaker away from the sun.
    float sunFront = SUN_FRONT * (1.0 - (1.0 - pow(towardsSun, SUN_FRONT_FOCUS))
            * (1.0 - SUN_FRONT_HALO * pow(towardsSun, SUN_FRONT_HALO_FOCUS)))
            * smoothstep(0.03, 0.12, sunDir.y) * (1.0 - sunLow) * clear;
    rgb = mix(rgb, SUN_FRONT_COLOUR, sunFront);
    // Only the innermost part, the size of the sun, is square and a little more yellow, as the game's sun is in
    // the open sky; everything around it stays round.
    vec3 innerColour = mix(SUN_INNER_LOW_COLOUR, SUN_INNER_COLOUR, smoothstep(0.0, 0.35, sunDir.y));
    float sunInner = SUN_INNER * (1.0 - smoothstep(SUN_INNER_SIZE * 0.5, SUN_INNER_SIZE * 1.6, sunSquare))
            * step(0.0, dot(view, sunDir)) * sunUp * clear;
    rgb = mix(rgb, innerColour, sunInner);

    // Sunset tint: strongest while the sun is low (lowSun) and for clouds at the horizon, fading quickly upwards.
    float horizon = pow(1.0 - abs(view.y), 4.0);
    float tint = SUNSET_TINT * lowSun * horizon * clear;
    rgb += FogColor.rgb * tint;
    alpha = min(1.0, alpha + 0.25 * tint);
    alpha *= 1.0 - SUN_SHINE_THROUGH * clamp(sunGlow, 0.0, 1.0) * sunLow - MOON_SHINE_THROUGH * clamp(moonGlow, 0.0, 1.0);
    // By day the glow also lifts the opacity (see SUN_GLOW_OPACITY). Clouds that the fog has already faded (far away)
    // are lifted less, so they still fade into the distance.
    alpha += (1.0 - alpha) * SUN_GLOW_OPACITY * sunFront * clamp(alpha * 2.5, 0.0, 1.0);
    return rgb;
}

#endif
