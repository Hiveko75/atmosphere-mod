package vf.atmosphere;

import net.minecraft.core.Holder;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.IdentityHashMap;
import java.util.Map;

/** Where dust blows and what colour it has. The numbers are those of the Atmosphere resource pack. */
final class Dust {
    private Dust() {}

    /**
     * A block that the wind lifts grains from. Chances are per random block tick at full storm. Tumbleweeds start
     * on sand and red sand only.
     */
    record Source(float ground, float storm, float red, float green, float blue, boolean savannaOnly, boolean tumbleweeds) {}

    private static final Map<Block, Source> SOURCES = new IdentityHashMap<>();
    private static final float[][] IN_THE_AIR = {
        {0.804f, 0.698f, 0.502f},   // desert
        {0.698f, 0.502f, 0.345f},   // wooded badlands
        {0.753f, 0.471f, 0.314f},   // other badlands
        {0.737f, 0.608f, 0.384f}    // savannas
    };

    static {
        Source sand = new Source(0.288f, 0.56f, 0.82f, 0.729f, 0.541f, false, true);
        SOURCES.put(Blocks.SAND, sand);
        SOURCES.put(Blocks.SUSPICIOUS_SAND, sand);
        SOURCES.put(Blocks.RED_SAND, new Source(0.288f, 0.56f, 0.745f, 0.439f, 0.275f, false, true));
        SOURCES.put(Blocks.COARSE_DIRT, new Source(0.23f, 0.448f, 0.69f, 0.549f, 0.376f, false, false));
        terracotta(Blocks.TERRACOTTA, 0.659f, 0.431f, 0.322f);
        terracotta(Blocks.DYED_TERRACOTTA.white(), 0.804f, 0.706f, 0.627f);
        terracotta(Blocks.DYED_TERRACOTTA.lightGray(), 0.627f, 0.525f, 0.478f);
        terracotta(Blocks.DYED_TERRACOTTA.brown(), 0.486f, 0.361f, 0.275f);
        terracotta(Blocks.DYED_TERRACOTTA.red(), 0.627f, 0.345f, 0.275f);
        terracotta(Blocks.DYED_TERRACOTTA.orange(), 0.69f, 0.408f, 0.243f);
        terracotta(Blocks.DYED_TERRACOTTA.yellow(), 0.745f, 0.573f, 0.314f);
        SOURCES.put(Blocks.GRASS_BLOCK, new Source(0.13f, 0.252f, 0.722f, 0.596f, 0.384f, true, false));
    }

    private static void terracotta(Block block, float red, float green, float blue) {
        SOURCES.put(block, new Source(0.202f, 0.392f, red, green, blue, false, false));
    }

    static Source source(Block block) {
        return SOURCES.get(block);
    }

    /** Deserts, badlands and savannas. */
    static boolean blowsIn(Holder<Biome> biome) {
        return biome.is(Biomes.DESERT) || biome.is(BiomeTags.IS_BADLANDS) || biome.is(BiomeTags.IS_SAVANNA);
    }

    static boolean savanna(Holder<Biome> biome) {
        return biome.is(Biomes.SAVANNA) || biome.is(Biomes.SAVANNA_PLATEAU) || biome.is(Biomes.WINDSWEPT_SAVANNA);
    }

    /** The biomes in which a source block gives off grains. */
    static boolean gives(Source source, Holder<Biome> biome) {
        if (savanna(biome)) return true;
        return !source.savannaOnly() && (biome.is(Biomes.DESERT) || biome.is(Biomes.BADLANDS)
            || biome.is(Biomes.ERODED_BADLANDS) || biome.is(Biomes.WOODED_BADLANDS));
    }

    /** Colour of the grains in the air, by biome. */
    static float[] inTheAir(Holder<Biome> biome) {
        if (biome.is(Biomes.DESERT)) return IN_THE_AIR[0];
        if (biome.is(Biomes.WOODED_BADLANDS)) return IN_THE_AIR[1];
        return IN_THE_AIR[biome.is(BiomeTags.IS_BADLANDS) ? 2 : 3];
    }
}
