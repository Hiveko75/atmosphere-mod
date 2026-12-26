package vf.atmosphere;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Arrays;

/**
 * The dust in the air around the player. These grains never touch a block, so nothing is simulated: a spawn is
 * written down once (place, speed, lifetime, colour, light) and the vertex shader works out where its grains are.
 * Two kinds. Open grains fly under open sky and are hidden wherever they come under a roof. Sheltered grains start
 * under open sky on a path that leads under cover, and fly on until a block is in their way.
 * Everything here runs on the client tick; the drawing only ever sees finished packets.
 */
final class AirDust {
    /** Floats per spawn in a packet: place and age, speed and lifetime, colour and seed, light. */
    static final int RECORD = 16;
    /** Columns of the height map: 128 x 128 blocks around the camera. */
    static final int MAP = 128, COLUMNS = MAP * MAP;
    /** The most spawns of each kind in a packet. */
    static final int OPEN_LIMIT = 5400, SHELTERED_LIMIT = 3000;

    /**
     * What the drawing needs for one tick. Places are relative to the block (x, y, z). heights holds one byte per
     * column, the first free height above heightBase, packed four to an int. Never changed after it is made.
     */
    record Packet(int x, int y, int z, float[] open, int openCount, float[] sheltered, int shelteredCount,
                  int[] heights, int heightBase) {
        boolean isEmpty() {
            return openCount == 0 && shelteredCount == 0;
        }
    }

    /** Spawns of one kind. When full, the oldest gives way, so fresh dust keeps appearing around a fast player. */
    static final class Ring {
        final double[] place;
        final float[] rest;
        final long[] born;
        int next;

        Ring(int limit) {
            place = new double[limit * 3];
            rest = new float[limit * 10];
            born = new long[limit];
            Arrays.fill(born, Long.MIN_VALUE);
        }

        void clear() {
            Arrays.fill(born, Long.MIN_VALUE);
            next = 0;
        }

        void add(long tick, double x, double y, double z, double vx, double vy, double vz, float life,
                 float red, float green, float blue, float seed, int light) {
            int i = next;
            next = (next + 1) % born.length;
            born[i] = tick;
            place[i * 3] = x;
            place[i * 3 + 1] = y;
            place[i * 3 + 2] = z;
            int r = i * 10;
            rest[r] = (float) vx;
            rest[r + 1] = (float) vy;
            rest[r + 2] = (float) vz;
            rest[r + 3] = life;
            rest[r + 4] = red;
            rest[r + 5] = green;
            rest[r + 6] = blue;
            rest[r + 7] = seed;
            // The game's light value: block light in the low half, sky light in the high half, each 0 to 240.
            rest[r + 8] = light & 0xFFFF;
            rest[r + 9] = light >>> 16 & 0xFFFF;
        }

        /** Copies the spawns that are still alive; returns how many. */
        int alive(long tick, int ox, int oy, int oz, float[] out) {
            int n = 0;
            for (int i = 0; i < born.length; i++) {
                long age = tick - born[i];
                int r = i * 10;
                if (born[i] == Long.MIN_VALUE || age < 0 || age >= rest[r + 3]) continue;
                int o = n++ * RECORD;
                out[o] = (float) (place[i * 3] - ox);
                out[o + 1] = (float) (place[i * 3 + 1] - oy);
                out[o + 2] = (float) (place[i * 3 + 2] - oz);
                out[o + 3] = age;
                System.arraycopy(rest, r, out, o + 4, 8);
                out[o + 12] = 0;
                out[o + 13] = rest[r + 8];
                out[o + 14] = rest[r + 9];
                out[o + 15] = 0;
            }
            return n;
        }
    }

    private final Ring open = new Ring(OPEN_LIMIT), sheltered = new Ring(SHELTERED_LIMIT);
    private final float[] openOut = new float[OPEN_LIMIT * RECORD], shelteredOut = new float[SHELTERED_LIMIT * RECORD];
    private final int[] height = new int[COLUMNS], columnX = new int[COLUMNS], columnZ = new int[COLUMNS];
    private final RandomSource random = RandomSource.create();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
    private double lastX, lastY, lastZ;
    private boolean moved;
    private long tick;

    AirDust() {
        reset();
    }

    void reset() {
        open.clear();
        sheltered.clear();
        Arrays.fill(columnX, Integer.MIN_VALUE);
        moved = false;
        tick = 0;
    }

    /** Spawns this tick's dust (amount from 0 to 1) and returns the packet to draw, or null if there is none. */
    Packet tick(Minecraft client, ClientLevel level, Air air, float amount) {
        tick++;
        LocalPlayer player = client.player;
        double px = player.getX(), py = player.getY(), pz = player.getZ();
        double mx = px - lastX, my = py - lastY, mz = pz - lastZ;
        if (!moved || mx * mx + my * my + mz * mz > 4096) mx = my = mz = 0;   // first tick, or a teleport
        moved = true;
        lastX = px;
        lastY = py;
        lastZ = pz;

        BlockPos feet = player.blockPosition();
        if (amount > 0 && level.hasChunk(feet.getX() >> 4, feet.getZ() >> 4) && Dust.blowsIn(level.getBiome(feet))) {
            double speed = Math.sqrt(mx * mx + my * my + mz * mz);
            double extra = Math.max(0, speed - 0.08);
            double fast = Math.max(1 + 0.9 * extra, 3.5 * extra);
            double rise = player.onGround() ? 0 : my;
            float storm = air.storm(), thunder = air.thunder();

            // Spawned ahead of a moving player and upwind, so the dust is there when the player arrives.
            double lead = Math.min(29, 36 / (speed + 0.01)), upwind = 40 * air.calm();
            int count = Mth.floor((2 + 45 * storm + 35 * thunder) * Math.min(4, fast) * amount * 0.75 + random.nextDouble());
            for (int i = 0; i < count; i++) {
                open(level, air, px + between(-28, 28) + mx * lead - air.windX() * upwind,
                    py + between(-12, 12) + rise * lead, pz + between(-28, 28) + mz * lead - air.windZ() * upwind);
            }
            lead = Math.min(12, 20 / (speed + 0.01));
            upwind = Math.min(upwind, 4 / (air.speed() + 0.00001));
            count = Mth.floor((1 + 22 * storm + 17 * thunder) * Math.min(2, fast) * amount * 0.80 + random.nextDouble());
            for (int i = 0; i < count; i++) {
                sheltered(level, air, px + between(-28, 28) + mx * lead - air.windX() * upwind,
                    py + between(-12, 12) + rise * lead, pz + between(-28, 28) + mz * lead - air.windZ() * upwind);
            }
        }

        BlockPos eye = client.gameRenderer.mainCamera().blockPosition();
        int ox = eye.getX(), oy = eye.getY(), oz = eye.getZ();
        int openCount = open.alive(tick, ox, oy, oz, openOut);
        int shelteredCount = sheltered.alive(tick, ox, oy, oz, shelteredOut);
        if (openCount == 0 && shelteredCount == 0) return null;
        int base = oy - 96;
        return new Packet(ox, oy, oz, Arrays.copyOf(openOut, openCount * RECORD), openCount,
            Arrays.copyOf(shelteredOut, shelteredCount * RECORD), shelteredCount, heights(level, ox, oz, base), base);
    }

    private void open(ClientLevel level, Air air, double x, double y, double z) {
        pos.set(Mth.floor(x), Mth.floor(y), Mth.floor(z));
        if (level.isOutsideBuildHeight(pos) || !level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) return;
        Holder<Biome> biome = level.getBiome(pos);
        if (!Dust.blowsIn(biome) || !level.canSeeSky(pos)) return;
        double swirl = air.swirl(x, z), low = nearGround(level);
        float[] colour = Dust.inTheAir(biome);
        float shade = air.shade(x, y, z);
        open.add(tick, x, y, z,
            air.flowX(swirl) * low * between(0.8, 1.15),
            between(-0.004, 0.003) * (1 + 2 * air.storm()),
            air.flowZ(swirl) * low * between(0.8, 1.15),
            (float) between(50, 110) * air.calm(),
            tint(colour[0], shade), tint(colour[1], shade), tint(colour[2], shade),
            random.nextFloat() * 100f, LightCoordsUtil.getLightCoords(level, pos));
    }

    private void sheltered(ClientLevel level, Air air, double x, double y, double z) {
        pos.set(Mth.floor(x), Mth.floor(y), Mth.floor(z));
        if (level.isOutsideBuildHeight(pos) || !level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) return;
        Holder<Biome> biome = level.getBiome(pos);
        if (!Dust.blowsIn(biome) || !level.isEmptyBlock(pos) || !level.canSeeSky(pos)) return;
        for (int up = 1; up <= 8; up++) {
            if (!level.isEmptyBlock(probe.set(pos.getX(), pos.getY() + up, pos.getZ()))) return;
        }
        double swirl = air.swirl(x, z);
        double pace = nearGround(level) * (0.95 + 0.2 * Air.noise(x * 1.7, z * 1.7));
        double vx = air.flowX(swirl) * pace, vz = air.flowZ(swirl) * pace;
        double life = between(50, 110) * air.calm();
        // Follow the path for up to eight blocks, in eight steps: does it lead under cover, and where does it end?
        double reach = Math.min(life, 8 / (Math.sqrt(vx * vx + vz * vz) + 0.00001));
        double step = reach / 8;
        boolean cover = false;
        double end = reach;
        for (int i = 1; i <= 8; i++) {
            double t = i * step;
            probe.set(pos.getX() + Mth.floor(vx * t + 0.5), pos.getY() + Mth.floor(0.5 - 0.003 * t - 0.00005 * t * t),
                pos.getZ() + Mth.floor(vz * t + 0.5));
            if (!level.hasChunk(probe.getX() >> 4, probe.getZ() >> 4)) break;
            if (!level.canSeeSky(probe)) cover = true;
            if (end == reach) {
                BlockState state = level.getBlockState(probe);
                if (!state.isAir() && !state.is(BlockTags.REPLACEABLE)) end = (i - 0.5) * step;
            }
        }
        if (!cover) return;   // open sky all the way: the open grains show it
        float[] colour = Dust.inTheAir(biome);
        float shade = air.shade(x, y, z);
        sheltered.add(tick, x, y, z, vx, -0.003, vz, (float) end,
            tint(colour[0], shade), tint(colour[1], shade), tint(colour[2], shade),
            random.nextFloat() * 100f, LightCoordsUtil.getLightCoords(level, pos));
    }

    /** Dust is slower just above the ground: full speed only with two blocks of air below. */
    private double nearGround(ClientLevel level) {
        return level.isEmptyBlock(probe.set(pos.getX(), pos.getY() - 1, pos.getZ()))
            && level.isEmptyBlock(probe.set(pos.getX(), pos.getY() - 2, pos.getZ())) ? 1 : 0.65;
    }

    /**
     * Keeps the first free height of every column within 64 blocks of the camera and packs it for the shader.
     * A column that has just come into reach is read at once, the others chunk by chunk every eight ticks.
     */
    private int[] heights(ClientLevel level, int ox, int oz, int base) {
        int minX = ox - MAP / 2, minZ = oz - MAP / 2, maxX = minX + MAP - 1, maxZ = minZ + MAP - 1;
        for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
            for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
                LevelChunk chunk = null;
                boolean looked = false;
                boolean due = (cx + 3 * cz + tick & 7) == 0;
                int fromX = Math.max(minX, cx << 4), toX = Math.min(maxX, (cx << 4) + 15);
                int fromZ = Math.max(minZ, cz << 4), toZ = Math.min(maxZ, (cz << 4) + 15);
                for (int z = fromZ; z <= toZ; z++) {
                    for (int x = fromX; x <= toX; x++) {
                        int slot = (x & MAP - 1) + MAP * (z & MAP - 1);
                        if (!due && columnX[slot] == x && columnZ[slot] == z) continue;
                        if (!looked) {
                            chunk = level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
                            looked = true;
                        }
                        columnX[slot] = x;
                        columnZ[slot] = z;
                        height[slot] = chunk == null ? Integer.MIN_VALUE
                            : chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15) + 1;
                    }
                }
            }
        }
        return pack(height, base);
    }

    /** One byte per column: how far its first free height lies above base, from 0 to 255. Four bytes to an int. */
    static int[] pack(int[] height, int base) {
        int[] packed = new int[height.length / 4];
        for (int slot = 0; slot < height.length; slot++) {
            int above = Math.clamp((long) height[slot] - base, 0, 255);
            packed[slot >> 2] |= above << (slot & 3) * 8;
        }
        return packed;
    }

    private double between(double low, double high) {
        return low + random.nextDouble() * (high - low);
    }

    private float tint(float colour, float shade) {
        return Math.clamp(colour * shade * (float) between(0.98, 1.02), 0f, 1f);
    }
}
