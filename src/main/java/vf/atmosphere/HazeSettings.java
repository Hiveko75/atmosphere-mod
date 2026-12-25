package vf.atmosphere;

import java.io.Reader;
import java.util.HashMap;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

/**
 * The haze ring settings read from resource packs: {@code assets/sky-fade/haze.json}.
 *
 * <pre>
 * {
 *   "default": { "strength": 0.0, "bottom": -6, "middle": 0, "top": 10 },
 *   "biomes": {
 *     "minecraft:plains": { "day_color": "#EAF4FF", "night_color": "#2D2284", "strength": 0.6,
 *                           "bottom": -8, "middle": -1, "top": 12,
 *                           "night_strength": 0.5, "night_bottom": -8, "night_middle": -1, "night_top": 20 }
 *   }
 * }
 * </pre>
 *
 * <p>Angles are degrees above the horizon (negative: below). The ring is clear at {@code bottom},
 * strongest at {@code middle} and clear again at {@code top}. {@code strength} is its opacity at the
 * middle: 0 means no ring, 1 a middle that is just solid; up to 4 makes the solid part wider and the
 * edges steeper. A colour that is left out follows the game's fog colour, a little
 * lighter. {@code rain_color}: the colour the ring turns towards while it rains (left out: rain
 * changes nothing); {@code thunder_color} the same for a thunderstorm, on top of the rain colour;
 * {@code weather_night_darkening} (0 to 1): by night, the ring is darkened by this share while it rains
 * or thunders, so a light rain colour does not glow in the dark (left out: 0);
 * {@code rain_night_color}: the ring's colour on rainy nights, used in place of that darkening;
 * {@code thunder_night_color}: the same for stormy nights (left out: the rainy night colour). Every {@code night_} value that is left out takes the day value. Anything a biome leaves out
 * comes from {@code "default"}, and what that leaves out from the values above.
 *
 * <p>Three optional entries next to {@code "default"} and {@code "biomes"} apply to every biome. Times
 * are ticks of the day, 0 to 24000 (0 = sunrise, 6000 = noon, 12000 = sunset, 18000 = midnight); a
 * window may run past 24000 (start 22800, end 300):
 * <pre>
 *   "night": [11700, 23100],
 *   "violet":   { "color": "#D55246", "sunset": [12000, 13300], "sunrise": [23000, 24000], "top": 30 },
 *   "twilight": { "color": "#FF9B00", "sunset": [11800, 13300], "sunrise": [22800, 300] }
 * </pre>
 * {@code night}: when the night values are used (they fade in and out at the ends of the window);
 * without it, day and night follow the height of the sun. {@code violet}: during its windows the whole
 * ring turns towards this colour; with {@code top} (degrees) the ring's top also rises to that height, as far as
 * the colour has turned (a ring that is already higher keeps its height). {@code twilight}: during its windows the
 * ring turns towards this colour on the side of the sun only.
 *
 * <p>Several packs can have the file: they are read from the lowest pack to the highest; a higher
 * pack's {@code "default"} values replace the lower ones value by value, and a biome entry replaces
 * the lower pack's entry for that biome as a whole.
 */
public final class HazeSettings {
    /** One biome's haze as written in the file; NaN and -1 mean "not given". */
    public static final class Look {
        public int dayColor = -1;
        public int nightColor = -1;
        /** The colour the ring turns towards in rain; -1 for none. */
        public int rainColor = -1;
        /** The colour the ring turns towards in a thunderstorm; -1 for none. */
        public int thunderColor = -1;
        /** By night, the share the ring is darkened by while it rains or thunders (0 to 1). */
        public float weatherNightDarkening = 0f;
        /** The ring's colour on rainy nights, in place of the darkening; -1 for none. */
        public int rainNightColor = -1;
        /** The ring's colour on stormy nights; -1 for the rainy night colour. */
        public int thunderNightColor = -1;
        public float strength = Float.NaN, bottom = Float.NaN, middle = Float.NaN, top = Float.NaN;
        public float nightStrength = Float.NaN, nightBottom = Float.NaN, nightMiddle = Float.NaN, nightTop = Float.NaN;
    }

    /** The highest strength: above 1 the ring is solid over a wider part of the band. */
    public static final float MAX_STRENGTH = 4f;

    private static final String[] KEYS = {"day_color", "night_color", "rain_color", "thunder_color", "weather_night_darkening", "rain_night_color", "thunder_night_color", "strength", "bottom", "middle", "top",
            "night_strength", "night_bottom", "night_middle", "night_top"};

    /** A colour the ring turns towards during two time windows (around sunset and around sunrise). */
    public static final class Tint {
        public int color = -1;
        /** For the violet tint: the height (degrees) the ring's top rises to in its windows; NaN for none. */
        public float top = Float.NaN;
        public int sunsetStart, sunsetEnd, sunriseStart, sunriseEnd;

        /** How strong the tint is at this time of day, 0 to 1. */
        public float at(float ticks) {
            if (color < 0) return 0f;
            return Math.max(window(ticks, sunsetStart, sunsetEnd), window(ticks, sunriseStart, sunriseEnd));
        }
    }

    /** The whole ring turns towards this colour in its windows; null when no pack sets it. */
    public Tint violet;
    /** The ring turns towards this colour on the sun's side in its windows; null when no pack sets it. */
    public Tint twilight;
    /** The window in which the night values are used, or -1 when day and night follow the sun. */
    public int nightStart = -1, nightEnd = -1;

    private final JsonObject defaults = new JsonObject();
    private final Map<String, JsonObject> biomes = new HashMap<>();
    private final Map<String, Look> resolved = new HashMap<>();
    private int files;

    /** Adds one pack's file on top of what was read so far. A file that cannot be read is skipped with a warning. */
    public void add(Reader reader, String from) {
        try {
            JsonElement root = JsonParser.parseReader(reader);
            if (!root.isJsonObject()) throw new JsonParseException("not a JSON object");
            JsonObject object = root.getAsJsonObject();
            if (object.has("default") && object.get("default").isJsonObject()) {
                for (Map.Entry<String, JsonElement> e : object.getAsJsonObject("default").entrySet()) {
                    defaults.add(e.getKey(), e.getValue());
                }
            }
            if (object.has("biomes") && object.get("biomes").isJsonObject()) {
                for (Map.Entry<String, JsonElement> e : object.getAsJsonObject("biomes").entrySet()) {
                    if (e.getValue().isJsonObject()) biomes.put(e.getKey(), e.getValue().getAsJsonObject());
                }
            }
            if (object.has("night")) {
                int[] night = range(object.get("night"));
                if (night != null) {
                    nightStart = night[0];
                    nightEnd = night[1];
                }
            }
            if (object.has("violet")) violet = tint(object.get("violet"), violet);
            if (object.has("twilight")) twilight = tint(object.get("twilight"), twilight);
            files++;
        } catch (RuntimeException e) {
            Atmosphere.LOG.warn("Haze ring: could not read haze.json from {} ({}); skipped", from, e.toString());
        }
    }

    private Tint tint(JsonElement e, Tint before) {
        if (e == null || !e.isJsonObject()) return before;
        JsonObject o = e.getAsJsonObject();
        Tint tint = new Tint();
        tint.color = color(o, "color");
        try {
            if (o.has("top") && o.get("top").isJsonPrimitive()) {
                float top = o.get("top").getAsFloat();
                if (!Float.isNaN(top) && !Float.isInfinite(top)) tint.top = clamp(top, -79f, 80f);
            }
        } catch (RuntimeException ignored) {
            // not a number: no raised top
        }
        int[] sunset = o.has("sunset") ? range(o.get("sunset")) : null;
        int[] sunrise = o.has("sunrise") ? range(o.get("sunrise")) : null;
        if (sunset != null) {
            tint.sunsetStart = sunset[0];
            tint.sunsetEnd = sunset[1];
        }
        if (sunrise != null) {
            tint.sunriseStart = sunrise[0];
            tint.sunriseEnd = sunrise[1];
        }
        return tint.color < 0 ? null : tint;
    }

    /** [start, end] in ticks of the day, each 0 to 24000; null when not readable. */
    private static int[] range(JsonElement e) {
        try {
            if (e != null && e.isJsonArray() && e.getAsJsonArray().size() == 2) {
                int a = e.getAsJsonArray().get(0).getAsInt();
                int b = e.getAsJsonArray().get(1).getAsInt();
                return new int[] {Math.max(0, Math.min(24000, a)), Math.max(0, Math.min(24000, b))};
            }
        } catch (RuntimeException ignored) {
            // not two numbers
        }
        return null;
    }

    /**
     * How far inside a time window the time of day is: 0 outside, 1 inside, with a soft rise after the
     * start and a soft fall before the end. The soft parts are a quarter of the window long, at least
     * 180 and at most 1800 ticks (half the window each when it is shorter than that). A window from 0 to
     * 24000 is always 1; a window with the same start and end is always 0.
     */
    public static float window(float ticks, int start, int end) {
        if (start == 0 && end == 24000) return 1f;
        int span = end >= start ? end - start : end + 24000 - start;
        if (span <= 0) return 0f;
        if (span >= 24000) return 1f;
        float t = ticks % 24000f;
        if (t < 0f) t += 24000f;
        float in = t - start;
        if (in < 0f) in += 24000f;
        if (in > span) return 0f;
        float soft = Math.min(1800f, Math.max(180f, span * 0.25f));
        if (span <= soft * 2f) soft = Math.max(1f, span * 0.5f);
        if (soft <= 1f) return 1f;
        if (in < soft) return ease(in / soft);
        if (in > span - soft) return 1f - ease((in - (span - soft)) / soft);
        return 1f;
    }

    private static float ease(float u) {
        u = clamp(u, 0f, 1f);
        return u * u * (3f - 2f * u);
    }

    /** True when no pack has a haze file: then there is no ring anywhere. */
    public boolean isEmpty() {
        return files == 0;
    }

    public int biomeCount() {
        return biomes.size();
    }

    /** The haze of a biome ("minecraft:plains"); for a biome that is not listed, the defaults. */
    public Look look(String biome) {
        return resolved.computeIfAbsent(biome == null ? "" : biome, this::resolve);
    }

    private Look resolve(String biome) {
        JsonObject own = biomes.get(biome);
        Look look = new Look();
        look.dayColor = color(own, "day_color");
        look.nightColor = color(own, "night_color");
        look.rainColor = color(own, "rain_color");
        look.thunderColor = color(own, "thunder_color");
        look.weatherNightDarkening = clamp(number(own, "weather_night_darkening", 0f), 0f, 1f);
        look.rainNightColor = color(own, "rain_night_color");
        look.thunderNightColor = color(own, "thunder_night_color");
        look.strength = clamp(number(own, "strength", 0f), 0f, MAX_STRENGTH);
        look.bottom = number(own, "bottom", -6f);
        look.middle = number(own, "middle", 0f);
        look.top = number(own, "top", 10f);
        look.nightStrength = clamp(number(own, "night_strength", look.strength), 0f, MAX_STRENGTH);
        look.nightBottom = number(own, "night_bottom", look.bottom);
        look.nightMiddle = number(own, "night_middle", look.middle);
        look.nightTop = number(own, "night_top", look.top);
        if (look.nightColor < 0) look.nightColor = look.dayColor < 0 ? -1 : look.dayColor;
        return look;
    }

    private JsonElement value(JsonObject own, String key) {
        if (own != null && own.has(key)) return own.get(key);
        return defaults.has(key) ? defaults.get(key) : null;
    }

    private float number(JsonObject own, String key, float fallback) {
        JsonElement e = value(own, key);
        try {
            if (e != null && e.isJsonPrimitive()) {
                float f = e.getAsFloat();
                if (!Float.isNaN(f) && !Float.isInfinite(f)) return f;
            }
        } catch (RuntimeException ignored) {
            // not a number: use the fallback
        }
        return fallback;
    }

    /** "#RRGGBB", "RRGGBB" or a number; -1 when not given or not readable. */
    private int color(JsonObject own, String key) {
        JsonElement e = value(own, key);
        if (e == null || !e.isJsonPrimitive()) return -1;
        try {
            if (e.getAsJsonPrimitive().isNumber()) return e.getAsInt() & 0xFFFFFF;
            String s = e.getAsString().trim();
            if (s.startsWith("#")) s = s.substring(1);
            if (s.length() != 6) return -1;
            return Integer.parseInt(s, 16) & 0xFFFFFF;
        } catch (RuntimeException ignored) {
            return -1;
        }
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : Math.min(v, hi);
    }

    /** The keys a biome entry or "default" can have (for documentation and tools). */
    public static String[] keys() {
        return KEYS.clone();
    }
}
