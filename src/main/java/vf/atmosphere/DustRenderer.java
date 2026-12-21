package vf.atmosphere;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.buffers.TransientMemory;
import com.mojang.renderpearl.api.pipeline.*;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTerrainRenderContext;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.resources.Identifier;

import java.nio.ByteOrder;

final class DustRenderer {
    private static final RenderPipeline GPU=pipeline(true),HYBRID=pipeline(false);

    private static RenderPipeline pipeline(boolean gpu){
        var uniforms=BindGroupLayout.builder().withUniform("StormView",UniformType.UNIFORM_BUFFER)
            .withUniform("StormGrains",UniformType.UNIFORM_BUFFER);
        if(gpu)uniforms.withUniform("StormGrid",UniformType.UNIFORM_BUFFER);
        var builder=RenderPipeline.builder()
            .withLocation(Identifier.parse("vf_atmosphere:pipeline/dust_"+(gpu?"gpu":"hybrid")))
            .withVertexShader(Identifier.parse("vf_atmosphere:core/dust"))
            .withFragmentShader(Identifier.parse("vf_atmosphere:core/dust"))
            .withBindGroupLayout(uniforms.build())
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLE_STRIP)
            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL,false))
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
            .withCull(false);
        if(gpu)builder.withShaderDefine("GPU_PATH");
        return builder.build();
    }
    private static GpuBufferSlice upload(TransientMemory mem,int align,int[] values,int offset,int size){
        try(var block=mem.allocateGpuMapped(16384L,align,GpuBuffer.USAGE_UNIFORM)){
            block.data().order(ByteOrder.nativeOrder()).asIntBuffer().put(values,offset,size);
            return block.slice();
        }
    }
    static void draw(LevelTerrainRenderContext ctx,Storm.Frame frame){
        var target=ctx.gameRenderer().mainRenderTarget();
        if(!target.hasDepth())return;
        var state=ctx.levelState();
        var camera=state.cameraRenderState;
        var pos=camera.pos;
        var device=RenderSystem.getDevice();
        int align=device.getDeviceInfo().limits().minUniformOffsetAlignment();
        var encoder=device.createCommandEncoder();
        var mem=encoder.transientMemory();
        boolean gpu=frame.mode()==Storm.Mode.GPU;
        GpuBufferSlice view;
        try(var block=mem.allocateGpuMapped(160L,align,GpuBuffer.USAGE_UNIFORM)){
            var buf=block.data().order(ByteOrder.nativeOrder());
            camera.projectionMatrix.get(0,buf);
            camera.viewRotationMatrix.get(64,buf);
            buf.position(128);
            buf.putFloat((float)(frame.x()-pos.x)).putFloat((float)(frame.y()-pos.y))
                .putFloat((float)(frame.z()-pos.z)).putFloat(state.worldPartialTicks);
            int c=frame.tint();
            buf.putFloat((c>>16&255)/255f).putFloat((c>>8&255)/255f).putFloat((c&255)/255f).putFloat(1);
            view=block.slice();
        }
        var grid=gpu?upload(mem,align,frame.cells(),0,Storm.WORDS):null;
        int batches=(frame.count()+Storm.BATCH-1)/Storm.BATCH;
        var packets=new GpuBufferSlice[batches];
        for(int i=0;i<batches;i++){
            int base=i*Storm.BATCH, count=Math.min(Storm.BATCH,frame.count()-base);
            packets[i]=upload(mem,align,frame.grains(),base*Storm.STRIDE,count*Storm.STRIDE);
        }
        try(var pass=encoder.createRenderPass(()->"Atmosphere dust",RenderPassLayouts.COLOR_DEPTH,
                target.getColorTextureView(),target.getDepthTextureView())){
            pass.setPipeline(RenderSystem.getCompiledPipeline(gpu?GPU:HYBRID,pass.activeSubpass()));
            pass.setUniform("StormView",view);
            if(gpu)pass.setUniform("StormGrid",grid);
            for(int i=0;i<batches;i++){
                pass.setUniform("StormGrains",packets[i]);
                pass.draw(4,Math.min(Storm.BATCH,frame.count()-i*Storm.BATCH),0,0);
            }
        }
    }
}
