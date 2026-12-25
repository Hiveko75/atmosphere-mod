package vf.atmosphere.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.WaterDropParticle;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vf.atmosphere.Water;

/** A rain drop gets the colour of its biome, or is hidden where a rain ring is drawn in its place. */
@Mixin(WaterDropParticle.class)
abstract class WaterDropParticleMixin {
    @Inject(method = "<init>", at = @At("TAIL"))
    private void vfAtmosphere$colour(ClientLevel level, double x, double y, double z, TextureAtlasSprite sprite, CallbackInfo info) {
        Water.rainDrop((SingleQuadParticle) (Object) this, level, x, y, z);
    }
}
