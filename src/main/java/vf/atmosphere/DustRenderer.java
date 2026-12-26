package vf.atmosphere;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.buffers.TransientMemory;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTerrainRenderContext;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Draws the dust in the air after the game's main pass: depth-tested against the world, not written to depth,
 * lit with the game's light map and faded into the game's fog. One instance is one grain.
 *
 * <p>The spawns and the height map change once a tick. They are written to the graphics card once a tick and stay
 * there ({@link ResidentBuffer}); a frame only writes the small block with the camera and the part of the tick that
 * has passed, and draws each kind of grain in one call. The older way is kept: everything written anew on every
 * frame, in uniform blocks of 16 KiB with 256 spawns and one draw call each. It is used when the graphics card
 * cannot read a buffer of that size in a shader, when the new way has failed once, and with
 * {@code gpu_upload=frame} in the settings file. Both ways draw the same picture.
 */
final class DustRenderer {
    private static final long BLOCK = 16384;
    private static final int SPAWNS = (int) BLOCK / (AirDust.RECORD * Float.BYTES);
    /** Texels of one spawn, and where the three parts of a packet start in the buffer that stays on the card. */
    static final int SPAWN_TEXELS = AirDust.RECORD * Float.BYTES / ResidentBuffer.TEXEL_BYTES;
    static final int OPEN_BASE = 0, SHELTERED_BASE = AirDust.OPEN_LIMIT * SPAWN_TEXELS,
        HEIGHTS_BASE = SHELTERED_BASE + AirDust.SHELTERED_LIMIT * SPAWN_TEXELS,
        TEXELS = HEIGHTS_BASE + AirDust.COLUMNS / 4 * Integer.BYTES / ResidentBuffer.TEXEL_BYTES;
    /** The define that makes the shader read the packet from the buffer that stays on the card. */
    static final String RESIDENT_DEFINE = "ATMOSPHERE_RESIDENT_BUFFER";
    static final RenderPipeline PIPELINE = builder("vf_atmosphere:pipeline/dust")
        .withBindGroupLayout(BindGroupLayout.builder()
            .withUniform("DustView", UniformType.UNIFORM_BUFFER)
            .withUniform("DustGrains", UniformType.UNIFORM_BUFFER)
            .withUniform("DustHeights", UniformType.UNIFORM_BUFFER)
            .build())
        .build();
    static final RenderPipeline RESIDENT_PIPELINE = builder("vf_atmosphere:pipeline/dust_resident")
        .withShaderDefine(RESIDENT_DEFINE)
        .withBindGroupLayout(BindGroupLayout.builder()
            .withUniform("DustView", UniformType.UNIFORM_BUFFER)
            .withUniform("DustData", UniformType.TEXEL_BUFFER, ResidentBuffer.FORMAT)
            .build())
        .build();

    private static final ResidentBuffer RESIDENT = new ResidentBuffer("Atmosphere dust", TEXELS);
    private static boolean residentFailed;

    private DustRenderer() {}

    private static RenderPipeline.Builder builder(String location) {
        return RenderPipeline.builder()
            .withLocation(Identifier.parse(location))
            .withVertexShader(Identifier.parse("vf_atmosphere:core/dust"))
            .withFragmentShader(Identifier.parse("vf_atmosphere:core/dust"))
            .withBindGroupLayout(BindGroupLayouts.FOG)
            .withBindGroupLayout(BindGroupLayouts.SAMPLER2)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLE_STRIP)
            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
            .withCull(false);
    }

    /** Gives the buffers on the graphics card back, for example when the world is left. */
    static void close() {
        RESIDENT.close();
    }

    static void draw(LevelTerrainRenderContext ctx, AirDust.Packet packet) {
        var target = ctx.gameRenderer().mainRenderTarget();
        GpuBufferSlice fog = RenderSystem.getShaderFog();
        if (!target.hasDepth() || fog == null) return;
        if (!residentFailed && Atmosphere.settings().residentBuffers && ResidentBuffer.fits(TEXELS)) {
            try {
                drawResident(ctx, packet, fog);
                return;
            } catch (RuntimeException | LinkageError e) {
                residentFailed = true;
                RESIDENT.close();
                Atmosphere.LOG.warn("The dust could not be kept on the graphics card; it is uploaded on every frame from now on", e);
            }
        }
        drawPerFrame(ctx, packet, fog);
    }

    /** One write a tick, two draw calls a frame. */
    private static void drawResident(LevelTerrainRenderContext ctx, AirDust.Packet packet, GpuBufferSlice fog) {
        var target = ctx.gameRenderer().mainRenderTarget();
        var state = ctx.levelState();
        CameraRenderState camera = state.cameraRenderState;
        var device = RenderSystem.getDevice();
        int align = device.getDeviceInfo().limits().minUniformOffsetAlignment();
        GpuBuffer data = RESIDENT.hold(packet, buffer -> write(buffer, packet));
        var encoder = device.createCommandEncoder();
        TransientMemory memory = encoder.transientMemory();
        GpuBufferSlice openView = view(memory, align, camera, state.worldPartialTicks, packet, 3f, 1.5f, 3f, 4, true, OPEN_BASE);
        GpuBufferSlice shelteredView = view(memory, align, camera, state.worldPartialTicks, packet, 1f, 0.5f, 1f, 3, false, SHELTERED_BASE);

        try (var pass = encoder.createRenderPass(() -> "Atmosphere dust", RenderPassLayouts.COLOR_DEPTH,
                target.getColorTextureView(), target.getDepthTextureView())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(RESIDENT_PIPELINE, pass.activeSubpass()));
            common(pass, ctx, fog);
            pass.setUniform("DustData", data);
            if (packet.openCount() > 0) {
                pass.setUniform("DustView", openView);
                pass.draw(4, packet.openCount() * 4, 0, 0);
            }
            if (packet.shelteredCount() > 0) {
                pass.setUniform("DustView", shelteredView);
                pass.draw(4, packet.shelteredCount() * 3, 0, 0);
            }
        }
    }

    /** A packet as it lies in the buffer: the open spawns, the sheltered spawns, the height map. */
    static void write(ByteBuffer buffer, AirDust.Packet packet) {
        ByteOrder order = buffer.order();
        buffer.slice(OPEN_BASE * ResidentBuffer.TEXEL_BYTES, packet.openCount() * AirDust.RECORD * Float.BYTES)
            .order(order).asFloatBuffer().put(packet.open(), 0, packet.openCount() * AirDust.RECORD);
        buffer.slice(SHELTERED_BASE * ResidentBuffer.TEXEL_BYTES, packet.shelteredCount() * AirDust.RECORD * Float.BYTES)
            .order(order).asFloatBuffer().put(packet.sheltered(), 0, packet.shelteredCount() * AirDust.RECORD);
        buffer.slice(HEIGHTS_BASE * ResidentBuffer.TEXEL_BYTES, packet.heights().length * Integer.BYTES)
            .order(order).asIntBuffer().put(packet.heights());
    }

    private static void common(RenderPass pass, LevelTerrainRenderContext ctx, GpuBufferSlice fog) {
        pass.setUniform("Fog", fog);
        pass.setUniform("Sampler2", ctx.gameRenderer().levelLightmap(),
            RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
    }

    /** Everything written anew on this frame: 16 KiB blocks of 256 spawns, one draw call each. */
    private static void drawPerFrame(LevelTerrainRenderContext ctx, AirDust.Packet packet, GpuBufferSlice fog) {
        var target = ctx.gameRenderer().mainRenderTarget();
        var state = ctx.levelState();
        CameraRenderState camera = state.cameraRenderState;
        var device = RenderSystem.getDevice();
        int align = device.getDeviceInfo().limits().minUniformOffsetAlignment();
        var encoder = device.createCommandEncoder();
        TransientMemory memory = encoder.transientMemory();

        // Everything is uploaded before the pass starts.
        GpuBufferSlice heights;
        try (var block = memory.allocateGpuMapped(BLOCK, align, GpuBuffer.USAGE_UNIFORM)) {
            block.data().order(ByteOrder.nativeOrder()).asIntBuffer().put(packet.heights());
            heights = block.slice();
        }
        // Open grains: four to a spawn, spread over 3 x 1.5 x 3 blocks, hidden under roofs.
        GpuBufferSlice openView = view(memory, align, camera, state.worldPartialTicks, packet, 3f, 1.5f, 3f, 4, true, 0);
        GpuBufferSlice[] openGrains = grains(memory, align, packet.open(), packet.openCount());
        // Sheltered grains: three to a spawn, spread over 1 x 0.5 x 1 blocks.
        GpuBufferSlice shelteredView = view(memory, align, camera, state.worldPartialTicks, packet, 1f, 0.5f, 1f, 3, false, 0);
        GpuBufferSlice[] shelteredGrains = grains(memory, align, packet.sheltered(), packet.shelteredCount());

        try (var pass = encoder.createRenderPass(() -> "Atmosphere dust", RenderPassLayouts.COLOR_DEPTH,
                target.getColorTextureView(), target.getDepthTextureView())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(PIPELINE, pass.activeSubpass()));
            common(pass, ctx, fog);
            pass.setUniform("DustHeights", heights);
            pass.setUniform("DustView", openView);
            for (int i = 0; i < openGrains.length; i++) {
                pass.setUniform("DustGrains", openGrains[i]);
                pass.draw(4, Math.min(SPAWNS, packet.openCount() - i * SPAWNS) * 4, 0, 0);
            }
            pass.setUniform("DustView", shelteredView);
            for (int i = 0; i < shelteredGrains.length; i++) {
                pass.setUniform("DustGrains", shelteredGrains[i]);
                pass.draw(4, Math.min(SPAWNS, packet.shelteredCount() - i * SPAWNS) * 3, 0, 0);
            }
        }
    }

    /**
     * Camera, the packet's place relative to it, and what differs between the two kinds of grain. grainBase is the
     * texel where this kind's spawns start in the buffer that stays on the card (not read by the older way).
     */
    private static GpuBufferSlice view(TransientMemory memory, int align, CameraRenderState camera, float partial,
                                       AirDust.Packet packet, float boxX, float boxY, float boxZ, int perSpawn,
                                       boolean hideUnderRoofs, int grainBase) {
        try (var block = memory.allocateGpuMapped(192L, align, GpuBuffer.USAGE_UNIFORM)) {
            ByteBuffer buffer = block.data().order(ByteOrder.nativeOrder());
            camera.projectionMatrix.get(0, buffer);
            camera.viewRotationMatrix.get(64, buffer);
            buffer.position(128);
            buffer.putFloat((float) (packet.x() - camera.pos.x)).putFloat((float) (packet.y() - camera.pos.y))
                .putFloat((float) (packet.z() - camera.pos.z)).putFloat(partial);
            buffer.putFloat(boxX).putFloat(boxY).putFloat(boxZ).putFloat(0f);
            buffer.putInt(packet.x()).putInt(packet.y()).putInt(packet.z()).putInt(HEIGHTS_BASE);
            buffer.putInt(packet.heightBase()).putInt(hideUnderRoofs ? 1 : 0).putInt(perSpawn).putInt(grainBase);
            return block.slice();
        }
    }

    private static GpuBufferSlice[] grains(TransientMemory memory, int align, float[] records, int count) {
        GpuBufferSlice[] blocks = new GpuBufferSlice[(count + SPAWNS - 1) / SPAWNS];
        for (int i = 0; i < blocks.length; i++) {
            int first = i * SPAWNS, n = Math.min(SPAWNS, count - first);
            try (var block = memory.allocateGpuMapped(BLOCK, align, GpuBuffer.USAGE_UNIFORM)) {
                block.data().order(ByteOrder.nativeOrder()).asFloatBuffer()
                    .put(records, first * AirDust.RECORD, n * AirDust.RECORD);
                blocks[i] = block.slice();
            }
        }
        return blocks;
    }
}
