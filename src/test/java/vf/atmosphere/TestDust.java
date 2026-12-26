package vf.atmosphere;

import net.minecraft.client.particle.Particle;

import java.lang.reflect.Field;

/** Checks of the parts that need no running game. Run with assertions on: java -ea vf.atmosphere.TestDust. */
public final class TestDust {
    public static void main(String[] args) throws Exception {
        wind();
        ring();
        heights();
        stormGrain();
        groundGrain();
        rainRingLight();
        System.out.println("Dust checks passed");
    }

    private static void wind() {
        double low = 1, high = -1;
        for (int i = 0; i < 200_000; i++) {
            double n = Air.noise(i * 0.137, i * 0.071 - 900);
            low = Math.min(low, n);
            high = Math.max(high, n);
        }
        assert low >= -1 && high <= 1 && low < -0.5 && high > 0.5 : "noise range " + low + " " + high;
        for (float rain = 0; rain <= 1; rain += 0.5f) {
            for (float thunder = 0; thunder <= rain; thunder += 0.5f) {
                for (long time = 0; time < 2_400_000; time += 997) {
                    Air air = Air.at(time, rain, thunder);
                    double base = 0.12 + 0.24 * air.storm() + 0.25 * air.thunder();
                    assert air.windX() < 0 : "the wind blows towards the west";
                    assert air.speed() >= base * 0.6 - 1e-9 && air.speed() <= base * 1.4 + 1e-9 : air;
                    double swirl = air.swirl(time * 0.01, -time * 0.02);
                    assert Math.abs(swirl) <= 0.4;
                    assert Math.abs(Math.hypot(air.flowX(swirl), air.flowZ(swirl)) - air.speed()) < 1e-9;
                    float shade = air.shade(time * 0.3, 70, -time * 0.1);
                    assert shade >= 0.72f - 1e-6f && shade <= 1f + 1e-6f : shade;
                }
            }
        }
        // The pack's weather stages: rain alone is a full storm without thunder, a thunderstorm is both.
        assert Air.at(5, 3f, -1f).storm() == 1f && Air.at(5, 3f, -1f).thunder() == 0f;
        assert Air.at(5, 1f, 1f).storm() == 1f && Air.at(5, 1f, 1f).thunder() == 1f;
        assert Air.at(5, 0.5f, 0f).storm() == 0.5f && Air.at(5, 0.5f, 0f).thunder() == 0f;
        assert Air.at(5, 1f, 0.5f).storm() == 1f && Air.at(5, 1f, 0.5f).thunder() == 0.5f;
        assert Air.at(5, 0.5f, 0.25f).storm() == 0.75f && Air.at(5, 0.5f, 0.25f).thunder() == 0f;
        assert Air.at(5, 0f, 0f).storm() == 0f;
        assert Air.at(123456, 1f, 0f).equals(Air.at(123456, 1f, 0f)) : "the same wind for everyone in a world";
        assert new Air(0, 0, -0.12, 0, 0).calm() == 1.8f && Math.abs(new Air(1, 0, -0.36, 0, 0).calm() - 1f) < 1e-6f;
    }

    private static void ring() {
        AirDust.Ring ring = new AirDust.Ring(3);
        float[] out = new float[3 * AirDust.RECORD];
        assert ring.alive(10, 0, 0, 0, out) == 0;
        int light = 9 * 16 | 15 * 16 << 16;   // block light 9, sky light 15
        ring.add(10, 1000.5, 70.25, -2000.75, 0.25, -0.5, 0.125, 20f, 0.8f, 0.7f, 0.5f, 42f, light);
        assert ring.alive(10, 1000, 64, -2001, out) == 1;
        float[] expected = {0.5f, 6.25f, 0.25f, 0f, 0.25f, -0.5f, 0.125f, 20f, 0.8f, 0.7f, 0.5f, 42f, 0f, 144f, 240f, 0f};
        for (int i = 0; i < expected.length; i++) assert out[i] == expected[i] : i + " " + out[i];
        assert ring.alive(29, 1000, 64, -2001, out) == 1 && out[3] == 19f;
        assert ring.alive(30, 1000, 64, -2001, out) == 0 : "gone when its life is over";
        // Far from the world's centre the places stay exact, because they are stored relative to a near block.
        ring.add(30, 29_999_000.375, 70, -29_999_000.625, 0, 0, 0, 5f, 1, 1, 1, 0, 0);
        assert ring.alive(30, 29_999_000, 70, -29_999_001, out) == 1 && out[0] == 0.375f && out[2] == 0.375f;
        // When full, the oldest spawn gives way.
        for (int i = 0; i < 4; i++) ring.add(40 + i, i, 0, 0, 0, 0, 0, 100f, 1, 1, 1, 0, 0);
        assert ring.alive(44, 0, 0, 0, out) == 3;
        float sum = out[0] + out[AirDust.RECORD] + out[2 * AirDust.RECORD];
        assert sum == 6f : "spawns 1, 2 and 3 are left, 0 was replaced: " + sum;
        ring.clear();
        assert ring.alive(44, 0, 0, 0, out) == 0;
    }

    private static void heights() {
        int[] height = new int[AirDust.COLUMNS];
        height[0] = 70;
        height[1] = -5000;              // far below: 0
        height[2] = 5000;               // far above: 255
        height[3] = 64 + 255;
        height[5] = 65;
        height[AirDust.COLUMNS - 1] = Integer.MIN_VALUE;
        int[] packed = AirDust.pack(height, 64);
        assert packed.length == 4096;
        assert packed[0] == (6 | 0 << 8 | 255 << 16 | 255 << 24) : Integer.toHexString(packed[0]);
        assert packed[1] == (0 | 1 << 8);
        assert packed[4095] >>> 24 == 0;
    }

    /** A ground grain with a floor under it and, when asked for, a wall in its way. No game is running. */
    private static final class Hopper extends Grain.OnGround {
        private final double floor;
        private boolean wall;

        Hopper(double up, double floor) {
            super(null, 0, 80, 0, -0.06, up, 0, null, 0.8f, 0.7f, 0.5f);
            this.floor = floor;
            lifetime = 60;
        }

        @Override
        net.minecraft.world.phys.Vec3 collide(net.minecraft.world.phys.Vec3 wanted) {
            double bottom = getBoundingBox().minY;
            double down = Math.max(wanted.y, floor - bottom);
            return new net.minecraft.world.phys.Vec3(wall ? 0 : wanted.x, wanted.y < 0 ? Math.min(down, 0) : wanted.y, wanted.z);
        }

        @Override
        boolean seesSky() {
            return true;
        }
    }

    /**
     * A ground grain: the height of its hop, and what it does after landing. The five heights are the ones worked
     * out from the resource pack's rules on 14 December (rules every second tick, after the game's own step).
     */
    /** A rain ring looks its light up once a tick, however often it is asked on the frames of that tick. */
    private static void rainRingLight() {
        int[] lookups = {0};
        RainRing ring = new RainRing(null, 0.5, 63.9, 0.5, new net.minecraft.client.renderer.texture.TextureAtlasSprite[RainRing.FRAMES],
                new float[]{0.5f, 0.6f, 0.7f}) {
            @Override
            int lookUpLight(float partial) {
                return 0xA0 + lookups[0]++;
            }
        };
        // Three frames in the first tick, both sides of the ring each: one lookup.
        for (int frame = 0; frame < 3; frame++) {
            assert ring.getLightCoords(frame / 3f) == 0xA0 && ring.getLightCoords(frame / 3f) == 0xA0;
        }
        assert lookups[0] == 1 : lookups[0];
        ring.tick();
        assert ring.getLightCoords(0f) == 0xA1 && ring.getLightCoords(0.5f) == 0xA1 && lookups[0] == 2 : "a new tick, a new lookup";
        // A whole life at 120 frames a second: as many lookups as ticks, not 12 a tick.
        int ticks = 2;
        while (ring.isAlive()) {
            for (int frame = 0; frame < 6; frame++) {
                ring.getLightCoords(frame / 6f);
                ring.getLightCoords(frame / 6f);
            }
            ring.tick();
            ticks++;
        }
        assert lookups[0] == ticks - 1 && ticks >= 9 && ticks <= 15 : lookups[0] + " lookups in " + ticks + " ticks";
    }

    private static void groundGrain() throws Exception {
        Field removed = Particle.class.getDeclaredField("removed");
        removed.setAccessible(true);
        Field x = Particle.class.getDeclaredField("x");
        x.setAccessible(true);
        Field y = Particle.class.getDeclaredField("y");
        y.setAccessible(true);
        Field xd = Particle.class.getDeclaredField("xd");
        xd.setAccessible(true);
        Field alpha = net.minecraft.client.particle.SingleQuadParticle.class.getDeclaredField("alpha");
        alpha.setAccessible(true);
        Air calm = Atmosphere.air();   // no game is running: -0.12 blocks per tick towards the west

        double[] up = {0.033, 0.065, 0.098, 0.143, 0.176};
        double[] peak = {0.088, 0.254, 0.516, 0.983, 1.405};
        for (int i = 0; i < up.length; i++) {
            Hopper grain = new Hopper(up[i], -1000);
            double start = y.getDouble(grain), highest = start;
            for (int tick = 0; tick < 40; tick++) {
                grain.tick();
                highest = Math.max(highest, y.getDouble(grain));
            }
            assert Math.abs(highest - start - peak[i]) < 0.0015 : "hop height for " + up[i] + ": " + (highest - start);
        }

        // Landing: the grain stays, keeps its height and drifts on with the wind, slower than in the air.
        Hopper grain = new Hopper(0.065, 79.9);
        int landed = -1;
        double height = 0;
        double[] place = new double[61];
        int ticks = 0;
        while (!removed.getBoolean(grain) && ticks < 100) {
            double before = y.getDouble(grain);
            grain.tick();
            ticks++;
            place[Math.min(ticks, 60)] = x.getDouble(grain);
            if (landed < 0 && ticks > 4 && y.getDouble(grain) == before) {
                landed = ticks;
                height = before;
            }
            if (landed >= 0 && !removed.getBoolean(grain)) {
                assert y.getDouble(grain) == height : "stays on the ground";
                assert x.getDouble(grain) < place[ticks - 1] : "still moving with the wind at tick " + ticks;
            }
        }
        assert landed > 10 && landed < 25 : "lands after its hop: " + landed;
        assert ticks == 61 : "lives its 60 ticks, on the ground for most of them: " + ticks;
        double flying = 0.7 * -calm.windX();
        double drift = (place[landed + 20] - place[landed + 30]) / 10;
        assert Math.abs(drift / flying - 0.326) < 0.03 : "drifts at about a third of its target speed: " + drift / flying;

        // A wall after landing: its sideways speed is exactly 0, it fades and is gone.
        grain = new Hopper(0.065, 79.9);
        for (int i = 0; i < 30; i++) grain.tick();
        assert !removed.getBoolean(grain);
        grain.wall = true;
        ticks = 0;
        while (!removed.getBoolean(grain) && ticks < 30) {
            grain.tick();
            ticks++;
            assert xd.getDouble(grain) == 0;
        }
        assert ticks <= 8 : "fades at a wall within a few ticks: " + ticks;
    }

    /** A storm grain in free air, then stopped by a wall. Collisions are switched off; the wall is imitated. */
    private static void stormGrain() throws Exception {
        Field physics = Particle.class.getDeclaredField("hasPhysics");
        physics.setAccessible(true);
        Field removed = Particle.class.getDeclaredField("removed");
        removed.setAccessible(true);
        Field xd = Particle.class.getDeclaredField("xd");
        xd.setAccessible(true);
        Field alpha = net.minecraft.client.particle.SingleQuadParticle.class.getDeclaredField("alpha");
        alpha.setAccessible(true);
        Field x = Particle.class.getDeclaredField("x");
        x.setAccessible(true);
        Field y = Particle.class.getDeclaredField("y");
        y.setAccessible(true);
        Air calm = Atmosphere.air();   // no game is running: -0.12 blocks per tick towards the west

        Grain grain = new Grain.InStorm(null, 0, 80, 0, calm.windX() * 0.8, 0.002, 0, null, 0.8f, 0.7f, 0.5f, 90f);
        physics.setBoolean(grain, false);
        float brightest = 0;
        int ticks = 0;
        while (!removed.getBoolean(grain) && ticks < 400) {
            grain.tick();
            ticks++;
            brightest = Math.max(brightest, alpha.getFloat(grain));
            if (ticks == 40) {
                double target = calm.flowX(calm.swirl(x.getDouble(grain), 0)) * 0.85;
                assert Math.abs(xd.getDouble(grain) - target) < 0.005 : "follows the wind: " + xd.getDouble(grain) + " " + target;
                assert Math.abs(alpha.getFloat(grain) - 0.9f) < 1e-6f;
            }
        }
        assert ticks == 92 : "flies for its 90 ticks, removed at the next steering: " + ticks;
        assert Math.abs(brightest - 0.9f) < 1e-6f;
        assert Math.abs(y.getDouble(grain) - 80) < 1.5 : "stays near its height: " + y.getDouble(grain);
        assert x.getDouble(grain) < -8 && x.getDouble(grain) > -10 : "about 0.1 blocks per tick: " + x.getDouble(grain);

        grain = new Grain.InStorm(null, 0, 80, 0, calm.windX() * 0.8, 0.002, 0, null, 0.8f, 0.7f, 0.5f, 90f);
        physics.setBoolean(grain, false);
        for (int i = 0; i < 30; i++) grain.tick();
        double before = y.getDouble(grain);
        xd.setDouble(grain, 0);          // what the game does when a wall stops the grain
        ticks = 0;
        float last = alpha.getFloat(grain);
        while (!removed.getBoolean(grain) && ticks < 100) {
            grain.tick();
            ticks++;
            assert alpha.getFloat(grain) <= last + 1e-6f : "never brighter again after the wall";
            last = alpha.getFloat(grain);
            assert xd.getDouble(grain) == 0;
        }
        assert ticks >= 24 && ticks <= 30 : "slides for 24 ticks after the first steering: " + ticks;
        double fall = before - y.getDouble(grain);
        assert fall > 1 && fall < 5 : "slides down the wall: " + fall;
    }
}
