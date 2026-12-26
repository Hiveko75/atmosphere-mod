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

        // Outside the Overworld a biome of the Overworld counts for nothing (no time of day in the End and the
        // Nether); the End's and the Nether's own biomes count everywhere, and so does every biome in the Overworld.
        Sky.Program[] end = tables.get("sky").biomes.get("minecraft:the_end");
        assert end[Sky.FOG] != null && end[Sky.SKY] == null && end[Sky.CLOUDS] == null;
        assert Sky.rowIn(plains, true) == plains && Sky.rowIn(end, true) == end && Sky.rowIn(nether, true) == nether;
        assert Sky.rowIn(end, false) == end && Sky.rowIn(nether, false) == nether;
        for (Sky.Program program : Sky.rowIn(plains, false)) assert program == null;
        for (Sky.Program program : Sky.rowIn(null, true)) assert program == null;
        for (String name : new String[]{"the_end", "end_highlands", "end_midlands", "end_barrens", "small_end_islands"}) {
            Sky.Program[] row = tables.get("sky").biomes.get("minecraft:" + name);
            // The End's fog is the pack's and the same at every time of day and in every weather.
            for (double time : new double[]{0, 6000, 12000, 13000, 18000, 23000}) {
                row[Sky.FOG].run(time, time == 13000 ? 1 : 0, v, out);
                assert Sky.pack(out, 0) == 0x2C202B : name + " at " + time + ": " + Integer.toHexString(Sky.pack(out, 0));
                row[Sky.FOG_START].run(time, 0, v, out);
                assert out[0] == -50 : out[0];
                row[Sky.FOG_END].run(time, 0, v, out);
                assert out[0] == 350 : out[0];
            }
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
        // Dusk and dawn since 26 December 2026: the red ring and the orange side start 500 ticks earlier at sunset
        // and end 500 ticks later at sunrise, and the red ring's top rises to 45 degrees.
        assert ring.violet.top == 45f : ring.violet.top;
        assert ring.violet.at(11500f) == 0f && ring.violet.at(11750f) == 0.5f && ring.violet.at(12000f) == 1f;
        assert ring.violet.at(13000f) == 1f && ring.violet.at(13500f) == 0f;
        assert ring.violet.at(22000f) == 0f && ring.violet.at(22500f) == 1f && ring.violet.at(23500f) == 1f;
        assert ring.violet.at(23750f) == 0.5f && ring.violet.at(23999f) < 0.001f && ring.violet.at(0f) == 0f;
        assert ring.twilight.at(11300f) == 0f && ring.twilight.at(11550f) == 0.5f && ring.twilight.at(11800f) == 1f;
        assert ring.twilight.at(13300f) == 0f && ring.twilight.at(23100f) == 0f && ring.twilight.at(23600f) == 1f;
        assert ring.twilight.at(600f) == 1f && ring.twilight.at(850f) == 0.5f && ring.twilight.at(1100f) == 0f;
        HazeState dusk = new HazeState();
        dusk.ring(ring.look("minecraft:plains"), 1f, 0.6f, 0.8f, 1f, 10f, ring.violet.color, 1f, ring.violet.top, 0f, 0f);
        assert dusk.ringAngles()[2] == 45f : dusk.ringAngles()[2];
        HazeState desert = new HazeState();
        desert.ring(ring.look("minecraft:desert"), 1f, 0.6f, 0.8f, 1f, 10f, ring.violet.color, 1f, ring.violet.top, 0f, 0f);
        assert desert.ringAngles()[2] == 45f : desert.ringAngles()[2];
        assert angles[2] < 12f : "plains by day without the tint stays low: " + angles[2];
        // No clouds where the game has none: a fully transparent cloud colour is left alone (the End, the Nether).
        assert Sky.noClouds(new org.joml.Vector4f(1f, 1f, 1f, 0f)) && Sky.noClouds(new org.joml.Vector4f(0f, 0f, 0f, 0f));
        assert !Sky.noClouds(new org.joml.Vector4f(1f, 1f, 1f, 1f)) && !Sky.noClouds(new org.joml.Vector4f(1f, 1f, 1f, 0.01f));
        assert !Sky.noClouds(Float.valueOf(0f)) && !Sky.noClouds(new org.joml.Vector3f(0f, 0f, 0f));
        ringMesh();
        ringPipeline(args);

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

    /**
     * A band of the ring as one list of triangles: the same triangles, in the same order and with the same turning
     * sense, as the 48 fans of four corners it was drawn with until 26 December 2026.
     */
    private static void ringMesh() {
        assert HazeRing.PIECES == 48 && HazeRing.BAND_VERTICES == 288;
        int[] list = HazeRing.triangleList();
        assert list.length == 288;
        for (int piece = 0; piece < HazeRing.PIECES; piece++) {
            int first = piece * 4;
            // Vulkan's triangle fan over the vertices first .. first + 3: triangle i is (i + 1, i + 2, 0).
            for (int i = 0; i < 2; i++) {
                int at = piece * 6 + i * 3;
                assert list[at] == first + i + 1 && list[at + 1] == first + i + 2 && list[at + 2] == first
                    : "piece " + piece + ", triangle " + i;
            }
        }
        for (boolean up : new boolean[]{true, false}) {
            for (boolean oneSide : new boolean[]{true, false}) {
                float[] corners = HazeRing.corners(up, oneSide);
                assert corners.length == 48 * 4 * 4;
                double area = 0;
                for (int piece = 0; piece < HazeRing.PIECES; piece++) {
                    int at = piece * 16;
                    // Corners 0 and 1 lie on the piece's inner edge, 2 and 3 on its outer edge, on the unit cylinder.
                    for (int c = 0; c < 4; c++) {
                        float x = corners[at + c * 4], y = corners[at + c * 4 + 1], z = corners[at + c * 4 + 2];
                        float opacity = corners[at + c * 4 + 3];
                        assert Math.abs(x * x + z * z - 1.0) < 1e-6 && opacity >= 0f && opacity <= 1f;
                        assert up ? y >= 0f && y <= 1f : y <= 0f && y >= -1f;
                        if (!oneSide) assert opacity == (float) smooth(Math.abs(y)) : opacity + " at " + y;
                        else assert opacity <= (float) smooth(Math.abs(y)) && (x > 0f || opacity == 0f);
                    }
                    assert corners[at + 1] == corners[at + 5] && corners[at + 9] == corners[at + 13];
                    assert corners[at] == corners[at + 12] && corners[at + 4] == corners[at + 8];
                    area += Math.abs(corners[at + 9] - corners[at + 1]);
                }
                // 16 pieces around in each of 3 rows that together are 1 high.
                assert Math.abs(area - 16.0) < 1e-5 : area;
            }
        }
        // Seen from the middle, both bands turn the same way (so both face the camera, or neither).
        assert turn(HazeRing.corners(true, false)) == turn(HazeRing.corners(false, false));
        System.out.println("The haze ring's bands: 4 lists of 96 triangles, equal to the 192 fans");
    }

    private static double smooth(double u) {
        float f = (float) u;
        return f * f * (3f - 2f * f);
    }

    /** The sign of the first triangle's normal along the line from the middle to it; all pieces of a band share it. */
    private static int turn(float[] corners) {
        int[] list = HazeRing.triangleList();
        int sign = 0;
        for (int t = 0; t < list.length; t += 3) {
            double[][] p = new double[3][3];
            for (int k = 0; k < 3; k++) for (int d = 0; d < 3; d++) p[k][d] = corners[list[t + k] * 4 + d];
            double ux = p[1][0] - p[0][0], uy = p[1][1] - p[0][1], uz = p[1][2] - p[0][2];
            double vx = p[2][0] - p[0][0], vy = p[2][1] - p[0][1], vz = p[2][2] - p[0][2];
            double nx = uy * vz - uz * vy, nz = ux * vy - uy * vx;
            double cx = (p[0][0] + p[1][0] + p[2][0]) / 3, cz = (p[0][2] + p[1][2] + p[2][2]) / 3;
            int one = (int) Math.signum(nx * cx + nz * cz);
            assert one != 0 && (sign == 0 || one == sign) : "triangle " + t / 3;
            sign = one;
        }
        return sign;
    }

    /**
     * The ring's pipeline is the game's for the sunrise glow in everything but the kind of primitive and the name;
     * with --shaders the game's shader compiler also has to accept it.
     */
    private static void ringPipeline(String[] args) throws Exception {
        var game = net.minecraft.client.renderer.pipeline.RenderPipelines.sky(
            new net.minecraft.client.renderer.pipeline.RenderPipelines.SkyParameters(
                net.minecraft.client.renderer.SkyRenderer.SkyElement.SUNRISE_SUNSET));
        var ring = HazeRing.pipeline();
        assert game.getPrimitiveTopology() == com.mojang.renderpearl.api.pipeline.PrimitiveTopology.TRIANGLE_FAN;
        assert ring.getPrimitiveTopology() == com.mojang.renderpearl.api.pipeline.PrimitiveTopology.TRIANGLES;
        assert ring.getLocation().toString().equals("vf_atmosphere:pipeline/haze_ring") : ring.getLocation();
        assert ring.getShaders().equals(game.getShaders()) : ring.getShaders() + " " + game.getShaders();
        assert ring.getShaderDefines().equals(game.getShaderDefines());
        assert ring.getBindGroupLayouts().equals(game.getBindGroupLayouts());
        assert ring.getVertexFormatBindings().equals(game.getVertexFormatBindings());
        // Compared as text: the game's blend descriptions print their parts but are not equal to their like.
        assert ring.getColorTargetStates().toString().equals(game.getColorTargetStates().toString())
            : ring.getColorTargetStates() + " " + game.getColorTargetStates();
        assert java.util.Objects.equals(ring.getDepthStencilState(), game.getDepthStencilState());
        assert ring.isCull() == game.isCull() && ring.getPolygonMode() == game.getPolygonMode();
        assert ring.wantsDepthTexture() == game.wantsDepthTexture() && ring.pushConstantSize() == game.pushConstantSize();
        if (java.util.Arrays.asList(args).contains("--shaders")) {
            for (boolean zeroToOne : new boolean[]{false, true}) {
                TestEndVeil.compile(ring, Path.of("src/main/resources"), zeroToOne,
                    java.util.Set.of("DynamicTransforms", "Projection"));
            }
        }
        System.out.println("The haze ring's pipeline equals the game's sunrise pipeline but for triangles in place of fans");
    }
}
