package vf.atmosphere;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.phys.Vec3;

/**
 * {@code black_rain}: in the pale garden the rain and its splashes are a very dark grey. It came from Presentation
 * Tweaks, which had it until 25 December 2026. Modded biomes that carry the common tag {@code c:primary_wood_type/pale_oak} count too.
 * <p>
 * Only the colour the rain is drawn with changes, not the light it takes from its place, so it still gets darker at
 * night and brighter beside a torch. Shader packs that use the colour the game gives the rain show it as well.
 * <p>
 * At the edge of the biome the colour changes over {@link #REACH} blocks to each side. The ground is divided into cells
 * of 4x4 blocks, each with the biome of a block in its middle; the share of pale garden cells in the square around a
 * place is how dark the rain is there.
 */
public final class BlackRain {
    /** Whether this Minecraft version has the pale garden. */
    public static final boolean AVAILABLE = true;

    /** The grey of the rain, the same amount of red, green and blue (0 to 1). */
    private static final float GREY = 32.0F / 255.0F;
    /** Half the width of the square that is looked at, in blocks. It touches at most three cells per side. */
    private static final int REACH = 4;
    /** The strength the game draws rain with; the same method draws snow, with 0.8. */
    private static final float RAIN_ALPHA = 1.0F;

    private static final TagKey<Biome> PALE_OAK = TagKey.create(Registries.BIOME,
            Identifier.fromNamespaceAndPath("c", "primary_wood_type/pale_oak"));

    // The cells around the camera, read once per tick. Render thread only.
    private static long cellsTime = Long.MIN_VALUE;
    private static int cellsX;
    private static int cellsY;
    private static int cellsZ;
    private static int cellsSize;
    private static boolean[] cells = new boolean[0];
    private static boolean anyPale;

    private BlackRain() {}

    /** Switched on, and not beside an older Presentation Tweaks that still colours the rain itself. */
    private static boolean on() {
        return Atmosphere.settings().blackRain && !Atmosphere.olderPresentationTweaks();
    }

    /**
     * The colour of one column of rain. Asked on the render thread, for every column in every frame.
     *
     * @param color    the game's colour: white, with the strength of the column as alpha
     * @param maxAlpha the strength the game draws this kind of weather with
     */
    public static int column(int color, int x, int z, Vec3 camera, int radius, float maxAlpha) {
        if (maxAlpha != RAIN_ALPHA || !on()) return color;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return color;
        readCells(level, camera, radius);
        if (!anyPale) return color;
        float dark = share(x + 0.5, z + 0.5, BlackRain::cell);
        if (dark <= 0.0F) return color;
        int grey = Math.round(Mth.lerp(dark, 255.0F, 255.0F * GREY));
        return color & 0xFF000000 | grey << 16 | grey << 8 | grey;
    }

    /**
     * How dark a splash is, 0 (as it was) to 1 (the grey of the rain). Reads the biomes itself, so it can be asked
     * on another thread: AsyncParticles spawns the splashes on its own.
     */
    public static float splash(double x, double y, double z) {
        if (!on()) return 0.0F;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return 0.0F;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int blockY = Mth.floor(y);
        return share(x, z, (cellX, cellZ) -> isPale(level, pos, cellX, blockY, cellZ));
    }

    /** One part (red, green or blue) of a splash's colour. */
    public static float mix(float color, float dark) {
        return Mth.lerp(dark, color, GREY);
    }

    private static boolean isPale(ClientLevel level, BlockPos.MutableBlockPos pos, int cellX, int y, int cellZ) {
        Holder<Biome> biome = level.getBiome(pos.set(cellX * 4 + 2, y, cellZ * 4 + 2));
        return biome.is(Biomes.PALE_GARDEN) || biome.is(PALE_OAK);
    }

    private interface Cells {
        boolean pale(int cellX, int cellZ);
    }

    /** The share of pale garden in the square around a place, 0 to 1. */
    private static float share(double x, double z, Cells cells) {
        double west = x - REACH;
        double north = z - REACH;
        int firstX = Mth.floor(west / 4.0);
        int firstZ = Mth.floor(north / 4.0);
        double area = 0.0;
        for (int cellX = firstX; cellX <= firstX + 2; cellX++) {
            double width = overlap(west, cellX);
            if (width <= 0.0) continue;
            for (int cellZ = firstZ; cellZ <= firstZ + 2; cellZ++) {
                double depth = overlap(north, cellZ);
                if (depth > 0.0 && cells.pale(cellX, cellZ)) area += width * depth;
            }
        }
        return (float) (area / (4.0 * REACH * REACH));
    }

    /** How many blocks of a cell lie in the square that starts at this coordinate. */
    private static double overlap(double start, int cell) {
        return Math.min(start + 2 * REACH, cell * 4.0 + 4.0) - Math.max(start, cell * 4.0);
    }

    private static boolean cell(int cellX, int cellZ) {
        int x = cellX - cellsX;
        int z = cellZ - cellsZ;
        return x >= 0 && z >= 0 && x < cellsSize && z < cellsSize && cells[x * cellsSize + z];
    }

    /** Reads the cells the rain around the camera can need, unless that was done in this tick already. */
    private static void readCells(ClientLevel level, Vec3 camera, int radius) {
        int fromX = Math.floorDiv(Mth.floor(camera.x) - radius - REACH, 4);
        int fromZ = Math.floorDiv(Mth.floor(camera.z) - radius - REACH, 4);
        int y = Mth.floor(camera.y);
        int size = (2 * (radius + REACH) + 1) / 4 + 2;
        long time = level.getGameTime();
        if (time == cellsTime && fromX == cellsX && fromZ == cellsZ && y == cellsY && size == cellsSize) return;
        if (cells.length != size * size) cells = new boolean[size * size];
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        boolean any = false;
        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                boolean pale = isPale(level, pos, fromX + x, y, fromZ + z);
                cells[x * size + z] = pale;
                any |= pale;
            }
        }
        cellsTime = time;
        cellsX = fromX;
        cellsY = y;
        cellsZ = fromZ;
        cellsSize = size;
        anyPale = any;
    }
}
