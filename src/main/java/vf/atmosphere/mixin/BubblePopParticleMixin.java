package vf.atmosphere.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.BubblePopParticle;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.particle.SpriteSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vf.atmosphere.Water;

/** A popping bubble gets the water colour of its biome. */
@Mixin(BubblePopParticle.class)
abstract class BubblePopParticleMixin {
    @Inject(method = "<init>", at = @At("TAIL"))
    private void vfAtmosphere$colour(ClientLevel level, double x, double y, double z, double xd, double yd, double zd, SpriteSet sprites, CallbackInfo info) {
        Water.bubble((SingleQuadParticle) (Object) this, level, x, y, z);
    }
}
