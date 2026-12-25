// These values are identical across each cloud face. Send one flat vector
// to the fragment shader so lighting still follows the exact viewing angle.
// Moon brightness: 1 at full moon, 0.5 at the quarters, 0 at new moon. A phase lasts one day (24000 ticks) and the
// eight phases start with the full moon, the same as the game's moon timeline and Polytone's g.moonBrightness().
// It used to travel in the cloud colour alpha next to the rain; the game blends that colour over time, and the
// blended values made the night clouds flash while rain started or stopped.
float atmosphereMoonBrightness() {
    float phase = floor(mod(PolyDayTime / 24000.0, 8.0));
    return abs(phase - 4.0) / 4.0;
}

vec4 atmosphereWeather(float alpha) {
    // The scale is explained in clouds.vsh. At full thunder the number can arrive as 200 or 201. Vanilla's 204 means unset.
    float code = alpha * 255.0;
    float rain = code <= 202.5 ? clamp((code - 64.0) / 134.0, 0.0, 1.0) : 0.0;
    vec2 sun = -vec2(cos(PolySunAngle), sin(PolySunAngle));
    return vec4(sun, atmosphereMoonBrightness(), 1.0 - clamp(rain * 2.0, 0.0, 1.0));
}
