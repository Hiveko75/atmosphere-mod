package vf.atmosphere;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Arrays;
import java.util.Map;

/**
 * The haze in the air: coloured puffs in the Nether, pink ones above the end stone of the End, and a light haze or
 * a low mist in the pale garden, swamps, mangrove swamps, sulfur caves and ice caves. A puff never touches a
 * block, so nothing is simulated: it is written down once and the vertex shader works out its place and strength
 * for every frame. Puffs start from random blocks around the player, as often and as far as the game looks at
 * blocks for its own effects. Client tick only; the drawing sees finished packets.
 */
final class Haze {
    /** Floats per puff in a packet: place and age, speed and size, colour and biome number, light and shape. */
    static final int RECORD = 16;
    /** The most puffs of each of the pack's three kinds of particle, and of all together in a packet. */
    static final int DEEP_LIMIT = 4000, HAZE_LIMIT = 2000, MIST_LIMIT = 3000, LIMIT = DEEP_LIMIT + HAZE_LIMIT + MIST_LIMIT;
    /** Every puff lives this many ticks. */
    static final float LIFE = 120;
    private static final int TRIES = 667;

    enum Where { NETHER, END, MIST, HAZE }

    /**
     * One biome's haze, with the resource pack's numbers. A looked-at block starts a puff with the chance
     * min(chance, min(cap, start + perBlock x distance squared) x a factor for a moving player x keep).
     */
    enum Kind {
        NETHER_WASTES(0, Where.NETHER, 0.15, 0.006, 1.115e-4, 0.2037, 0.55, 4.5121f, 1f, 0.490f, 0.349f),
        CRIMSON_FOREST(1, Where.NETHER, 0.12, 0.006, 8.6e-5, 0.144, 0.6, 4.2027f, 1f, 0.455f, 0.129f),
        WARPED_FOREST(2, Where.NETHER, 0.13, 0.006, 7.5e-5, 0.12, 0.8, 3f, 0.839f, 0.839f, 0.839f),
        SOUL_SAND_VALLEY(3, Where.NETHER, 0.09, 0.006, 5.83e-5, 0.0857, 0.65, 4.0561f, 0f, 0.839f, 1f),
        BASALT_DELTAS(4, Where.NETHER, 0.12, 0.006, 8.6e-5, 0.144, 0.6, 3.763f, 1f, 1f, 1f),
        THE_END(5, Where.END, 0.36, 0.006, 1.016e-4, 0.18, 0.8, 5.1f, 1f, 0.459f, 0.733f),
        PALE_GARDEN(6, Where.MIST, 0.75, 0.015, 0.000225, 0.3, 1, 3f, 0.8f, 0.8f, 0.8f),
        SWAMP(7, Where.HAZE, 0.1, 0.002, 0.00003, 0.04, 1, 3f, 0.451f, 0.718f, 0.365f),
        MANGROVE_SWAMP(8, Where.MIST, 0.6, 0.012, 0.00018, 0.24, 1, 3f, 0.769f, 1f, 0.396f),
        SULFUR_CAVES(9, Where.HAZE, 0.1, 0.002, 0.00003, 0.04, 1, 3f, 0.549f, 0.722f, 0.192f),
        ICE_CAVES(10, Where.HAZE, 0.1, 0.002, 0.00003, 0.04, 1, 3f, 0.75f, 0.88f, 1f);

        final int number;
        final Where where;
        final double chance, start, perBlock, cap, keep;
        final float size, red, green, blue;

        Kind(int number, Where where, double chance, double start, double perBlock, double cap, double keep,
             float size, float red, float green, float blue) {
            this.number = number;
            this.where = where;
            this.chance = chance;
            this.start = start;
            this.perBlock = perBlock;
            this.cap = cap;
            this.keep = keep;
            this.size = size;
            this.red = red;
            this.green = green;
            this.blue = blue;
        }

        /**
         * The chance that a looked-at block of this biome starts a puff, before the blocks around it are checked.
         * distanceSquared: flat distance from the player, squared. speed: the player's, in blocks per tick.
         */
        double rate(double distanceSquared, double speed, int y) {
            double rate = Math.min(cap, start + perBlock * distanceSquared) * Math.min(2.5, 1 + 2 * Math.max(0, speed - 0.08)) * keep;
            // Above the Nether's roof: half as much, and none from height 160.
            if (where == Where.NETHER) rate *= y >= 160 ? 0 : y >= 126 ? 0.5 : 1;
            return Math.min(chance, rate);
        }

        /** How far above the middle of its block a puff starts. */
        double lift() {
            return where == Where.END ? 2.5 : where == Where.MIST ? 0.5 : 1.5;
        }

        /** A mist puff is squashed to 0.4 of its height and does not rise. */
        float aspect() {
            return where == Where.MIST ? 0.4f : 1f;
        }

        boolean on(Settings settings) {
            return where == Where.NETHER ? settings.netherHaze : where == Where.END ? settings.endHaze : settings.overworldHaze;
        }

        int limit() {
            return where == Where.MIST ? MIST_LIMIT : where == Where.HAZE ? HAZE_LIMIT : DEEP_LIMIT;
        }
    }

    private static final Map<ResourceKey<Biome>, Kind> BIOMES = Map.ofEntries(
        Map.entry(Biomes.NETHER_WASTES, Kind.NETHER_WASTES),
        Map.entry(Biomes.CRIMSON_FOREST, Kind.CRIMSON_FOREST),
        Map.entry(Biomes.WARPED_FOREST, Kind.WARPED_FOREST),
        Map.entry(Biomes.SOUL_SAND_VALLEY, Kind.SOUL_SAND_VALLEY),
        Map.entry(Biomes.BASALT_DELTAS, Kind.BASALT_DELTAS),
        Map.entry(Biomes.THE_END, Kind.THE_END),
        Map.entry(Biomes.END_HIGHLANDS, Kind.THE_END),
        Map.entry(Biomes.END_MIDLANDS, Kind.THE_END),
        Map.entry(Biomes.END_BARRENS, Kind.THE_END),
        Map.entry(Biomes.SMALL_END_ISLANDS, Kind.THE_END),
        Map.entry(Biomes.PALE_GARDEN, Kind.PALE_GARDEN),
        Map.entry(Biomes.SWAMP, Kind.SWAMP),
        Map.entry(Biomes.MANGROVE_SWAMP, Kind.MANGROVE_SWAMP),
        Map.entry(Biomes.SULFUR_CAVES, Kind.SULFUR_CAVES),
        Map.entry(Biomes.ICE_CAVES, Kind.ICE_CAVES));

    static Kind kind(Holder<Biome> biome) {
        return biome.unwrapKey().map(BIOMES::get).orElse(null);
    }

    /** What the drawing needs for one tick. Places are relative to the block (x, y, z). Never changed after it is made. */
    record Packet(int x, int y, int z, float[] puffs, int count) {}

    /** The puffs of one kind of particle of the pack. When full, the oldest gives way. */
    static final class Ring {
        private static final int REST = 12;
        final double[] place;
        final float[] rest;
        final long[] born;
        int next;

        Ring(int limit) {
            place = new double[limit * 3];
            rest = new float[limit * REST];
            born = new long[limit];
            clear();
        }

        void clear() {
            Arrays.fill(born, Long.MIN_VALUE);
            next = 0;
        }

        void add(long tick, double x, double y, double z, double vx, double vy, double vz, Kind kind, int light) {
            int i = next;
            next = (next + 1) % born.length;
            born[i] = tick;
            place[i * 3] = x;
            place[i * 3 + 1] = y;
            place[i * 3 + 2] = z;
            int r = i * REST;
            rest[r] = (float) vx;
            rest[r + 1] = (float) vy;
            rest[r + 2] = (float) vz;
            rest[r + 3] = kind.size;
            rest[r + 4] = kind.red;
            rest[r + 5] = kind.green;
            rest[r + 6] = kind.blue;
            rest[r + 7] = kind.number;
            // The game's light value: block light in the low half, sky light in the high half, each 0 to 240.
            rest[r + 8] = light & 0xFFFF;
            rest[r + 9] = light >>> 16 & 0xFFFF;
            rest[r + 10] = kind.aspect();
            rest[r + 11] = LIFE;
        }

        /** Adds the puffs that are still alive to out, from slot n on; returns the new count. */
        int alive(long tick, int ox, int oy, int oz, float[] out, int n) {
            for (int i = 0; i < born.length; i++) {
                long age = tick - born[i];
                if (born[i] == Long.MIN_VALUE || age < 0 || age >= LIFE) continue;
                int o = n++ * RECORD;
                out[o] = (float) (place[i * 3] - ox);
                out[o + 1] = (float) (place[i * 3 + 1] - oy);
                out[o + 2] = (float) (place[i * 3 + 2] - oz);
                out[o + 3] = age;
                System.arraycopy(rest, i * REST, out, o + 4, REST);
            }
            return n;
        }
    }

    // As in the pack: Nether and End puffs 4,000 each (only one of the two can be in use), haze 2,000, mist 3,000.
    private final Ring deep = new Ring(DEEP_LIMIT), haze = new Ring(HAZE_LIMIT), mist = new Ring(MIST_LIMIT);
    private final float[] out = new float[LIMIT * RECORD];
    private final RandomSource random = RandomSource.create();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
    private double lastX, lastY, lastZ;
    private boolean moved;
    private boolean near;
    private int untilLook;
    private long tick;

    void reset() {
        deep.clear();
        haze.clear();
        mist.clear();
        moved = false;
        near = false;
        untilLook = 0;
    }

    /** Starts this tick's puffs and returns the packet to draw, or null when there is no puff. */
    Packet tick(Minecraft client, ClientLevel level, Settings settings) {
        tick++;
        LocalPlayer player = client.player;
        double px = player.getX(), py = player.getY(), pz = player.getZ();
        double mx = px - lastX, my = py - lastY, mz = pz - lastZ;
        if (!moved || mx * mx + my * my + mz * mz > 4096) mx = my = mz = 0;   // first tick, or a teleport
        moved = true;
        lastX = px;
        lastY = py;
        lastZ = pz;

        int bx = player.getBlockX(), by = player.getBlockY(), bz = player.getBlockZ();
        boolean any = settings.netherHaze || settings.endHaze || settings.overworldHaze;
        if (--untilLook <= 0) {
            untilLook = 20;
            near = any && hazeBiomeNear(level, settings, bx, by, bz);
        }
        if (near && any) {
            double speed = Math.sqrt(mx * mx + my * my + mz * mz);
            double rise = player.onGround() ? 0 : my;
            for (int i = 0; i < TRIES; i++) {
                look(level, settings, px, pz, bx, by, bz, 16, mx, rise, mz, speed);
                look(level, settings, px, pz, bx, by, bz, 32, mx, rise, mz, speed);
            }
        }
        int count = deep.alive(tick, bx, by, bz, out, 0);
        count = haze.alive(tick, bx, by, bz, out, count);
        count = mist.alive(tick, bx, by, bz, out, count);
        return count == 0 ? null : new Packet(bx, by, bz, Arrays.copyOf(out, count * RECORD), count);
    }

    /**
     * Is a biome with haze within reach? Checked once a second on a grid of 25 points at three heights, because
     * the cave biomes lie under other biomes.
     */
    private boolean hazeBiomeNear(ClientLevel level, Settings settings, int px, int py, int pz) {
        for (int dy = -24; dy <= 24; dy += 24) {
            for (int dx = -32; dx <= 32; dx += 16) {
                for (int dz = -32; dz <= 32; dz += 16) {
                    pos.set(px + dx, py + dy, pz + dz);
                    if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) continue;
                    Kind kind = kind(level.getBiome(pos));
                    if (kind != null && kind.on(settings)) return true;
                }
            }
        }
        return false;
    }

    private void look(ClientLevel level, Settings settings, double playerX, double playerZ, int px, int py, int pz,
                      int reach, double mx, double rise, double mz, double speed) {
        pos.set(px + random.nextInt(reach) - random.nextInt(reach),
            py + random.nextInt(reach) - random.nextInt(reach),
            pz + random.nextInt(reach) - random.nextInt(reach));
        BlockState state = level.getBlockState(pos);
        boolean air = state.is(Blocks.AIR), caveAir = state.is(Blocks.CAVE_AIR), endStone = state.is(Blocks.END_STONE);
        if (!air && !caveAir && !endStone) return;
        Kind kind = kind(level.getBiome(pos));
        if (kind == null || !kind.on(settings)) return;
        // The End's puffs start from end stone, the Nether's from air, the Overworld's from air and cave air.
        if (kind.where == Where.END ? !endStone : kind.where == Where.NETHER ? !air : endStone) return;

        double cx = pos.getX() + 0.5, cz = pos.getZ() + 0.5;
        double chance = kind.rate((cx - playerX) * (cx - playerX) + (cz - playerZ) * (cz - playerZ), speed, pos.getY());
        if (chance <= 0 || random.nextDouble() >= chance || !fits(level, kind)) return;

        // Started ahead of a moving player, 10 to 25 ticks of the way and at most 30 blocks, so the haze is there
        // on arrival. The pack draws a number of its own for each direction.
        double ahead = 30 / (speed + 0.01);
        double x = pos.getX() + mx * Math.min(between(10, 25), ahead);
        double y = pos.getY() + 0.5 + kind.lift() + rise * Math.min(between(10, 25), ahead);
        double z = pos.getZ() + mz * Math.min(between(10, 25), ahead);
        probe.set((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
        // The puff is the haze of the biome it stands in, not of the one it was started from: flying from the
        // warped forest into the crimson forest, no blue puff is put into the red. (The pack keeps the colour of
        // the block it started from.) Where the chunk has not arrived, the biome is not known and the puff stays.
        if (level.hasChunk(probe.getX() >> 4, probe.getZ() >> 4)) {
            kind = placed(kind, kind(level.getBiome(probe)));
            if (kind == null) return;
        }
        int light = level.isOutsideBuildHeight(probe) ? LightCoordsUtil.pack(0, 15) : LightCoordsUtil.getLightCoords(level, probe);
        Ring ring = kind.where == Where.MIST ? mist : kind.where == Where.HAZE ? haze : deep;
        ring.add(tick, x, y, z, drift(), kind.where == Where.MIST ? 0 : 0.001, drift(), kind, light);
    }

    /**
     * The haze a puff is, by the biome it was started from and the biome at its own place: the haze of its place
     * when that is of the same family (another Nether biome; another of the Overworld's light hazes; another of
     * its mists). No puff where its place has no haze or one of another family, which starts its own.
     */
    static Kind placed(Kind started, Kind there) {
        return there != null && there.where == started.where ? there : null;
    }

    /** The blocks around a looked-at block that its kind of haze asks for. */
    private boolean fits(ClientLevel level, Kind kind) {
        return switch (kind.where) {
            case NETHER -> true;
            // Two blocks above the end stone there is air.
            case END -> empty(level, 2);
            // On a block that is neither air nor leaves, with two blocks of air above.
            case MIST -> {
                BlockState below = level.getBlockState(probe.set(pos.getX(), pos.getY() - 1, pos.getZ()));
                yield !below.isAir() && !below.is(BlockTags.LEAVES) && empty(level, 1) && empty(level, 2);
            }
            // Two blocks of air below and something within the three under those, four blocks of air above.
            case HAZE -> empty(level, -1) && empty(level, -2) && !(empty(level, -3) && empty(level, -4) && empty(level, -5))
                && empty(level, 1) && empty(level, 2) && empty(level, 3) && empty(level, 4);
        };
    }

    private boolean empty(ClientLevel level, int up) {
        return level.isEmptyBlock(probe.set(pos.getX(), pos.getY() + up, pos.getZ()));
    }

    /** A puff hardly moves: at most 0.16 blocks along each direction in its life. */
    private double drift() {
        return (random.nextDouble() / 75 + 0.00033) * 0.1;
    }

    private double between(double low, double high) {
        return low + random.nextDouble() * (high - low);
    }
}
