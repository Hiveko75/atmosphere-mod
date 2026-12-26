package vf.atmosphere;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.ARGB;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributeLayer;
import net.minecraft.world.attribute.EnvironmentAttributeSystem;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.attribute.GaussianSampler;
import net.minecraft.world.attribute.SpatialAttributeInterpolator;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;
import org.joml.Vector4fc;

import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Sky, fog and cloud colours, fog distances and star brightness per biome, by time of day and weather: the
 * resource pack's formulas, one per biome and value, read from assets/vf_atmosphere/atmosphere/sky.json (made by
 * tools/make_sky_table.py from the pack's biome files). The mod adds one last layer per value to the game's own
 * environment attributes, so the game blends between biomes and over time as it does with its own values.
 */
public final class Sky {
    private static final Identifier TABLE = Identifier.parse("vf_atmosphere:atmosphere/sky.json");
    /**
     * The resource pack inside the mod that switches sky, fog and colours. It holds this marker and the haze ring's
     * colours for the mod Presentation Tweaks; the table itself is always there.
     */
    static final String PACK_ID = "vf_atmosphere:sky_and_fog";
    private static final Identifier ENABLED = Identifier.parse("vf_atmosphere:sky_and_fog/enabled.json");
    private static volatile boolean enabled;

    /** The values, in the order of the table file. */
    static final int SKY = 0, FOG = 1, FOG_START = 2, FOG_END = 3, STARS = 4, SUNRISE = 5, CLOUDS = 6, VALUES = 7;
    static final String[] NAMES = {"sky_color", "fog_color", "fog_start_distance", "fog_end_distance", "star_brightness",
        "sunrise_sunset_color", "cloud_color"};

    private static final int CONST = 0, COLOUR = 1, V = 2, TIME = 3, RAIN = 4, ADD = 5, SUB = 6, MUL = 7, DIV = 8, MOD = 9,
        NEG = 10, MIN = 11, MAX = 12, CLAMP = 13, LERP = 14, LERP_COLOUR = 15, SMOOTHSTEP = 16, WITH_ALPHA = 17,
        ALPHA = 18, TIMES_COLOUR = 19;
    private static final Map<String, Integer> OPS = Map.ofEntries(Map.entry("v", V), Map.entry("time", TIME),
        Map.entry("rain", RAIN), Map.entry("+", ADD), Map.entry("-", SUB), Map.entry("*", MUL), Map.entry("/", DIV),
        Map.entry("%", MOD), Map.entry("neg", NEG), Map.entry("min", MIN), Map.entry("max", MAX),
        Map.entry("clamp", CLAMP), Map.entry("lerp", LERP), Map.entry("lerpColor", LERP_COLOUR),
        Map.entry("smoothstep", SMOOTHSTEP), Map.entry("withAlpha", WITH_ALPHA), Map.entry("alpha", ALPHA),
        Map.entry("timesColor", TIMES_COLOUR));

    /**
     * One formula as steps: operands first, then the operation. A number sits in the first of an entry's four
     * places; a colour fills all four (red, green, blue, alpha, each from 0 to 1; a colour written as #RRGGBB has
     * alpha 0 until a step sets it).
     */
    static final class Program {
        private final int[] ops;
        private final double[] numbers;
        private final int depth;

        Program(JsonArray steps) {
            ops = new int[steps.size()];
            List<Double> pool = new ArrayList<>();
            int height = 0, highest = 0;
            for (int i = 0; i < ops.length; i++) {
                var step = steps.get(i).getAsJsonPrimitive();
                if (step.isNumber()) {
                    ops[i] = CONST;
                    pool.add(step.getAsDouble());
                } else if (step.getAsString().startsWith("#")) {
                    int rgb = Integer.parseInt(step.getAsString().substring(1), 16);
                    ops[i] = COLOUR;
                    pool.add((rgb >> 16 & 255) / 255.0);
                    pool.add((rgb >> 8 & 255) / 255.0);
                    pool.add((rgb & 255) / 255.0);
                } else {
                    Integer op = OPS.get(step.getAsString());
                    if (op == null) throw new IllegalArgumentException("unknown step " + step);
                    ops[i] = op;
                }
                height += switch (ops[i]) {
                    case CONST, COLOUR, V, TIME, RAIN -> 1;
                    case NEG, ALPHA -> 0;
                    case CLAMP, LERP, LERP_COLOUR, SMOOTHSTEP -> -2;
                    default -> -1;
                };
                if (height < 1) throw new IllegalArgumentException("a step without its operands at " + i);
                highest = Math.max(highest, height);
            }
            if (height != 1) throw new IllegalArgumentException("steps leave " + height + " values");
            numbers = new double[pool.size()];
            for (int i = 0; i < numbers.length; i++) numbers[i] = pool.get(i);
            depth = highest;
        }

        /**
         * Works the formula out. time: ticks into the day, 0 to 23999. rain: half the rain level plus half the
         * thunder level. v: the value the game had (a number in v[0], or a colour). The result goes to out.
         */
        void run(double time, double rain, double[] v, double[] out) {
            double[] s = new double[depth * 4];
            int top = -4, n = 0;
            for (int op : ops) {
                switch (op) {
                    case CONST -> s[top += 4] = numbers[n++];
                    case COLOUR -> {
                        top += 4;
                        s[top] = numbers[n++];
                        s[top + 1] = numbers[n++];
                        s[top + 2] = numbers[n++];
                        s[top + 3] = 0;
                    }
                    case V -> {
                        top += 4;
                        System.arraycopy(v, 0, s, top, 4);
                    }
                    case TIME -> s[top += 4] = time;
                    case RAIN -> s[top += 4] = rain;
                    case NEG -> s[top] = -s[top];
                    case ALPHA -> s[top] = s[top + 3];
                    case ADD -> s[top -= 4] += s[top + 4];
                    case SUB -> s[top -= 4] -= s[top + 4];
                    case MUL -> s[top -= 4] *= s[top + 4];
                    case DIV -> s[top -= 4] /= s[top + 4];
                    case MOD -> {
                        top -= 4;
                        s[top] = s[top] - s[top + 4] * Math.floor(s[top] / s[top + 4]);
                    }
                    case MIN -> {
                        top -= 4;
                        s[top] = Math.min(s[top], s[top + 4]);
                    }
                    case MAX -> {
                        top -= 4;
                        s[top] = Math.max(s[top], s[top + 4]);
                    }
                    case WITH_ALPHA -> {
                        top -= 4;
                        s[top + 3] = s[top + 4];
                    }
                    case TIMES_COLOUR -> {
                        top -= 4;
                        for (int i = 0; i < 4; i++) s[top + i] *= s[top + 4 + i];
                    }
                    case CLAMP -> {
                        top -= 8;
                        s[top] = Math.max(s[top + 4], Math.min(s[top + 8], s[top]));
                    }
                    case LERP -> {
                        top -= 8;
                        s[top] = s[top] + (s[top + 4] - s[top]) * s[top + 8];
                    }
                    case LERP_COLOUR -> {
                        top -= 8;
                        double t = Math.clamp(s[top + 8], 0, 1);
                        for (int i = 0; i < 4; i++) s[top + i] += (s[top + 4 + i] - s[top + i]) * t;
                    }
                    case SMOOTHSTEP -> {
                        top -= 8;
                        double t = Math.clamp((s[top + 8] - s[top]) / (s[top + 4] - s[top]), 0, 1);
                        s[top] = t * t * (3 - 2 * t);
                    }
                    default -> throw new IllegalStateException();
                }
            }
            System.arraycopy(s, 0, out, 0, 4);
        }
    }

    /** For each biome with formulas: one program per value, or null where the game's value stays. */
    static final class Table {
        final Map<String, Program[]> biomes = new HashMap<>();
    }

    private static Map<String, Table> tables = Map.of();
    private static volatile Table active;
    private static final IdentityHashMap<Biome, Program[]> known = new IdentityHashMap<>();
    private static final Program[] NONE = new Program[VALUES];

    // The last look at the biomes around a place: all values of one frame are asked for at the same place.
    private static Level sampledLevel;
    private static Vec3 sampledAt;
    private static long sampledTick = Long.MIN_VALUE;
    private static boolean sampledBlended;
    private static Table sampledTable;
    private static Program[][] sources = new Program[8][];
    private static double[] weights = new double[8];
    private static int sourceCount;

    private Sky() {}

    /** Reads the table file again. Without it the game's own values stay. */
    static void reload(ResourceManager resources) {
        enabled = resources.getResource(ENABLED).isPresent();
        try (Reader in = resources.getResourceOrThrow(TABLE).openAsReader()) {
            tables = read(JsonParser.parseReader(in).getAsJsonObject());
        } catch (Exception e) {
            tables = Map.of();
            Atmosphere.LOG.warn("The sky table {} could not be read: the game's own sky, fog and cloud colours stay", TABLE, e);
        }
        forget();
    }

    static Map<String, Table> read(JsonObject file) {
        JsonArray names = file.getAsJsonArray("attributes");
        if (names.size() != VALUES) throw new IllegalArgumentException("the table has " + names.size() + " values");
        for (int i = 0; i < VALUES; i++) {
            if (!NAMES[i].equals(names.get(i).getAsString())) throw new IllegalArgumentException("value " + i + " is " + names.get(i));
        }
        List<Program> programs = programs(file);
        Map<String, Table> out = new HashMap<>();
        for (var entry : file.getAsJsonObject("tables").entrySet()) {
            Table table = new Table();
            for (var biome : entry.getValue().getAsJsonObject().entrySet()) {
                Program[] row = new Program[VALUES];
                for (int i = 0; i < VALUES; i++) {
                    JsonElement index = biome.getValue().getAsJsonObject().get(NAMES[i]);
                    if (index != null) row[i] = programs.get(index.getAsInt());
                }
                table.biomes.put(biome.getKey(), row);
            }
            out.put(entry.getKey(), table);
        }
        return out;
    }

    static List<Program> programs(JsonObject file) {
        List<Program> programs = new ArrayList<>();
        for (JsonElement steps : file.getAsJsonArray("programs")) programs.add(new Program(steps.getAsJsonArray()));
        return programs;
    }

    /** For the checks: the tables as read from a file. */
    static void use(Map<String, Table> read) {
        tables = read;
        active = null;
        forget();
    }

    static Table chosen() {
        return active;
    }

    /**
     * Picks the table for the settings. sky: "Sky, fog and colours" is on. clouds: the mod's cloud shaders are in
     * use and read the rain number from the cloud colour. light: the light on the clouds is on.
     */
    static void choose(boolean sky, boolean clouds, boolean light) {
        Table next = sky ? tables.get(clouds ? "sky" : "sky_plain_clouds") : light && clouds ? tables.get("cloud_rain") : null;
        if (next != active) {
            active = next;
            forget();
        }
    }

    static boolean active() {
        return active != null;
    }

    /** "Sky, fog and colours" is switched on. */
    static boolean enabled() {
        return enabled;
    }

    private static synchronized void forget() {
        known.clear();
        sampledLevel = null;
        sampledAt = null;
    }

    /** Called by the mixin when the game has put together a client world's own layers. */
    public static void addLayers(EnvironmentAttributeSystem.Builder builder, Level level) {
        add(builder, level, EnvironmentAttributes.SKY_COLOR, SKY);
        add(builder, level, EnvironmentAttributes.FOG_COLOR, FOG);
        add(builder, level, EnvironmentAttributes.FOG_START_DISTANCE, FOG_START);
        add(builder, level, EnvironmentAttributes.FOG_END_DISTANCE, FOG_END);
        add(builder, level, EnvironmentAttributes.STAR_BRIGHTNESS, STARS);
        add(builder, level, EnvironmentAttributes.SUNRISE_SUNSET_COLOR, SUNRISE);
        add(builder, level, EnvironmentAttributes.CLOUD_COLOR, CLOUDS);
    }

    private static <T> void add(EnvironmentAttributeSystem.Builder builder, Level level, EnvironmentAttribute<T> attribute, int value) {
        if (!attribute.isPositional()) {
            Atmosphere.LOG.warn("The game's value {} does not depend on the place; the mod leaves it alone", NAMES[value]);
            return;
        }
        EnvironmentAttributeLayer.Positional<T> layer = (base, place, interpolator) -> apply(level, value, base, place, interpolator != null);
        builder.addPositionalLayer(attribute, layer);
    }

    @SuppressWarnings("unchecked")
    private static synchronized <T> T apply(Level level, int value, T base, Vec3 place, boolean blended) {
        Table table = active;
        if (table == null || base == null) return base;
        if (value == CLOUDS && noClouds(base)) return base;
        try {
            look(level, table, place, blended);
            boolean any = false;
            for (int i = 0; i < sourceCount; i++) any |= sources[i][value] != null;
            if (!any) return base;

            double[] v = new double[4], one = new double[4], sum = new double[4];
            if (base instanceof Float number) {
                v[0] = number;
            } else if (base instanceof Vector4fc) {
                unpack(ARGB.colorFromVector4f((Vector4fc) base), v);
            } else if (base instanceof Vector3fc) {
                unpack(ARGB.colorFromVector3f((Vector3fc) base), v);
            } else {
                return base;
            }
            double time = Math.floorMod(level.getDefaultClockTime(), 24000L);
            double rain = 0.5 * level.getRainLevel(1f) + 0.5 * level.getThunderLevel(1f);
            double total = 0;
            for (int i = 0; i < sourceCount; i++) {
                Program program = sources[i][value];
                if (program == null) System.arraycopy(v, 0, one, 0, 4);
                else program.run(time, rain, v, one);
                for (int c = 0; c < 4; c++) sum[c] += one[c] * weights[i];
                total += weights[i];
            }
            for (int c = 0; c < 4; c++) sum[c] /= total;
            if (base instanceof Float) return (T) Float.valueOf((float) sum[0]);
            // A colour of the sky or the fog has no alpha of its own.
            if (base instanceof Vector4fc) return (T) ARGB.vector4fFromARGB32(pack(sum, sum[3]));
            return (T) ARGB.vector3fFromRGB24(pack(sum, 0) & 0xFFFFFF);
        } catch (RuntimeException e) {
            active = null;
            Atmosphere.LOG.error("Working out the sky and fog colours failed. The game's own values are used until the settings change", e);
            return base;
        }
    }

    /**
     * True where the game has no clouds: it draws them only while the cloud colour is not fully transparent
     * (LevelExtractor, read in 26.4.1), and outside the Overworld it is. There the mod leaves the cloud colour
     * alone, whatever biome lies at the place. Without this, an Overworld biome in the End or the Nether (a map
     * whose builder painted biomes there) got the mod's cloud colour and with it clouds.
     */
    static boolean noClouds(Object base) {
        return base instanceof Vector4fc colour && ARGB.alpha(ARGB.colorFromVector4f(colour)) == 0;
    }

    static void unpack(int argb, double[] out) {
        out[0] = (argb >> 16 & 255) / 255.0;
        out[1] = (argb >> 8 & 255) / 255.0;
        out[2] = (argb & 255) / 255.0;
        out[3] = (argb >>> 24) / 255.0;
    }

    static int pack(double[] colour, double alpha) {
        return channel(alpha) << 24 | channel(colour[0]) << 16 | channel(colour[1]) << 8 | channel(colour[2]);
    }

    private static int channel(double value) {
        return (int) Math.round(Math.clamp(value, 0, 1) * 255);
    }

    /** Which biomes lie around the place, and how much each counts: the game's own blend between biomes. */
    private static void look(Level level, Table table, Vec3 place, boolean blended) {
        long tick = level.getGameTime();
        if (level == sampledLevel && table == sampledTable && tick == sampledTick && blended == sampledBlended && place.equals(sampledAt)) return;
        sampledLevel = level;
        sampledTable = table;
        sampledTick = tick;
        sampledBlended = blended;
        sampledAt = place;
        sourceCount = 0;
        boolean overworldSky = level.dimensionType().skybox() == DimensionType.Skybox.OVERWORLD;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        if (!blended) {
            at.set((int) Math.floor(place.x), (int) Math.floor(place.y), (int) Math.floor(place.z));
            count(table, level, at, overworldSky, 1);
            return;
        }
        GaussianSampler.sample(place, (x, y, z, weight) -> {
            at.set(QuartPos.toBlock(x), QuartPos.toBlock(y), QuartPos.toBlock(z));
            count(table, level, at, overworldSky, weight);
        });
    }

    /**
     * The row a biome's values are taken from in a dimension: its own, except that a biome of the Overworld (one
     * with a sky colour) counts for nothing in a dimension without the Overworld's sky. Its colours follow the
     * time of day, and the End and the Nether have none. Such a biome can lie there because a map's builder
     * painted it, and the game names plains for every chunk that has not arrived yet.
     */
    static Program[] rowIn(Program[] row, boolean overworldSky) {
        return row == null || (!overworldSky && row[SKY] != null) ? NONE : row;
    }

    private static void count(Table table, Level level, BlockPos at, boolean overworldSky, double weight) {
        Program[] row;
        // A chunk that has not arrived yet has no biome of its own (the game says plains): the game's values stay.
        if (!level.hasChunk(at.getX() >> 4, at.getZ() >> 4)) {
            row = NONE;
        } else {
            Holder<Biome> biome = level.getBiome(at);
            row = known.get(biome.value());
            if (row == null) {
                row = biome.unwrapKey().map(key -> table.biomes.get(key.identifier().toString())).orElse(NONE);
                known.put(biome.value(), row);
            }
            row = rowIn(row, overworldSky);
        }
        for (int i = 0; i < sourceCount; i++) {
            if (sources[i] == row) {
                weights[i] += weight;
                return;
            }
        }
        if (sourceCount == sources.length) {
            sources = java.util.Arrays.copyOf(sources, sourceCount * 2);
            weights = java.util.Arrays.copyOf(weights, sourceCount * 2);
        }
        sources[sourceCount] = row;
        weights[sourceCount++] = weight;
    }
}
