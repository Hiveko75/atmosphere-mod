package vf.atmosphere;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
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
 * lit with the game's light map and faded into the game's fog. One instance is one grain. The spawns reach the
 * shader in uniform blocks of 16 KiB, 256 spawns each.
 */
final class DustRenderer {
    private static final long BLOCK = 16384;
    private static final int SPAWNS = (int) BLOCK / (AirDust.RECORD * Float.BYTES);
    private static final RenderPipeline PIPELINE = RenderPipeline.builder()
        .withLocation(Identifier.parse("vf_atmosphere:pipeline/dust"))
        .withVertexShader(Identifier.parse("vf_atmosphere:core/dust"))
        .withFragmentShader(Identifier.parse("vf_atmosphere:core/dust"))
        .withBindGroupLayout(BindGroupLayouts.FOG)
        .withBindGroupLayout(BindGroupLayouts.SAMPLER2)
        .withBindGroupLayout(BindGroupLayout.builder()
            .withUniform("DustView", UniformType.UNIFORM_BUFFER)
            .withUniform("DustGrains", UniformType.UNIFORM_BUFFER)
            .withUniform("DustHeights", UniformType.UNIFORM_BUFFER)
            .build())
        .withPrimitiveTopology(PrimitiveTopology.TRIANGLE_STRIP)
        .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
        .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
        .withCull(false)
        .build();

    private DustRenderer() {}

    static void draw(LevelTerrainRenderContext ctx, AirDust.Packet packet) {
        var target = ctx.gameRenderer().mainRenderTarget();
        GpuBufferSlice fog = RenderSystem.getShaderFog();
        if (!target.hasDepth() || fog == null) return;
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
        GpuBufferSlice openView = view(memory, align, camera, state.worldPartialTicks, packet, 3f, 1.5f, 3f, 4, true);
        GpuBufferSlice[] openGrains = grains(memory, align, packet.open(), packet.openCount());
        // Sheltered grains: three to a spawn, spread over 1 x 0.5 x 1 blocks.
        GpuBufferSlice shelteredView = view(memory, align, camera, state.worldPartialTicks, packet, 1f, 0.5f, 1f, 3, false);
        GpuBufferSlice[] shelteredGrains = grains(memory, align, packet.sheltered(), packet.shelteredCount());

        try (var pass = encoder.createRenderPass(() -> "Atmosphere dust", RenderPassLayouts.COLOR_DEPTH,
                target.getColorTextureView(), target.getDepthTextureView())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(PIPELINE, pass.activeSubpass()));
            pass.setUniform("Fog", fog);
            pass.setUniform("Sampler2", ctx.gameRenderer().levelLightmap(),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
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

    /** Camera, the packet's place relative to it, and what differs between the two kinds of grain. */
    private static GpuBufferSlice view(TransientMemory memory, int align, CameraRenderState camera, float partial,
                                       AirDust.Packet packet, float boxX, float boxY, float boxZ, int perSpawn, boolean hideUnderRoofs) {
        try (var block = memory.allocateGpuMapped(192L, align, GpuBuffer.USAGE_UNIFORM)) {
            ByteBuffer buffer = block.data().order(ByteOrder.nativeOrder());
            camera.projectionMatrix.get(0, buffer);
            camera.viewRotationMatrix.get(64, buffer);
            buffer.position(128);
            buffer.putFloat((float) (packet.x() - camera.pos.x)).putFloat((float) (packet.y() - camera.pos.y))
                .putFloat((float) (packet.z() - camera.pos.z)).putFloat(partial);
            buffer.putFloat(boxX).putFloat(boxY).putFloat(boxZ).putFloat(0f);
            buffer.putInt(packet.x()).putInt(packet.y()).putInt(packet.z()).putInt(0);
            buffer.putInt(packet.heightBase()).putInt(hideUnderRoofs ? 1 : 0).putInt(perSpawn).putInt(0);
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
