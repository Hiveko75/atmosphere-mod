package vf.atmosphere.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import net.minecraft.world.level.dimension.DimensionType;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vf.atmosphere.HazeRing;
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

    /**
     * The one texture the End sky draw binds. While End Veil reads its stars from a picture, that picture goes
     * in its place; End Veil's shader does not read the End sky texture. Otherwise the game's texture stays.
     */
    @WrapOperation(method = "renderEndSky", at = @At(value = "INVOKE",
        target = "Lcom/mojang/renderpearl/api/commands/RenderPass;setUniform(Ljava/lang/String;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Lcom/mojang/renderpearl/api/textures/GpuSampler;)V"))
    private void vfAtmosphere$endVeilStars(RenderPass pass, String name, GpuTextureView texture, GpuSampler sampler,
                                           Operation<Void> original) {
        GpuTextureView stars = EndVeilRenderer.starPicture();
        if (stars != null) original.call(pass, name, stars, EndVeilRenderer.starSampler());
        else original.call(pass, name, texture, sampler);
    }

    /**
     * The haze ring goes into the Overworld's sky pass after everything the game draws there, the game's own cover
     * below the horizon included. The sky pass draws into the sky picture that Improved Fog fades the terrain
     * into, so the far terrain fades into the ring as well.
     */
    @Inject(method = "render", at = @At("RETURN"))
    private void vfAtmosphere$hazeRing(SkyRenderState state, RenderPass pass, Vector4f fogColor, CallbackInfo info) {
        if (state.skybox != DimensionType.Skybox.OVERWORLD) return;
        HazeRing.draw(pass, state.sunAngle, fogColor);
    }
}
