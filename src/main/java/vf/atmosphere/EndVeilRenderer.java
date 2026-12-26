package vf.atmosphere;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.Reader;
import java.lang.reflect.Method;
import java.util.Objects;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * End Veil uses its own pipeline only for the vanilla End sky draw. The game still owns the cube,
 * transforms, sky pass, fog/visibility decision, and clock. No shared Minecraft shader is replaced.
 *
 * <p>The stars come to the shader in one of two ways, chosen by {@code end_veil_stars} in the settings file:
 * {@code texture} (the default) hands the two star tables over as a small picture in place of the End sky
 * texture, which this shader never reads; {@code tables} keeps them inside the shader. Both draw the same sky.
 * A shader built for Vulkan fills tables in again for every pixel unless the graphics driver removes that, which
 * the picture avoids.
 */
public final class EndVeilRenderer {
    static final String PACK_ID = "vf_atmosphere:end_veil";
    private static final Identifier ENABLED = Identifier.parse("vf_atmosphere:end_veil/enabled.json");
    private static final Identifier VANILLA_SHADER = Identifier.withDefaultNamespace("core/position_tex_color");
    private static final Identifier TABLES = Identifier.parse("vf_atmosphere:shaders/include/end_veil_tables.glsl");
    /** The define that makes the shader read the stars from the picture. */
    static final String STAR_TEXTURE = "END_VEIL_STAR_TEXTURE";
    private static volatile boolean enabled;
    private static volatile boolean failed;
    private static GpuTexture starTexture;
    private static GpuTextureView starView;
    /** Set while the End sky draw in progress uses the pipeline that reads the picture. Render thread only. */
    private static boolean drawingWithStarTexture;
    /** Set while the End sky draw in progress uses one of End Veil's pipelines. Render thread only. */
    private static boolean drawingVeil;
    /** The End flash of the sky being drawn: its strength (0 for none) and the game's two angles in degrees. */
    private static float flashIntensity, flashXAngle, flashYAngle;
    /** Set once this sky's End Veil draw has been given the flash; the game's flash picture is then left out. */
    private static boolean flashInVeil;
    /** Set when handing the flash to the shader failed; the game then draws its picture, until a resource reload. */
    private static boolean flashFailed;

    private EndVeilRenderer() {}

    // Always available under the mod namespace, even during a pack reload; the built-in pack is only a switch.
    static void reload(ResourceManager resources) {
        enabled = resources.getResource(ENABLED).isPresent();
        failed = false;
        flashFailed = false;
        drawingWithStarTexture = false;
        closeStarTexture();
        if (!enabled) return;
        try {
            String shader;
            try (Reader in = resources.getResourceOrThrow(TABLES).openAsReader()) {
                StringBuilder text = new StringBuilder();
                char[] part = new char[8192];
                for (int n; (n = in.read(part)) >= 0; ) text.append(part, 0, n);
                shader = text.toString();
            }
            uploadStars(EndVeilStars.parse(shader));
        } catch (Exception | LinkageError e) {
            closeStarTexture();
            Atmosphere.LOG.warn("End Veil could not make its star picture; with end_veil_stars=texture the game's own End sky is drawn", e);
        }
    }

    /** One entry in each pixel, byte for byte: the same way the game fills its own small textures. */
    private static void uploadStars(int[] entries) {
        int height = EndVeilStars.height(entries.length);
        GpuDevice device = RenderSystem.getDevice();
        starTexture = device.createTexture(() -> "End Veil stars", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
            GpuFormat.RGBA8_UNORM, EndVeilStars.WIDTH, height, 1, 1);
        starView = device.createTextureView(starTexture);
        try (NativeImage image = new NativeImage(EndVeilStars.WIDTH, height, true)) {
            for (int i = 0; i < entries.length; i++) {
                image.setPixelABGR(i % EndVeilStars.WIDTH, i / EndVeilStars.WIDTH, entries[i]);
            }
            image.writeToGpuTexture(device.createCommandEncoder(), starTexture);
        }
    }

    private static void closeStarTexture() {
        if (starView != null) starView.close();
        if (starTexture != null) starTexture.close();
        starView = null;
        starTexture = null;
    }

    /** Same bind groups and render state as the 26.4.1 vanilla END_SKY pipeline. The stars are tables in the shader. */
    static RenderPipeline pipeline() {
        return PipelineHolder.INSTANCE;
    }

    /** The same pipeline with the stars read from the picture bound as Sampler0. */
    static RenderPipeline starTexturePipeline() {
        return PipelineHolder.STAR_TEXTURE_INSTANCE;
    }

    private static final class PipelineHolder {
        private static final Identifier SHADER = Identifier.parse("vf_atmosphere:core/end_veil");
        private static final RenderPipeline INSTANCE = builder("vf_atmosphere:pipeline/end_veil").build();
        private static final RenderPipeline STAR_TEXTURE_INSTANCE =
            builder("vf_atmosphere:pipeline/end_veil_star_texture").withShaderDefine(STAR_TEXTURE).build();

        private static RenderPipeline.Builder builder(String location) {
            return RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                .withLocation(Identifier.parse(location))
                .withVertexShader(SHADER)
                .withFragmentShader(SHADER)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS);
        }
    }

    /** Called only by SkyRenderer.renderEndSky. Don't replace another mod's alternative shader. */
    public static RenderPipeline select(RenderPipeline vanilla) {
        drawingWithStarTexture = false;
        drawingVeil = false;
        if (!enabled || failed || Iris.active()) return vanilla;
        // The original draw calls bindDefaultUniforms, including Globals (GameTime).
        if (RenderSystem.getGlobalSettingsUniform() == null) return vanilla;
        if (!compatible(vanilla)) return vanilla;
        if (Atmosphere.settings().endVeilStarTables) {
            drawingVeil = true;
            return pipeline();
        }
        // Without the picture the game's own sky is drawn, not the tables: the picture is there to avoid them.
        if (starView == null) return vanilla;
        drawingWithStarTexture = true;
        drawingVeil = true;
        return starTexturePipeline();
    }

    /**
     * Called at the start of every sky the game draws, with that sky's End flash (strength 0 where there is
     * none, as in every sky but the End's).
     */
    public static void sky(float intensity, float xAngle, float yAngle) {
        drawingVeil = false;
        flashInVeil = false;
        flashIntensity = intensity;
        flashXAngle = xAngle;
        flashYAngle = yAngle;
    }

    /**
     * The per-draw values for the End sky draw. While End Veil draws and there is a flash, the game's values with
     * one addition: the model offset, which the End sky draw does not use, carries the flash to End Veil's shader
     * (its direction, as long as the flash is strong). Otherwise the game's own values, untouched.
     * Called by the hook on that bind in SkyRenderer.renderEndSky, after {@link #select}.
     */
    public static GpuBufferSlice transforms(GpuBufferSlice game) {
        // As small a flash as the game itself still draws (SkyRenderer.render).
        if (!drawingVeil || flashFailed || !(flashIntensity > 1.0e-5f) || !Atmosphere.settings().endFlashInVeil) return game;
        Vector3f flash = flashDirection(flashXAngle, flashYAngle).mul(Math.min(1f, flashIntensity));
        // What the game wrote for this draw (DynamicGpuData.writeTransform(Matrix4f)), plus the offset.
        GpuBufferSlice slice = RenderSystem.getDynamicUniforms().writeTransform(RenderSystem.getModelViewMatrixCopy(),
            new Vector4f(1f, 1f, 1f, 1f), flash, new Matrix4f());
        flashInVeil = true;
        return slice;
    }

    /** The game draws its own flash picture from now on, until a resource reload. */
    public static void flashFailed(Throwable cause) {
        flashInVeil = false;
        if (!flashFailed) {
            flashFailed = true;
            Atmosphere.LOG.warn("End Veil could not take the End flash; the game draws its own flash until resource reload", cause);
        }
    }

    /** True when this sky's End Veil draw shows the flash itself, so the game's flash picture is to be left out. */
    public static boolean flashInVeil() {
        return flashInVeil;
    }

    /**
     * Where the game draws its flash picture, as a direction in the End sky's own space: the middle of the
     * picture after SkyRenderer.renderEndFlash's two turns (about y by 180 - yAngle, then about x by
     * -90 - xAngle) of a picture that lies 100 up.
     */
    static Vector3f flashDirection(float xAngle, float yAngle) {
        return new Matrix4f()
            .rotateY((float) Math.toRadians(180f - yAngle))
            .rotateX((float) Math.toRadians(-90f - xAngle))
            .transformDirection(new Vector3f(0f, 1f, 0f));
    }

    /**
     * The picture to bind as Sampler0 in place of the End sky texture, or null to leave the game's texture.
     * Called by the hook on that bind in SkyRenderer.renderEndSky, after {@link #select}.
     */
    public static GpuTextureView starPicture() {
        return drawingWithStarTexture ? starView : null;
    }

    /** The shader reads single pixels, so any sampler would do; this one says so. */
    public static GpuSampler starSampler() {
        return RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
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
        drawingWithStarTexture = false;
        drawingVeil = false;
        if (!failed) {
            failed = true;
            Atmosphere.LOG.warn("End Veil pipeline could not be compiled; using the original End sky until resource reload", cause);
        }
    }

    /**
     * Iris is optional; query its public API only when present and leave an active shader pack in charge.
     * If the API cannot be queried, conservatively use the original sky. No Iris compile-time dependency.
     */
    /** True while an Iris shader pack is in use, or when that cannot be found out. */
    static boolean shaderPackInUse() {
        return Iris.active();
    }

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
