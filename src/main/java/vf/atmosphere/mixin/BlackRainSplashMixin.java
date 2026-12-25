package vf.atmosphere.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import vf.atmosphere.BlackRain;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Black rain: the splashes where the rain hits the ground. The priority is above the
 * normal 1000, so this runs after Polytone has given the particle the colour a resource pack sets for it.
 */
@Mixin(value = ParticleEngine.class, priority = 1100)
public abstract class BlackRainSplashMixin {
    @ModifyReturnValue(method = "makeParticle", at = @At("RETURN"))
    private Particle vfAtmosphere$blackSplash(Particle particle, @Local(argsOnly = true) ParticleOptions options,
            @Local(argsOnly = true, ordinal = 0) double x, @Local(argsOnly = true, ordinal = 1) double y,
            @Local(argsOnly = true, ordinal = 2) double z) {
        if (options.getType() == ParticleTypes.RAIN && particle instanceof SingleQuadParticle quad) {
            float dark = BlackRain.splash(x, y, z);
            if (dark > 0.0F) {
                QuadColorAccessor color = (QuadColorAccessor) quad;
                quad.setColor(BlackRain.mix(color.vfAtmosphere$red(), dark),
                        BlackRain.mix(color.vfAtmosphere$green(), dark),
                        BlackRain.mix(color.vfAtmosphere$blue(), dark));
            }
        }
        return particle;
    }
}
