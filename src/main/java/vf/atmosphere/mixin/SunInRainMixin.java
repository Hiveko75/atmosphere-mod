package vf.atmosphere.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import vf.atmosphere.SunInRain;
import net.minecraft.client.renderer.SkyRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Sun and moon in the rain: the strength the sun and the moon are drawn with, the fourth
 * of this method's five numbers (sun, moon and star angle, this one, star brightness). The first two are the angles of
 * the sun and the moon, 0 when they are straight up. The stars have their own number and stay hidden in rain. Changed
 * where the method starts, so that a mod which draws the sun or the moon itself after it, as Atmospherics does, gets
 * the same number.
 */
@Mixin(SkyRenderer.class)
public abstract class SunInRainMixin {
    @ModifyVariable(method = "renderSunMoonAndStars", at = @At("HEAD"), argsOnly = true, ordinal = 3)
    private float vfAtmosphere$sunInRain(float strength, @Local(argsOnly = true, ordinal = 0) float sunAngle,
            @Local(argsOnly = true, ordinal = 1) float moonAngle) {
        return SunInRain.strength(strength, (float) Math.cos(sunAngle), (float) Math.cos(moonAngle));
    }
}
