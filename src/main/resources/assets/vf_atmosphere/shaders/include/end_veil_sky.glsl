#ifndef END_VEIL_SKY_GLSL
#define END_VEIL_SKY_GLSL

#include <vf_atmosphere:end_veil_tables.glsl>

// The tiles of the star lookup: a cube face is 1024 x 1024 places, a tile 32 x 32 of them, so a face has 32 x 32
// tiles and the sky 6144. EndVeilStars has the same numbers; tools/retile_end_veil.py writes tables for another size.
#define EV_TILE_SIZE 32.0
#define EV_TILES_ACROSS 32
#define EV_TILES 6144

// A table entry comes either from the tables in the shader or, with END_VEIL_STAR_TEXTURE, from a picture that holds
// the same numbers: one 32-bit entry in each pixel, 128 pixels in a row, the tile entries first, then the stars.
// Tables built into a shader for Vulkan are filled in again for every pixel unless the graphics driver removes that.
#ifdef END_VEIL_STAR_TEXTURE
uniform sampler2D Sampler0;

uint evEntry(int index) {
    uvec4 part = uvec4(texelFetch(Sampler0, ivec2(index & 127, index >> 7), 0) * 255.0 + 0.5);
    return part.r | (part.g << 8u) | (part.b << 16u) | (part.a << 24u);
}
#define EV_TILE_ENTRY(key) evEntry(key)
#define EV_STAR_ENTRY(index) evEntry(EV_TILES + (index))
#else
#define EV_TILE_ENTRY(key) EV_TILE[(key)>>2][(key)&3]
#define EV_STAR_ENTRY(index) EV_STARS[(index)>>2][(index)&3]
#endif

// Port of the original End Veil atlas generator. All offsets are zero at
// phase 0. Sample the sphere directly so no portal texture is replaced.
const float EV_TAU = 6.28318530718;
float evBell(float d) { return exp(-d*d); }

// Java int arithmetic in the generator wraps at 32 bits.
float evHash(ivec3 cell) {
    uvec3 p = uvec3(cell);
    uint h = p.x*0x62a9d9edu + p.y*0x9e3779b9u + p.z*0x2c1b3c6du;
    h = (h ^ (h >> 16u)) * 0x7feb352du;
    h = (h ^ (h >> 15u)) * 0x846ca68bu;
    h ^= h >> 16u;
    return float(int(h)) * (1.0 / 2147483648.0);
}
float evNoise(vec3 p) {
    ivec3 i = ivec3(floor(p));
    vec3 f = fract(p);
    f = f*f*(3.0-2.0*f);
    float a = mix(evHash(i),evHash(i+ivec3(1,0,0)),f.x);
    float b = mix(evHash(i+ivec3(0,1,0)),evHash(i+ivec3(1,1,0)),f.x);
    float c = mix(evHash(i+ivec3(0,0,1)),evHash(i+ivec3(1,0,1)),f.x);
    float d = mix(evHash(i+ivec3(0,1,1)),evHash(i+ivec3(1,1,1)),f.x);
    return mix(mix(a,b,f.y),mix(c,d,f.y),f.z);
}
float evFractal(vec3 p, int octaves) {
    float sum = 0.0, weight = 0.65;
    for (int i=0; i<octaves; ++i) {
        sum += weight * evNoise(p);
        p = vec3(1.63*p.x+1.24*p.z, 2.04*p.y, 1.63*p.z-1.24*p.x) + vec3(4.7,5.9,1.1);
        weight *= 0.54;
    }
    return sum;
}

// Circular paths close at 24,000 ticks. Integer rates give every star and
// pillar its own period, while keeping the still version at the original pose.
float evWave(float time, float turns, float seed) {
    float angle = EV_TAU * seed;
    return sin(EV_TAU * fract(time*turns) + angle) - sin(angle);
}
#ifdef END_VEIL_PACK_PILLARS
// The resource pack's pillars: thin, low, fixed in place, pulsing a little. Kept for tools/compare_end_veil.py,
// which compares everything else of this sky with the pack's shader pixel by pixel.
float evPillars(float az, float height, float time) {
    if (abs(height) >= 0.58) return 0.0;
    float light = 0.0;
    for (int i=0; i<EV_BEAMS.length(); ++i) {
        vec4 beam = EV_BEAMS[i];
        float a = az - beam.x;
        if (abs(a) > 0.23) continue;
        float pulse = evWave(time, 43.0+mod(float(i)*17.0,47.0), fract(float(i)*0.618034));
        float w = beam.y * (1.0 + 0.045*pulse);
        float halo = evBell(a/w) + 0.32*evBell(0.25*a/w);
        light += beam.w * (1.0+0.12*pulse) * halo * evBell((height+0.025)/beam.z);
    }
    return light;
}
#else
// The mod's beams (26 December 2026): no single pillars any more, but soft curtains of light around the horizon,
// after the look of the End beams of the shader pack Complementary Unbound (none of its code is here; that pack
// builds its beams as volumes in the world, this is a picture on the sky). Smooth noise around the horizon says
// where light stands and how strong; stronger light also stands taller. Three such curtains lie over each other,
// a broad one, a middle one and a fine one, each turning slowly around the sky at its own pace (the broad and the
// fine one way, the middle one the other) while its noise slowly changes, so the columns drift past each other,
// widen, narrow, grow and sink. The strongest light of the broad curtain ends 30 degrees above and below the
// horizon (sine 0.5), weaker light and the finer curtains sooner. Every motion is a whole number of turns in 24,000 ticks, so the sky closes without a jump when the
// clock starts over.
//   around: the direction along the ground (length 1); y: the sine of the height above the horizon;
//   scale: how fine the curtain is; reach: where its strongest light ends (sine); turns: its turns in 24,000 ticks.
float evCurtain(vec2 around, float y, float time, float scale, float reach, float turns, float seed) {
    float turn = EV_TAU*fract(time*turns);
    vec2 dir = vec2(cos(turn)*around.x - sin(turn)*around.y, sin(turn)*around.x + cos(turn)*around.y);
    float change = EV_TAU*(fract(time*3.0) + seed);
    vec3 p = vec3(dir.x*scale, 37.0*seed + 0.7*sin(change), dir.y*scale);
    float strength = smoothstep(-0.12, 0.48, evFractal(p, 2));
    strength *= strength;
    // A column is as long as its light is strong: the strongest ends at reach above and below the horizon.
    float end = reach*(0.4 + 0.6*strength);
    float fall = 1.0 - smoothstep(0.15*end, end, abs(y + 0.025));
    // Soft shafts up and down inside the light, so that it reads as columns and not as a smooth band.
    float shafts = 0.82 + 0.36*evNoise(vec3(dir.x*scale*2.2, 0.8*y + 11.0*seed + 0.5*cos(change), dir.y*scale*2.2));
    return strength * shafts * fall*fall;
}
float evPillars(float az, float height, float time) {
    if (abs(height + 0.025) >= 0.5) return 0.0;
    vec2 around = vec2(sin(az), cos(az));
    return 0.60*evCurtain(around, height, time, 3.0, 0.50, 1.0, 0.13)
         + 0.50*evCurtain(around, height, time, 4.5, 0.42, -1.0, 0.51)
         + 0.30*evCurtain(around, height, time, 6.5, 0.32, 2.0, 0.87);
}
#endif

vec3 evVeil(vec3 r, float time) {
    float y = r.y;
    float az = dot(r.xz,r.xz)>1e-12 ? atan(r.x,r.z) : 0.0;
    float theta = EV_TAU*time;
    vec2 slow = vec2(sin(theta),cos(theta)-1.0);
    vec2 fast = vec2(-sin(2.0*theta),cos(2.0*theta)-1.0);
    // The undulating band stays fixed. Its two dust fields drift independently.
    float warp = evFractal(r*vec3(3.0,4.0,3.0) + vec3(slow.x,slow.y,0.0)*0.12,5);
    float lace = evFractal(r*vec3(8.0,11.0,8.0)+vec3(warp,1.6*warp,0.0)
                           + vec3(fast.x,0.0,fast.y)*0.23,6);
    float grain = evFractal(29.0*r+vec3(0.0,lace,0.0)+vec3(0.0,slow.x,slow.y)*0.48,4);
    float horizon = evBell((y+0.065)/0.31);
    float under = 1.0/(1.0+exp(9.0*y));
    float distant = evBell((y+0.04)/0.087)*(0.78+0.18*sin(5.0*az+theta)+0.14*warp);
    float pillars = evPillars(az,y,time);
    float line = 0.41+0.23*sin(2.0*az+0.9)+0.075*cos(3.0*az);
    float d = y-line+0.102*warp+0.054*lace;
    float strength = (0.60+0.38*cos(3.0*az-1.1)+0.14*sin(7.0*az))*smoothstep(0.0,0.2,1.0-abs(y));
    float dust = max(0.0,0.64+0.68*lace+0.36*grain+0.36*warp);
    float rim = 0.64*evBell(d/0.079)+0.42*evBell((d-0.135)/0.05)+0.26*evBell((d+0.07)/0.23);
    float veil = strength*rim*dust*dust;
    float tint = 0.5+0.5*sin(az*3.0+warp*2.0+1.9);
    float wisps = evBell((y-0.24)/0.48)*(0.48+0.42*warp+0.14*grain);
    return vec3(12,6,26) + under*vec3(27,10,36) + horizon*vec3(57,19,76)
         + distant*vec3(24,10,24) + pillars*vec3(67,39,78) + wisps*vec3(20,8,36)
         + veil*vec3(46.0+59.0*tint,24.0+41.0*(1.0-tint),104.0);
}

// Inverse of EndVeil.face. Compute derivatives before choosing a face.
// Crossing a tile or a cube edge must not create an oversized footprint.
vec3 evStars(vec3 r, float pixel, float time) {
    vec3 a = abs(r);
    int face;
    vec2 uv;
    if (a.y >= a.x && a.y >= a.z) {
        face = r.y < 0.0 ? 0 : 1;
        uv = face==0 ? vec2(-r.z,r.x) : vec2(-r.z,-r.x);
    } else if (a.x >= a.z) {
        face = r.x>0.0 ? 2 : 4;
        uv = vec2(face==2 ? r.z : -r.z,-r.y);
    } else {
        face = r.z>0.0 ? 3 : 5;
        uv = vec2(face==3 ? -r.x : r.x,-r.y);
    }
    float major = max(a.x,max(a.y,a.z));
    vec2 pos = clamp((uv/major+1.0)*511.5,0.0,1023.0);
    ivec2 tile = ivec2(pos/EV_TILE_SIZE);
    int key = (face*EV_TILES_ACROSS+tile.y)*EV_TILES_ACROSS+tile.x;
    uint range = EV_TILE_ENTRY(key);
    int first = int(range & 0x00ffffffu);
    int count = int(range >> 24u);
    float footprint = pixel * 511.5 / (major*sqrt(major));
    vec3 result = vec3(0.0);
    for (int i=0; i<count; ++i) {
        uint star = EV_STAR_ENTRY(first+i);
        vec2 delta = abs(pos-vec2(star & 1023u,(star>>10u)&1023u));
        float side = max(delta.x,delta.y);
        if (side >= 5.0) continue;
        float b = float((star>>20u)&255u)/255.0;
        float hue = float(star>>28u)/15.0;
        // Three brightness groups, preserving the original glow and cross thresholds.
        float radius = 0.52+0.39*b;
        // Even when a pixel spans a tile margin the bounds stay ordered.
        float drawn = min(2.5,max(radius,0.70*footprint));
        float dist2 = dot(delta,delta);
        float glow = exp(-dist2/(drawn*drawn))*(radius*radius)/(drawn*drawn);
        if (b>0.86) glow += 0.23*exp(-dist2/(2.3*2.3));
        if (b>0.94) {
            float arm = max(0.5,0.65*footprint);
            glow += 0.38*exp(-dist2/(2.55*2.55))*evBell(min(delta.x,delta.y)/arm)*(0.5/arm);
        }
        float seed = fract(float((star^(star>>11u))&65535u)/65536.0);
        float rate = 150.0 + floor(251.0*fract(17.0*seed));
        float amplitude = b>0.94 ? 0.19 : b>0.86 ? 0.15 : 0.11;
        float pulse = 1.0+amplitude*evWave(time,rate,seed);
        result += vec3(0.72+0.28*hue,0.85-0.15*hue,1.0)*(28.0+182.0*b)
                * glow * pulse * (1.0-smoothstep(4.0,5.0,side));
    }
    return result;
}

// The End flash as light from behind the veil. flash points at the flash and is as long as the flash is
// strong (0 to 1); no flash, a zero vector, adds exactly nothing. The game draws the flash as a picture on top
// of the sky, which adds its colour times the strength squared; this adds the same amount of light, but lets
// the veil decide where it shows:
//   - the flash itself, with the falloff of the game's picture, held back where the veil is thick;
//   - the veil around it, over a wider area, brightened in its own colours and tinted by the flash.
// Where veil and light together would pass white, the light is held back smoothly, so nothing burns out.
// Stars are added afterwards, so they stay in front. Colours are on the veil's scale of 0 to 255.
const vec3 EV_FLASH_COLOR = vec3(123.0,91.0,147.0);   // the middle of the game's end_flash.png
const vec3 EV_EMPTY_SKY = vec3(12.0,6.0,26.0);        // evVeil where there is no veil at all
vec3 evFlash(vec3 ray, vec3 veil, vec3 flash) {
    float strength = dot(flash,flash);
    if (strength <= 0.0) return vec3(0.0);
    float chord = 2.0-2.0*dot(ray,flash*inversesqrt(strength));   // squared distance on the unit sphere
    float core = exp(-chord/0.0635);
    float halo = exp(-chord/0.36);
    vec3 lit = max(veil-EV_EMPTY_SKY,0.0);
    float thick = clamp(dot(lit,vec3(1.0/3.0))/70.0,0.0,1.0);
    vec3 light = strength*(core*(1.0-0.75*thick)*EV_FLASH_COLOR + halo*(1.6*lit + 0.35*thick*EV_FLASH_COLOR));
    // Never past white: the light keeps its colour and takes a growing share of the room the veil leaves.
    float most = max(light.r,max(light.g,light.b));
    float room = 255.0-max(veil.r,max(veil.g,veil.b));
    if (most <= 0.0 || room <= 0.0) return vec3(0.0);
    return light*(room*(1.0-exp(-most/room))/most);
}

vec3 end_veil_sky(vec3 direction, float time, vec3 flash) {
    vec3 ray = normalize(direction);
    float pixel = max(length(dFdx(ray)),length(dFdy(ray)));
    float phase = fract(time);
    float jitter = 0.45*evHash(ivec3(ray*8107.0));
    vec3 veil = evVeil(ray,phase);
    // The sum as it was before there was a flash, and the flash's light only added where there is a flash:
    // without one, every pixel is to the last bit what the resource pack's shader gives.
    vec3 sky = veil+evStars(ray,pixel,phase)+jitter;
    if (dot(flash,flash) > 0.0) sky += evFlash(ray,veil,flash);
    return clamp(sky/255.0,0.0,1.0);
}
#endif
