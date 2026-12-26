package vf.atmosphere;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;

/** Checks of the haze that need no running game. Run with assertions on; --shaders also uses the game's shader compiler. */
public final class TestHaze {
    public static void main(String[] args) throws Exception {
        rates();
        ring();
        resident();
        if (Arrays.asList(args).contains("--shaders")) {
            Path resources = Path.of("src/main/resources");
            for (boolean zeroToOne : new boolean[]{false, true}) {
                TestEndVeil.compile(HazeRenderer.PIPELINE, resources, zeroToOne,
                    Set.of("Fog", "Sampler0", "Sampler2", "HazeView", "HazePuffs"));
                TestEndVeil.compile(DustRenderer.PIPELINE, resources, zeroToOne,
                    Set.of("Fog", "Sampler2", "DustView", "DustGrains", "DustHeights"));
                // The pipelines that read a tick's data from a buffer on the graphics card: no blocks of spawns.
                Set<String> haze = TestEndVeil.compile(HazeRenderer.RESIDENT_PIPELINE, resources, zeroToOne,
                    Set.of("Fog", "Sampler0", "Sampler2", "HazeView", "HazeData"));
                assert !haze.contains("HazePuffs") : haze;
                Set<String> dust = TestEndVeil.compile(DustRenderer.RESIDENT_PIPELINE, resources, zeroToOne,
                    Set.of("Fog", "Sampler2", "DustView", "DustData"));
                assert !dust.contains("DustGrains") && !dust.contains("DustHeights") : dust;
            }
        }
        System.out.println("Haze checks passed");
    }

    /**
     * The buffer that stays on the graphics card: sizes, where the parts of a packet lie in it, and that a float
     * arrives bit for bit as the 32-bit number the shader reads.
     */
    private static void resident() {
        assert ResidentBuffer.TEXEL_BYTES == 16 && DustRenderer.SPAWN_TEXELS == 4 && HazeRenderer.PUFF_TEXELS == 4;
        assert DustRenderer.SHELTERED_BASE == 21600 && DustRenderer.HEIGHTS_BASE == 33600 && DustRenderer.TEXELS == 34624;
        assert HazeRenderer.TEXELS == 36000;
        // Every graphics card the game runs on can read at least 65,536 texels from such a buffer.
        assert DustRenderer.TEXELS <= 65536 && HazeRenderer.TEXELS <= 65536;

        java.nio.ByteOrder order = java.nio.ByteOrder.nativeOrder();
        float[] puffs = new float[3 * Haze.RECORD];
        for (int i = 0; i < puffs.length; i++) puffs[i] = i * 0.37f - 5f;
        java.nio.ByteBuffer buffer = java.nio.ByteBuffer.allocateDirect(HazeRenderer.TEXELS * 16).order(order);
        HazeRenderer.write(buffer, new Haze.Packet(1, 2, 3, puffs, 2));
        for (int i = 0; i < 2 * Haze.RECORD; i++) assert buffer.getInt(i * 4) == Float.floatToRawIntBits(puffs[i]) : i;
        assert buffer.getInt(2 * Haze.RECORD * 4) == 0 : "only the puffs counted are written";
        assert buffer.position() == 0 : "the buffer itself is left as it was";

        float[] open = new float[5 * AirDust.RECORD], sheltered = new float[4 * AirDust.RECORD];
        for (int i = 0; i < open.length; i++) open[i] = 1f + i;
        for (int i = 0; i < sheltered.length; i++) sheltered[i] = -1f - i;
        int[] heights = new int[AirDust.COLUMNS / 4];
        for (int i = 0; i < heights.length; i++) heights[i] = i * 0x01020305;
        buffer = java.nio.ByteBuffer.allocateDirect(DustRenderer.TEXELS * 16).order(order);
        DustRenderer.write(buffer, new AirDust.Packet(0, 0, 0, open, 4, sheltered, 3, heights, 60));
        for (int i = 0; i < 4 * AirDust.RECORD; i++) assert buffer.getFloat(i * 4) == open[i] : i;
        assert buffer.getInt(4 * AirDust.RECORD * 4) == 0 : "only the open spawns counted are written";
        int at = DustRenderer.SHELTERED_BASE * 16;
        for (int i = 0; i < 3 * AirDust.RECORD; i++) assert buffer.getFloat(at + i * 4) == sheltered[i] : i;
        assert buffer.getInt(at + 3 * AirDust.RECORD * 4) == 0;
        at = DustRenderer.HEIGHTS_BASE * 16;
        // The shader reads the height word of column index as texel (index >> 4), part (index >> 2) & 3.
        for (int index = 0; index < AirDust.COLUMNS; index += 37) {
            assert buffer.getInt(at + (index >> 4) * 16 + ((index >> 2) & 3) * 4) == heights[index >> 2] : index;
        }
        assert at + heights.length * 4 == buffer.capacity() : "the height map ends the buffer";
    }


    private static void near(double value, double expected, String what) {
        assert Math.abs(value - expected) < 1e-4 : what + ": " + value + " instead of " + expected;
    }

    /** The chance of a puff per looked-at block, worked out by hand from the resource pack's emitter lines. */
    private static void rates() {
        Haze.Kind wastes = Haze.Kind.NETHER_WASTES;
        near(wastes.rate(0, 0, 60), 0.006 * 0.55, "nether wastes at the player");
        near(wastes.rate(1024, 0, 60), (0.006 + 1.115e-4 * 1024) * 0.55, "nether wastes 32 blocks away");
        near(wastes.rate(4096, 0, 60), 0.2037 * 0.55, "nether wastes far away: the cap");
        near(wastes.rate(4096, 1.0, 60), 0.15, "nether wastes in fast flight: never above the emitter's chance");
        near(wastes.rate(4096, 0.2, 60), 0.2037 * 1.24 * 0.55, "nether wastes at 0.2 blocks a tick");
        near(wastes.rate(4096, 0, 126), 0.2037 * 0.55 * 0.5, "above the Nether's roof: half");
        near(wastes.rate(4096, 0, 160), 0, "from height 160: none");
        near(Haze.Kind.SOUL_SAND_VALLEY.rate(4096, 0, 60), 0.0857 * 0.65, "soul sand valley, cap");
        near(Haze.Kind.WARPED_FOREST.rate(400, 0, 60), (0.006 + 7.5e-5 * 400) * 0.8, "warped forest 20 blocks away");
        near(Haze.Kind.THE_END.rate(0, 0, 60), 0.006 * 0.8, "the End at the player");
        near(Haze.Kind.THE_END.rate(4096, 0, 200), 0.18 * 0.8, "the End, cap, at any height");
        near(Haze.Kind.PALE_GARDEN.rate(0, 0, 70), 0.015, "pale garden at the player");
        near(Haze.Kind.PALE_GARDEN.rate(4096, 1.0, 70), 0.75, "pale garden in fast flight");
        near(Haze.Kind.MANGROVE_SWAMP.rate(4096, 0, 70), 0.24, "mangrove swamp, cap");
        near(Haze.Kind.SWAMP.rate(4096, 0, 70), 0.04, "swamp, cap");
        near(Haze.Kind.ICE_CAVES.rate(100, 0, 0), 0.002 + 0.00003 * 100, "ice caves 10 blocks away");
        near(Haze.Kind.SULFUR_CAVES.rate(4096, 1.0, 0), 0.1, "sulfur caves in fast flight");
        // A puff is the haze of the biome it stands in, when that is of the same family as the one it started from.
        assert Haze.placed(Haze.Kind.WARPED_FOREST, Haze.Kind.CRIMSON_FOREST) == Haze.Kind.CRIMSON_FOREST;
        assert Haze.placed(Haze.Kind.SOUL_SAND_VALLEY, Haze.Kind.NETHER_WASTES) == Haze.Kind.NETHER_WASTES;
        assert Haze.placed(Haze.Kind.NETHER_WASTES, Haze.Kind.NETHER_WASTES) == Haze.Kind.NETHER_WASTES;
        assert Haze.placed(Haze.Kind.SWAMP, Haze.Kind.ICE_CAVES) == Haze.Kind.ICE_CAVES;
        assert Haze.placed(Haze.Kind.PALE_GARDEN, Haze.Kind.MANGROVE_SWAMP) == Haze.Kind.MANGROVE_SWAMP;
        assert Haze.placed(Haze.Kind.THE_END, Haze.Kind.THE_END) == Haze.Kind.THE_END;
        assert Haze.placed(Haze.Kind.SWAMP, null) == null : "no haze in a biome without haze";
        assert Haze.placed(Haze.Kind.SWAMP, Haze.Kind.MANGROVE_SWAMP) == null : "a light haze does not become a mist";
        assert Haze.placed(Haze.Kind.NETHER_WASTES, Haze.Kind.THE_END) == null;
        for (Haze.Kind kind : Haze.Kind.values()) {
            assert kind.number == kind.ordinal();
            assert kind.rate(1e9, 100, 0) <= kind.chance + 1e-12;
        }
        assert Haze.Kind.PALE_GARDEN.aspect() == 0.4f && Haze.Kind.SWAMP.aspect() == 1f;
        assert Haze.Kind.THE_END.lift() == 2.5 && Haze.Kind.MANGROVE_SWAMP.lift() == 0.5 && Haze.Kind.BASALT_DELTAS.lift() == 1.5;
        assert Haze.Kind.THE_END.limit() == 4000 && Haze.Kind.SWAMP.limit() == 2000 && Haze.Kind.PALE_GARDEN.limit() == 3000;
    }

    /** Puffs are kept for 120 ticks, written relative to the packet's block, and the oldest gives way when full. */
    private static void ring() {
        Haze.Ring ring = new Haze.Ring(4);
        float[] out = new float[8 * Haze.RECORD];
        ring.add(10, 1_000_003.5, 70.25, -2_000_001.5, 0.001, 0.002, 0.003, Haze.Kind.SOUL_SAND_VALLEY, 0x00A00050);
        assert ring.alive(9, 1_000_000, 64, -2_000_000, out, 0) == 0 : "not born yet";
        assert ring.alive(10, 1_000_000, 64, -2_000_000, out, 0) == 1;
        float[] expected = {3.5f, 6.25f, -1.5f, 0f, 0.001f, 0.002f, 0.003f, 4.0561f, 0f, 0.839f, 1f, 3f, 0x50, 0xA0, 1f, 120f};
        for (int i = 0; i < Haze.RECORD; i++) assert out[i] == expected[i] : "record entry " + i + ": " + out[i];
        assert ring.alive(129, 1_000_000, 64, -2_000_000, out, 0) == 1 && out[3] == 119f;
        assert ring.alive(130, 1_000_000, 64, -2_000_000, out, 0) == 0 : "gone after 120 ticks";
        for (int i = 0; i < 5; i++) ring.add(200 + i, i, 0, 0, 0, 0, 0, Haze.Kind.PALE_GARDEN, 0);
        assert ring.alive(204, 0, 0, 0, out, 2) == 6 : "four slots: the oldest of five gave way";
        float first = Float.MAX_VALUE;
        for (int i = 2; i < 6; i++) first = Math.min(first, out[i * Haze.RECORD]);
        assert first == 1f : "the puff of tick 200 is the one that went";
        assert out[2 * Haze.RECORD + 14] == 0.4f : "mist is squashed";
        ring.clear();
        assert ring.alive(204, 0, 0, 0, out, 0) == 0;
    }
}
