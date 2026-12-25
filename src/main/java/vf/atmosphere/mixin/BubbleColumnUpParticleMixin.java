package vf.atmosphere.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.BubbleColumnUpParticle;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vf.atmosphere.Water;

/** A bubble of a bubble column gets the water colour of its biome. */
@Mixin(BubbleColumnUpParticle.class)
abstract class BubbleColumnUpParticleMixin {
    @Inject(method = "<init>", at = @At("TAIL"))
    private void vfAtmosphere$colour(ClientLevel level, double x, double y, double z, double xd, double yd, double zd, TextureAtlasSprite sprite, float size, CallbackInfo info) {
        Water.bubble((SingleQuadParticle) (Object) this, level, x, y, z);
    }
}
