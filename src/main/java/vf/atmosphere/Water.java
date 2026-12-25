package vf.atmosphere;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.particle.WaterDropParticle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;

import java.util.Collection;

/**
 * Rain and bubbles in the colour of their biome, and no rain drops where rain rings are drawn. The game's own rain
 * drop and bubble particles get their colour when they are made (see the mixin package). The grey textures they
 * need come from two resource packs inside the mod, "Rain look" and "Water-coloured bubbles"; a colour is only
 * given while its pack is switched on.
 */
public final class Water {
    static final String RAIN_LOOK = "vf_atmosphere:rain_look";
    static final String BUBBLES = "vf_atmosphere:bubbles";
    static final String END_VEIL = "vf_atmosphere:end_veil";

    private static volatile boolean rainLook, bubbles, rainRings;

    private Water() {}

    /** Called after resource packs were loaded and when a setting changes. */
    static void refresh(boolean packDraws) {
        Collection<String> chosen = Minecraft.getInstance().getResourcePackRepository().getSelectedIds();
        rainLook = !packDraws && chosen.contains(RAIN_LOOK);
        bubbles = !packDraws && chosen.contains(BUBBLES);
        rainRings = !packDraws && Atmosphere.settings().rainRings;
    }

    static boolean rainRings() {
        return rainRings;
    }

    /** Colour of rain drops and rain rings by biome: greenish in swamps, light blue elsewhere. */
    static float[] rain(Holder<Biome> biome) {
        if (biome.is(Biomes.SWAMP)) return SWAMP;
        return biome.is(Biomes.MANGROVE_SWAMP) ? MANGROVE : ELSEWHERE;
    }

    private static final float[] SWAMP = {0.672f, 0.793f, 0.604f};
    private static final float[] MANGROVE = {0.599f, 0.781f, 0.690f};
    private static final float[] ELSEWHERE = {0.692f, 0.713f, 0.800f};

    /** A rain drop the game has just made: hidden on water where rings are drawn, else coloured by its biome. */
    public static void rainDrop(SingleQuadParticle drop, ClientLevel level, double x, double y, double z) {
        if (drop.getClass() != WaterDropParticle.class) return;   // not the splashes of boats and fishing
        BlockPos pos = BlockPos.containing(x, y, z);
        if (rainRings && !level.getFluidState(pos).isEmpty()) {
            drop.scale(0f);
            drop.remove();
        } else if (rainLook) {
            float[] colour = rain(level.getBiome(pos));
            drop.setColor(colour[0], colour[1], colour[2]);
        }
    }

    /** A bubble the game has just made: the water colour of its biome, lightened. */
    public static void bubble(SingleQuadParticle bubble, ClientLevel level, double x, double y, double z) {
        if (!bubbles) return;
        int water = level.getBiome(BlockPos.containing(x, y, z)).value().getWaterColor();
        bubble.setColor((water >> 16 & 255) / 255f * 0.6f + 0.4f, (water >> 8 & 255) / 255f * 0.6f + 0.4f,
            (water & 255) / 255f * 0.6f + 0.4f);
    }
}
