package vf.atmosphere;

import java.util.Arrays;
import java.util.Locale;

/**
 * Four legs of 15 seconds at 20 ticks per second: dust off, on, on, off. The first 3 seconds of each leg are left
 * out. Frame times are the intervals between the game's world render calls, so they include the whole game; the
 * tick time is this mod's own work on the client tick (the grains that collide are ticked by the game's particle
 * engine and show only in the frame times).
 */
final class Benchmark {
    static final int LEG = 300, WARM = 60;
    static final boolean[] DUST = {false, true, true, false};
    private final Sample[] samples = {new Sample(), new Sample(), new Sample(), new Sample()};
    private int tick;

    int leg() {
        return tick / LEG;
    }

    boolean dust() {
        return DUST[leg()];
    }

    boolean done() {
        return tick >= LEG * DUST.length;
    }

    /** Counts one client tick; returns the sample that the frames of this tick belong to, or null while warming up. */
    Sample record(long nanos, int spawns) {
        Sample s = tick % LEG < WARM ? null : samples[leg()];
        if (s != null) {
            s.ticks[tick % LEG - WARM] = nanos;
            s.spawns += spawns;
        }
        tick++;
        return s;
    }

    String[] results() {
        String[] result = new String[DUST.length];
        for (int i = 0; i < result.length; i++) result[i] = samples[i].summary(i);
        return result;
    }

    static final class Sample {
        final long[] ticks = new long[LEG - WARM];
        private long[] frames = new long[16384];
        private long previous, spawns;
        private int n;

        synchronized void frame(long now) {
            if (previous != 0) {
                if (n == frames.length) frames = Arrays.copyOf(frames, n * 2);
                frames[n++] = now - previous;
            }
            previous = now;
        }

        private static double percentile(long[] sorted, double q) {
            return sorted[(int) Math.ceil(q * sorted.length) - 1] / 1e6;
        }

        synchronized String summary(int i) {
            String name = "Atmosphere test " + (i + 1) + ", dust " + (DUST[i] ? "on" : "off");
            if (n < 2) return name + ": no frames";
            long[] f = Arrays.copyOf(frames, n);
            long[] t = ticks.clone();
            Arrays.sort(f);
            Arrays.sort(t);
            return String.format(Locale.ROOT,
                "%s | frame p50/95/99 %.2f/%.2f/%.2f ms | own tick work p95 %.3f ms | %d spawns in the air | %d frames",
                name, percentile(f, .5), percentile(f, .95), percentile(f, .99), percentile(t, .95), spawns / ticks.length, n);
        }
    }
}
