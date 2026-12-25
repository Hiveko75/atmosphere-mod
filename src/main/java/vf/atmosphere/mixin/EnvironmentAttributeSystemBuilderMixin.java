package vf.atmosphere.mixin;

import net.minecraft.world.attribute.EnvironmentAttributeSystem;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vf.atmosphere.Sky;

/** After the game has put together a client world's layers of sky, fog and cloud values, the mod adds its own last. */
@Mixin(EnvironmentAttributeSystem.Builder.class)
abstract class EnvironmentAttributeSystemBuilderMixin {
    @Inject(method = "addDefaultLayers", at = @At("RETURN"))
    private void vfAtmosphere$sky(Level level, CallbackInfoReturnable<EnvironmentAttributeSystem.Builder> info) {
        if (level.isClientSide()) Sky.addLayers((EnvironmentAttributeSystem.Builder) (Object) this, level);
    }
}
