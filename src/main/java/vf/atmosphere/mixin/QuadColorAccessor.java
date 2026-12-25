package vf.atmosphere.mixin;

import net.minecraft.client.particle.SingleQuadParticle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The colour a particle has now, for {@link BlackRainSplashMixin}. */
@Mixin(SingleQuadParticle.class)
public interface QuadColorAccessor {
    @Accessor("rCol")
    float vfAtmosphere$red();

    @Accessor("gCol")
    float vfAtmosphere$green();

    @Accessor("bCol")
    float vfAtmosphere$blue();
}
