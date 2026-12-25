package vf.atmosphere;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;

/** Checks of the haze that need no running game. Run with assertions on; --shaders also uses the game's shader compiler. */
public final class TestHaze {
    public static void main(String[] args) throws Exception {
        rates();
        ring();
        if (Arrays.asList(args).contains("--shaders")) {
            Path resources = Path.of("src/main/resources");
            for (boolean zeroToOne : new boolean[]{false, true}) {
                TestEndVeil.compile(HazeRenderer.PIPELINE, resources, zeroToOne,
                    Set.of("Fog", "Sampler0", "Sampler2", "HazeView", "HazePuffs"));
                TestEndVeil.compile(DustRenderer.PIPELINE, resources, zeroToOne,
                    Set.of("Fog", "Sampler2", "DustView", "DustGrains", "DustHeights"));
            }
        }
        System.out.println("Haze checks passed");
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
