package vf.atmosphere.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import net.minecraft.client.renderer.SkyRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import vf.atmosphere.EndVeilRenderer;

@Mixin(SkyRenderer.class)
abstract class SkyRendererMixin {
    /**
     * Change only the pipeline at the original 36-index sky-cube draw. All other sky state,
     * uniforms, textures, buffers and draw calls remain the game's.
     * WrapOperation can chain with other wrappers instead of replacing their invocation.
     */
    @WrapOperation(method = "renderEndSky", at = @At(value = "INVOKE",
        target = "Lcom/mojang/blaze3d/systems/RenderSystem;getCompiledPipeline(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lcom/mojang/renderpearl/api/pipeline/RenderPassLayout$Subpass;)Lcom/mojang/renderpearl/api/pipeline/CompiledRenderPipeline;"))
    private CompiledRenderPipeline vfAtmosphere$endVeil(RenderPipeline vanilla,
                                                        RenderPassLayout.Subpass subpass,
                                                        Operation<CompiledRenderPipeline> original) {
        try {
            RenderPipeline chosen = EndVeilRenderer.select(vanilla);
            if (chosen != vanilla) return original.call(chosen, subpass);
        } catch (RuntimeException | LinkageError e) {
            EndVeilRenderer.compilationFailed(e);
        }
        // Never catch a failure of the original pipeline or hide an unrelated renderer bug.
        return original.call(vanilla, subpass);
    }
}
