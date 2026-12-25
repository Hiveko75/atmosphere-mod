package vf.atmosphere.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import vf.atmosphere.BlackRain;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Black rain: the colour of each column of rain. The game asks once per column for white
 * with the column's strength as alpha and gives that to its four corners.
 */
@Mixin(WeatherEffectRenderer.class)
public abstract class BlackRainMixin {
    @ModifyExpressionValue(method = "prepareInstances",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/ARGB;white(F)I"))
    private int vfAtmosphere$blackRain(int color, @Local WeatherEffectRenderer.ColumnInstance column,
            @Local(argsOnly = true) Vec3 camera, @Local(argsOnly = true) int radius,
            @Local(argsOnly = true, ordinal = 0) float maxAlpha) {
        return BlackRain.column(color, column.x(), column.z(), camera, radius, maxAlpha);
    }
}
