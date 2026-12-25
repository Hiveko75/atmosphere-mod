package vf.atmosphere;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

import java.lang.reflect.Method;
import java.util.Objects;

/**
 * End Veil uses its own pipeline only for the vanilla End sky draw. The game still owns the cube,
 * transforms, sky pass, fog/visibility decision, and clock. No shared Minecraft shader is replaced.
 */
public final class EndVeilRenderer {
    static final String PACK_ID = "vf_atmosphere:end_veil";
    private static final Identifier ENABLED = Identifier.parse("vf_atmosphere:end_veil/enabled.json");
    private static final Identifier VANILLA_SHADER = Identifier.withDefaultNamespace("core/position_tex_color");
    private static volatile boolean enabled;
    private static volatile boolean failed;

    private EndVeilRenderer() {}

    // Always available under the mod namespace, even during a pack reload; the built-in pack is only a switch.
    static void reload(ResourceManager resources) {
        enabled = resources.getResource(ENABLED).isPresent();
        failed = false;
    }

    /** Same bind groups and render state as the 26.4.1 vanilla END_SKY pipeline. */
    static RenderPipeline pipeline() {
        return PipelineHolder.INSTANCE;
    }

    private static final class PipelineHolder {
        private static final Identifier SHADER = Identifier.parse("vf_atmosphere:core/end_veil");
        private static final RenderPipeline INSTANCE = RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
            .withLocation(Identifier.parse("vf_atmosphere:pipeline/end_veil"))
            .withVertexShader(SHADER)
            .withFragmentShader(SHADER)
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .build();
    }

    /** Called only by SkyRenderer.renderEndSky. Don't replace another mod's alternative shader. */
    public static RenderPipeline select(RenderPipeline vanilla) {
        if (!enabled || failed || Iris.active()) return vanilla;
        // The original draw calls bindDefaultUniforms, including Globals (GameTime).
        if (RenderSystem.getGlobalSettingsUniform() == null) return vanilla;
        return compatible(vanilla) ? pipeline() : vanilla;
    }

    /** Do not substitute for a pipeline whose shader, layout or render state another mod has changed. */
    static boolean compatible(RenderPipeline vanilla) {
        if (!VANILLA_SHADER.equals(vanilla.getShaders().get(ShaderType.VERTEX)) ||
            !VANILLA_SHADER.equals(vanilla.getShaders().get(ShaderType.FRAGMENT))) return false;
        RenderPipeline veil = pipeline();
        if (!veil.getBindGroupLayouts().equals(vanilla.getBindGroupLayouts()) ||
            !veil.getVertexFormatBindings().equals(vanilla.getVertexFormatBindings()) ||
            veil.getPrimitiveTopology() != vanilla.getPrimitiveTopology() ||
            !Objects.equals(veil.getDepthStencilState(), vanilla.getDepthStencilState()) ||
            veil.getPolygonMode() != vanilla.getPolygonMode() || veil.isCull() != vanilla.isCull() ||
            veil.pushConstantSize() != vanilla.pushConstantSize() ||
            !veil.getShaderDefines().equals(vanilla.getShaderDefines()) ||
            veil.getColorTargetStates().size() != vanilla.getColorTargetStates().size()) return false;
        for (int i = 0; i < veil.getColorTargetStates().size(); i++) {
            if (!veil.getColorTargetStates().get(i).equals(vanilla.getColorTargetStates().get(i))) return false;
        }
        return true;
    }

    /** Suppress further attempts until a resource reload, rather than repeatedly failing the End sky draw. */
    public static void compilationFailed(Throwable cause) {
        if (!failed) {
            failed = true;
            Atmosphere.LOG.warn("End Veil pipeline could not be compiled; using the original End sky until resource reload", cause);
        }
    }

    /**
     * Iris is optional; query its public API only when present and leave an active shader pack in charge.
     * If the API cannot be queried, conservatively use the original sky. No Iris compile-time dependency.
     */
    private static final class Iris {
        private static final boolean PRESENT = FabricLoader.getInstance().isModLoaded("iris");
        private static Object api;
        private static Method active;
        private static boolean unavailable;

        static boolean active() {
            if (!PRESENT) return false;
            if (unavailable) return true;
            try {
                if (active == null) {
                    Class<?> type = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                    Object instance = type.getMethod("getInstance").invoke(null);
                    Method method = type.getMethod("isShaderPackInUse");
                    api = instance;
                    active = method;
                }
                return (boolean) active.invoke(api);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                unavailable = true;
                Atmosphere.LOG.warn("End Veil could not query Iris; leaving the original sky in charge", e);
                return true;
            }
        }
    }
}
