package vf.atmosphere;

import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

/**
 * Storm strength and wind of one tick. Never changed after it is made, so grains may read it from any thread.
 * The wind depends only on the world's game time, so every player in a world sees the same wind.
 */
record Air(float storm, float thunder, double windX, double windZ, double time) {
    private static final SimplexNoise NOISE = new SimplexNoise(RandomSource.create(0x5ad516eeL));
    static final Air CALM = new Air(0, 0, -0.12, 0, 0);

    /**
     * Smooth noise between -1 and 1: one octave of simplex noise at twice the given coordinates, which is how the
     * Atmosphere resource pack's numbers were tuned.
     */
    static double noise(double x, double y) {
        return NOISE.get(x * 2, y * 2);
    }

    /**
     * rain and thunder are the game's rain and thunder levels. As in the Atmosphere resource pack, half their sum
     * drives the dust: "storm" rises to 1 with the rain, "thunder" from there to 1 with the thunderstorm.
     * Speeds are in blocks per tick.
     */
    static Air at(long gameTime, float rain, float thunder) {
        double t = gameTime;
        float weather = 0.5f * Math.clamp(rain, 0f, 1f) + 0.5f * Math.clamp(thunder, 0f, 1f);
        float storm = Math.clamp(weather * 2, 0f, 1f);
        float strong = Math.clamp(weather * 2 - 1, 0f, 1f);
        double angle = 0.6 * noise(t * 0.0005, 3.1) + 0.2 * noise(t * 0.004, 7.7);
        double speed = (0.12 + 0.24 * storm + 0.25 * strong) * (1 + 0.4 * noise(t * 0.03, 11.3));
        return new Air(storm, strong, -Math.cos(angle) * speed, -Math.sin(angle) * speed, t);
    }

    double speed() {
        return Math.sqrt(windX * windX + windZ * windZ);
    }

    /** How far the wind is turned at a place, in radians. Keeps the dust from flying as one straight sheet. */
    double swirl(double x, double z) {
        return 0.4 * noise(x * 0.03 + time * 0.0003, z * 0.03 - time * 0.0002);
    }

    double flowX(double swirl) {
        return windX * Math.cos(swirl) - windZ * Math.sin(swirl);
    }

    double flowZ(double swirl) {
        return windX * Math.sin(swirl) + windZ * Math.cos(swirl);
    }

    /** Brightness of a grain's colour by place, so neighbouring grains differ a little. */
    float shade(double x, double y, double z) {
        return (float) (0.86 + 0.14 * noise(x * 0.83 + time * 0.29, z * 0.83 + y * 0.61));
    }

    /** Grains live longer in calm air: 1.8 in clear weather, 1 in a full storm. */
    float calm() {
        return 1.8f - 0.8f * storm;
    }
}
