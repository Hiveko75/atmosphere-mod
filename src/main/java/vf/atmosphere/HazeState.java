package vf.atmosphere;

/**
 * What the haze ring and the horizon cover look like right now. The values follow their targets a
 * little at a time, so the ring changes colour and height smoothly when the camera enters another
 * biome, when day turns to night and when the camera goes under water.
 */
public final class HazeState {
    /** Seconds for the ring to get most of the way (63 %) to a new biome's haze. */
    private static final float RING_SECONDS = 2.5f;
    /** The same for the horizon cover rising and sinking (under water, below the world). */
    private static final float COVER_SECONDS = 0.35f;

    public float r, g, b;
    public float strength;
    public float bottom = -6f, middle = 0f, top = 10f;
    /** Horizon cover: clear above {@code coverStart}, solid from {@code coverEnd} down (degrees). */
    public float coverStart = -1f, coverEnd = -8f;
    private boolean ringSet;
    private boolean coverSet;

    /**
     * @param look     the haze of the biome the camera is in, or null for none
     * @param day      1 by day, 0 at night
     * @param fogR     the game's fog colour, for hazes without a colour of their own
     * @param seconds  time since the last call
     */
    public void ring(HazeSettings.Look look, float day, float fogR, float fogG, float fogB, float seconds) {
        ring(look, day, fogR, fogG, fogB, seconds, -1, 0f, 0f, 0f);
    }

    /**
     * As above, and the whole ring turned towards {@code violetColor} (-1 for none) by {@code violet}
     * (0 to 1; it is fully that colour from about three quarters on). {@code rain} (0 to 1) turns the ring
     * towards the look's rain colour and holds the violet back;
     * {@code thunder} (0 to 1) then turns it towards the thunder colour. By night, while it rains or
     * thunders, the result turns to the look's rainy and stormy night colours; a look without them is
     * darkened by its weather night darkening.
     */
    public void ring(HazeSettings.Look look, float day, float fogR, float fogG, float fogB, float seconds,
                     int violetColor, float violet, float rain, float thunder) {
        ring(look, day, fogR, fogG, fogB, seconds, violetColor, violet, Float.NaN, rain, thunder);
    }

    /**
     * As above, and while the ring turns violet its top rises towards {@code violetTop} (degrees; NaN for
     * none), by the same share as the colour. A ring whose top is already higher keeps it.
     */
    public void ring(HazeSettings.Look look, float day, float fogR, float fogG, float fogB, float seconds,
                     int violetColor, float violet, float violetTop, float rain, float thunder) {
        float violetShare = 0f;
        float wantStrength = 0f;
        if (look != null) wantStrength = mix(look.nightStrength, look.strength, day);
        float k = ringSet ? step(seconds, RING_SECONDS) : 1f;
        if (look != null && wantStrength > 0f) {
            float lighten = 0.12f + 0.13f * day;
            float dr = look.dayColor < 0 ? fogR + (1f - fogR) * lighten : ((look.dayColor >> 16) & 255) / 255f;
            float dg = look.dayColor < 0 ? fogG + (1f - fogG) * lighten : ((look.dayColor >> 8) & 255) / 255f;
            float db = look.dayColor < 0 ? fogB + (1f - fogB) * lighten : (look.dayColor & 255) / 255f;
            float nr = look.nightColor < 0 ? dr : ((look.nightColor >> 16) & 255) / 255f;
            float ng = look.nightColor < 0 ? dg : ((look.nightColor >> 8) & 255) / 255f;
            float nb = look.nightColor < 0 ? db : (look.nightColor & 255) / 255f;
            // A ring that is not visible yet takes the new look at once and only fades in.
            float kLook = strength <= 0.002f ? 1f : k;
            float wr = mix(nr, dr, day), wg = mix(ng, dg, day), wb = mix(nb, db, day);
            rain = clamp(rain, 0f, 1f);
            if (look.rainColor >= 0 && rain > 0f) {
                wr += (((look.rainColor >> 16) & 255) / 255f - wr) * rain;
                wg += (((look.rainColor >> 8) & 255) / 255f - wg) * rain;
                wb += ((look.rainColor & 255) / 255f - wb) * rain;
            }
            thunder = clamp(thunder, 0f, 1f);
            if (look.thunderColor >= 0 && thunder > 0f) {
                wr += (((look.thunderColor >> 16) & 255) / 255f - wr) * thunder;
                wg += (((look.thunderColor >> 8) & 255) / 255f - wg) * thunder;
                wb += ((look.thunderColor & 255) / 255f - wb) * thunder;
            }
            // By night the ring turns to the look's rainy and stormy night colours, or, without them, the
            // weather colours are darkened; either is fully on from a tenth of the rain on.
            float wet = Math.max(rain, thunder);
            float wetNight = (1f - clamp(day, 0f, 1f)) * Math.min(1f, wet * 10f);
            if (look.rainNightColor >= 0 && wetNight > 0f) {
                int stormy = look.thunderNightColor >= 0 ? look.thunderNightColor : look.rainNightColor;
                wr += (mix(((look.rainNightColor >> 16) & 255) / 255f, ((stormy >> 16) & 255) / 255f, thunder) - wr) * wetNight;
                wg += (mix(((look.rainNightColor >> 8) & 255) / 255f, ((stormy >> 8) & 255) / 255f, thunder) - wg) * wetNight;
                wb += (mix((look.rainNightColor & 255) / 255f, (stormy & 255) / 255f, thunder) - wb) * wetNight;
            } else if (look.weatherNightDarkening > 0f && wetNight > 0f) {
                float keep = 1f - look.weatherNightDarkening * wetNight;
                wr *= keep;
                wg *= keep;
                wb *= keep;
            }
            if (violetColor >= 0 && violet > 0f) {
                float v = clamp(violet * (1f - rain) * 1.35f, 0f, 1f);
                violetShare = v;
                wr += (((violetColor >> 16) & 255) / 255f - wr) * v;
                wg += (((violetColor >> 8) & 255) / 255f - wg) * v;
                wb += ((violetColor & 255) / 255f - wb) * v;
            }
            r += (wr - r) * kLook;
            g += (wg - g) * kLook;
            b += (wb - b) * kLook;
            bottom += (mix(look.nightBottom, look.bottom, day) - bottom) * kLook;
            middle += (mix(look.nightMiddle, look.middle, day) - middle) * kLook;
            float wantTop = mix(look.nightTop, look.top, day);
            if (!Float.isNaN(violetTop) && violetShare > 0f) wantTop += (Math.max(wantTop, violetTop) - wantTop) * violetShare;
            top += (wantTop - top) * kLook;
        }
        strength += (wantStrength - strength) * k;
        ringSet = true;
    }

    /** Moves the horizon cover towards the given angles. */
    public void cover(float start, float end, float seconds) {
        float k = coverSet ? step(seconds, COVER_SECONDS) : 1f;
        coverStart += (start - coverStart) * k;
        coverEnd += (end - coverEnd) * k;
        coverSet = true;
    }

    /** Forget the current look (new world): the next values are taken at once. */
    public void reset() {
        ringSet = false;
        coverSet = false;
        strength = 0f;
    }

    /** The ring's angles in order, at least half a degree apart, within what can be drawn. */
    public float[] ringAngles() {
        float lo = clamp(bottom, -80f, 79f);
        float mid = clamp(Math.max(middle, lo + 0.5f), -79.5f, 79.5f);
        float hi = clamp(Math.max(top, mid + 0.5f), -79f, 80f);
        return new float[] {lo, mid, hi};
    }

    private static float step(float seconds, float tau) {
        if (seconds <= 0f) return 0f;
        if (seconds > 5f) return 1f;
        return 1f - (float) Math.exp(-seconds / tau);
    }

    private static float mix(float night, float day, float t) {
        return night + (day - night) * t;
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : Math.min(v, hi);
    }
}
