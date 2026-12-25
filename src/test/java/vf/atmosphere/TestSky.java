package vf.atmosphere;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Checks of the sky, fog and cloud formulas that need no running game. The expected values were worked out by
 * tools/make_sky_table.py straight from the resource pack's formulas, with Python's own arithmetic.
 */
public final class TestSky {
    public static void main(String[] args) throws Exception {
        JsonObject file = JsonParser.parseString(Files.readString(Path.of("src/main/resources/assets/vf_atmosphere/atmosphere/sky.json"))).getAsJsonObject();
        List<Sky.Program> programs = Sky.programs(file);
        JsonArray cases = JsonParser.parseString(Files.readString(Path.of("src/test/resources/sky_expected.json"))).getAsJsonArray();
        assert cases.size() >= 1000 : cases.size();
        double[] v = new double[4], out = new double[4];
        boolean[] seen = new boolean[programs.size()];
        for (JsonElement element : cases) {
            JsonArray one = element.getAsJsonArray();
            int program = one.get(0).getAsInt();
            seen[program] = true;
            fill(one.get(3), v);
            programs.get(program).run(one.get(1).getAsDouble(), one.get(2).getAsDouble(), v, out);
            double[] expected = new double[4];
            int parts = fill(one.get(4), expected);
            for (int i = 0; i < parts; i++) {
                assert Math.abs(out[i] - expected[i]) < 1e-9 : "formula " + program + " at " + one.get(1) + ", rain " + one.get(2)
                    + ", part " + i + ": " + out[i] + " instead of " + expected[i];
            }
        }
        int covered = 0;
        for (boolean one : seen) if (one) covered++;
        System.out.println(cases.size() + " values of " + covered + " formulas equal the pack's");

        Map<String, Sky.Table> tables = Sky.read(file);
        assert tables.keySet().equals(java.util.Set.of("sky", "sky_plain_clouds", "cloud_rain"));
        Sky.Program[] plains = tables.get("sky").biomes.get("minecraft:plains");
        for (int i = 0; i < Sky.VALUES; i++) assert plains[i] != null : Sky.NAMES[i];
        Sky.Program[] nether = tables.get("sky").biomes.get("minecraft:nether_wastes");
        assert nether[Sky.FOG] != null && nether[Sky.FOG_START] != null && nether[Sky.FOG_END] != null
            && nether[Sky.SKY] == null && nether[Sky.CLOUDS] == null && nether[Sky.STARS] == null;
        assert tables.get("sky").biomes.size() == 68 && tables.get("sky_plain_clouds").biomes.size() == 68;
        for (var biome : tables.get("cloud_rain").biomes.values()) {
            for (int i = 0; i < Sky.VALUES; i++) assert (biome[i] != null) == (i == Sky.CLOUDS);
        }

        // Plains at noon in clear weather: the pack's day colours and distances, and the rain number 64 in the cloud colour.
        plains[Sky.SKY].run(6000, 0, v, out);
        assert Sky.pack(out, 0) == 0x65ABFC : Integer.toHexString(Sky.pack(out, 0));
        plains[Sky.FOG].run(6000, 0, v, out);
        assert Sky.pack(out, 0) == 0x9CC9FF;
        plains[Sky.FOG_START].run(6000, 0, v, out);
        assert out[0] == 130;
        plains[Sky.FOG_END].run(6000, 0, v, out);
        assert out[0] == 800;
        plains[Sky.CLOUDS].run(6000, 0, v, out);
        assert Sky.pack(out, out[3]) == 0x40FFFFFF : Integer.toHexString(Sky.pack(out, out[3]));
        plains[Sky.CLOUDS].run(6000, 1, v, out);
        assert Sky.pack(out, out[3]) >>> 24 == 200 : "full thunder is 200";
        // Midnight: the night sky, and without the cloud shaders the plain table keeps the clouds' opacity fixed.
        plains[Sky.SKY].run(18000, 0, v, out);
        assert Sky.pack(out, 0) == 0x010010;
        tables.get("sky_plain_clouds").biomes.get("minecraft:plains")[Sky.CLOUDS].run(6000, 0.5, v, out);
        assert Sky.pack(out, out[3]) >>> 24 == 206;

        // Which table the settings pick.
        Sky.use(tables);
        Sky.choose(true, true, true);
        assert Sky.chosen() == tables.get("sky");
        Sky.choose(true, false, false);
        assert Sky.chosen() == tables.get("sky_plain_clouds");
        Sky.choose(false, true, true);
        assert Sky.chosen() == tables.get("cloud_rain");
        Sky.choose(false, true, false);
        assert Sky.chosen() == null && !Sky.active();
        Sky.choose(false, false, true);
        assert Sky.chosen() == null;

        // The haze ring's file in the mod's own pack is read by the ring's reader, and gives a ring by day and at night.
        HazeSettings ring = new HazeSettings();
        try (var reader = Files.newBufferedReader(Path.of("src/main/resources/resourcepacks/sky_and_fog/assets/sky-fade/haze.json"))) {
            ring.add(reader, "test");
        }
        assert !ring.isEmpty() && ring.biomeCount() >= 50 : ring.biomeCount();
        assert ring.look("minecraft:plains") != null && ring.violet != null && ring.twilight != null;
        HazeState state = new HazeState();
        state.ring(ring.look("minecraft:plains"), 1f, 0.6f, 0.8f, 1f, 10f, ring.violet.color, 0f, ring.violet.top, 0f, 0f);
        assert state.strength > 0.003f && state.strength <= 1f : state.strength;
        float[] angles = state.ringAngles();
        assert angles.length == 3 && angles[0] < angles[1] && angles[1] < angles[2];

        double[] colour = new double[4];
        Sky.unpack(0x80FF9B00, colour);
        assert Sky.pack(colour, colour[3]) == 0x80FF9B00;
        System.out.println("Sky checks passed");
    }

    private static int fill(JsonElement value, double[] out) {
        if (value.isJsonArray()) {
            for (int i = 0; i < 4; i++) out[i] = value.getAsJsonArray().get(i).getAsDouble();
            return 4;
        }
        out[0] = value.getAsDouble();
        return 1;
    }
}
