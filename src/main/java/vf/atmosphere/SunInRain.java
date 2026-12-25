package vf.atmosphere;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;

/**
 * {@code sun_in_rain}: in rain the sun and the moon stay faintly visible instead of disappearing.
 * <p>
 * The game draws the sun and the moon with one shared strength, 1 in clear weather and 0 in full rain. That number is
 * raised to {@link #LEFT} while it only rains and one of the two is up; the more it thunders, the less of it is left.
 * They stand opposite each other, so the other one is below the horizon then. Near the horizon the number goes back to
 * the game's own.
 * <p>
 * Off while a shader pack is in use: those draw their own sun and moon.
 */
public final class SunInRain {
    /** How strongly the sun and the moon are drawn in full rain (1 = as in clear weather). */
    private static final float LEFT = 0.30F;
    /** The height (sine of the angle above the horizon) where this starts and where it is complete. */
    private static final float LOW = 0.02F;
    private static final float HIGH = 0.2F;

    private SunInRain() {}

    /**
     * The strength to draw the sun and the moon with.
     *
     * @param strength   the game's own, 1 minus the rain level
     * @param sunHeight  the sine of the sun's angle above the horizon
     * @param moonHeight the same for the moon
     */
    public static float strength(float strength, float sunHeight, float moonHeight) {
        float height = Math.max(sunHeight, moonHeight);
        if (strength >= LEFT || height <= LOW || !Atmosphere.settings().sunInRain || Atmosphere.olderPresentationTweaks()) return strength;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || EndVeilRenderer.shaderPackInUse()) return strength;
        float up = Math.min(1.0F, (height - LOW) / (HIGH - LOW));
        float noThunder = 1.0F - Math.min(1.0F, Math.max(0.0F, level.getThunderLevel(1.0F)));
        return Math.max(strength, LEFT * up * noThunder);
    }
}
