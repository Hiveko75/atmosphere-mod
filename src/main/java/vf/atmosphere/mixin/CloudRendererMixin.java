package vf.atmosphere.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.renderer.CloudRenderer;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vf.atmosphere.Clouds;

/**
 * Soft clouds and the light on them: the game's cloud draw with the mod's pipeline in place of the game's. The
 * mesh, the cloud colour, the fog and the draw calls remain the game's.
 */
@Mixin(CloudRenderer.class)
abstract class CloudRendererMixin {
    /** Before the frame's passes: the values the light needs. */
    @Inject(method = "prepare(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V", at = @At("HEAD"))
    private void vfAtmosphere$values(int color, CloudStatus status, float height, int distance, Vec3 camera, long time, float partial, CallbackInfo info) {
        Clouds.prepare();
    }

    @WrapOperation(method = "render(Lnet/minecraft/client/CloudStatus;Lcom/mojang/renderpearl/api/commands/RenderPass;)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/pipeline/RenderPipelines;clouds(Lnet/minecraft/client/renderer/pipeline/RenderPipelines$CloudParameters;)Lcom/mojang/blaze3d/pipeline/RenderPipeline;"))
    private RenderPipeline vfAtmosphere$pipeline(RenderPipelines.CloudParameters parameters, Operation<RenderPipeline> original) {
        RenderPipeline vanilla = original.call(parameters);
        try {
            return Clouds.select(vanilla, parameters.hasBackFaceCulling());
        } catch (RuntimeException | LinkageError e) {
            Clouds.fail(e);
            return vanilla;
        }
    }

    @Inject(method = "render(Lnet/minecraft/client/CloudStatus;Lcom/mojang/renderpearl/api/commands/RenderPass;)V",
        at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;bindDefaultUniforms(Lcom/mojang/renderpearl/api/commands/RenderPass;)V", shift = At.Shift.AFTER))
    private void vfAtmosphere$bind(CloudStatus status, RenderPass pass, CallbackInfo info) {
        Clouds.bind(pass);
    }
}
