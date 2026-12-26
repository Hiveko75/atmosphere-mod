package vf.atmosphere;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.buffers.TransientMemory;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTerrainRenderContext;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Draws the haze puffs after the game's main pass: depth-tested against the world, not written to depth, added
 * onto the picture, lit with the game's light map and faded into the game's fog. One instance is one puff.
 *
 * <p>The puffs change once a tick. They are written to the graphics card once a tick and stay there
 * ({@link ResidentBuffer}); a frame only writes the small block with the camera and draws all puffs in one call.
 * The older way is kept, as for the dust ({@link DustRenderer}): everything written anew on every frame, in
 * uniform blocks of 16 KiB with 256 puffs and one draw call each. Both ways draw the same picture.
 */
final class HazeRenderer {
    private static final Identifier TEXTURE = Identifier.parse("vf_atmosphere:textures/atmosphere/haze.png");
    private static final long BLOCK = 16384;
    private static final int PUFFS = (int) BLOCK / (Haze.RECORD * Float.BYTES);
    /** Texels of one puff, and of the most puffs a packet can hold, in the buffer that stays on the card. */
    static final int PUFF_TEXELS = Haze.RECORD * Float.BYTES / ResidentBuffer.TEXEL_BYTES;
    static final int TEXELS = Haze.LIMIT * PUFF_TEXELS;
    static final RenderPipeline PIPELINE = builder("vf_atmosphere:pipeline/haze")
        .withBindGroupLayout(BindGroupLayout.builder()
            .withUniform("HazeView", UniformType.UNIFORM_BUFFER)
            .withUniform("HazePuffs", UniformType.UNIFORM_BUFFER)
            .build())
        .build();
    static final RenderPipeline RESIDENT_PIPELINE = builder("vf_atmosphere:pipeline/haze_resident")
        .withShaderDefine(DustRenderer.RESIDENT_DEFINE)
        .withBindGroupLayout(BindGroupLayout.builder()
            .withUniform("HazeView", UniformType.UNIFORM_BUFFER)
            .withUniform("HazeData", UniformType.TEXEL_BUFFER, ResidentBuffer.FORMAT)
            .build())
        .build();

    private static final ResidentBuffer RESIDENT = new ResidentBuffer("Atmosphere haze", TEXELS);
    private static boolean residentFailed;
    private static GpuTexture texture;
    private static GpuTextureView view;

    private HazeRenderer() {}

    private static RenderPipeline.Builder builder(String location) {
        return RenderPipeline.builder()
            .withLocation(Identifier.parse(location))
            .withVertexShader(Identifier.parse("vf_atmosphere:core/haze"))
            .withFragmentShader(Identifier.parse("vf_atmosphere:core/haze"))
            .withBindGroupLayout(BindGroupLayouts.FOG)
            .withBindGroupLayout(BindGroupLayouts.SAMPLER0_SAMPLER2)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLE_STRIP)
            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
            // colour x alpha is added to what is there
            .withColorTargetState(new ColorTargetState(BlendFunction.LIGHTNING))
            .withCull(false);
    }

    /** Gives the buffers on the graphics card back, for example when the world is left. The picture stays. */
    static void closeBuffers() {
        RESIDENT.close();
    }

    /** Reads the puff picture again. Without it no haze is drawn. */
    static void reload(ResourceManager resources) {
        close();
        try (InputStream in = resources.getResourceOrThrow(TEXTURE).open(); NativeImage image = NativeImage.read(in)) {
            GpuDevice device = RenderSystem.getDevice();
            texture = device.createTexture(() -> "Atmosphere haze", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                GpuFormat.RGBA8_UNORM, image.getWidth(), image.getHeight(), 1, 1);
            view = device.createTextureView(texture);
            image.writeToGpuTexture(device.createCommandEncoder(), texture);
        } catch (Exception | LinkageError e) {
            close();
            Atmosphere.LOG.warn("The haze picture {} could not be loaded: no haze", TEXTURE, e);
        }
    }

    private static void close() {
        if (view != null) view.close();
        if (texture != null) texture.close();
        view = null;
        texture = null;
    }

    static boolean ready() {
        return view != null;
    }

    static void draw(LevelTerrainRenderContext ctx, Haze.Packet packet) {
        var target = ctx.gameRenderer().mainRenderTarget();
        GpuBufferSlice fog = RenderSystem.getShaderFog();
        if (view == null || !target.hasDepth() || fog == null || packet.count() == 0) return;
        if (!residentFailed && Atmosphere.settings().residentBuffers && ResidentBuffer.fits(TEXELS)) {
            try {
                draw(ctx, packet, fog, true);
                return;
            } catch (RuntimeException | LinkageError e) {
                residentFailed = true;
                RESIDENT.close();
                Atmosphere.LOG.warn("The haze could not be kept on the graphics card; it is uploaded on every frame from now on", e);
            }
        }
        draw(ctx, packet, fog, false);
    }

    /** resident: one write a tick and one draw call. Otherwise 16 KiB blocks of 256 puffs, written on this frame. */
    private static void draw(LevelTerrainRenderContext ctx, Haze.Packet packet, GpuBufferSlice fog, boolean resident) {
        var target = ctx.gameRenderer().mainRenderTarget();
        var state = ctx.levelState();
        CameraRenderState camera = state.cameraRenderState;
        var device = RenderSystem.getDevice();
        int align = device.getDeviceInfo().limits().minUniformOffsetAlignment();
        GpuBuffer data = resident ? RESIDENT.hold(packet, buffer -> write(buffer, packet)) : null;
        var encoder = device.createCommandEncoder();
        TransientMemory memory = encoder.transientMemory();

        // Everything is uploaded before the pass starts.
        GpuBufferSlice viewBlock;
        try (var block = memory.allocateGpuMapped(144L, align, GpuBuffer.USAGE_UNIFORM)) {
            ByteBuffer buffer = block.data().order(ByteOrder.nativeOrder());
            camera.projectionMatrix.get(0, buffer);
            camera.viewRotationMatrix.get(64, buffer);
            buffer.position(128);
            buffer.putFloat((float) (packet.x() - camera.pos.x)).putFloat((float) (packet.y() - camera.pos.y))
                .putFloat((float) (packet.z() - camera.pos.z)).putFloat(state.worldPartialTicks);
            viewBlock = block.slice();
        }
        GpuBufferSlice[] puffs = new GpuBufferSlice[resident ? 0 : (packet.count() + PUFFS - 1) / PUFFS];
        for (int i = 0; i < puffs.length; i++) {
            int first = i * PUFFS, n = Math.min(PUFFS, packet.count() - first);
            try (var block = memory.allocateGpuMapped(BLOCK, align, GpuBuffer.USAGE_UNIFORM)) {
                block.data().order(ByteOrder.nativeOrder()).asFloatBuffer().put(packet.puffs(), first * Haze.RECORD, n * Haze.RECORD);
                puffs[i] = block.slice();
            }
        }

        try (var pass = encoder.createRenderPass(() -> "Atmosphere haze", RenderPassLayouts.COLOR_DEPTH,
                target.getColorTextureView(), target.getDepthTextureView())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(resident ? RESIDENT_PIPELINE : PIPELINE, pass.activeSubpass()));
            pass.setUniform("Fog", fog);
            pass.setUniform("Sampler0", view, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.setUniform("Sampler2", ctx.gameRenderer().levelLightmap(),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.setUniform("HazeView", viewBlock);
            if (resident) {
                pass.setUniform("HazeData", data);
                pass.draw(4, packet.count(), 0, 0);
            }
            for (int i = 0; i < puffs.length; i++) {
                pass.setUniform("HazePuffs", puffs[i]);
                pass.draw(4, Math.min(PUFFS, packet.count() - i * PUFFS), 0, 0);
            }
        }
    }

    /** A packet as it lies in the buffer: its puffs from the first texel on. */
    static void write(ByteBuffer buffer, Haze.Packet packet) {
        buffer.slice(0, packet.count() * Haze.RECORD * Float.BYTES).order(buffer.order())
            .asFloatBuffer().put(packet.puffs(), 0, packet.count() * Haze.RECORD);
    }
}
