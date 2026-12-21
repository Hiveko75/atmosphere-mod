package vf.atmosphere;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.shapes.VoxelShape;
import java.util.Arrays;

/** Rolling columns. Only called on the client tick. No chunk loads or worker access to the world. */
final class Terrain {
    final Storm.Grid grid=new Storm.Grid();
    private final int[] columnX=new int[1024],columnZ=new int[1024],columnY=new int[1024];
    private final int[] top=new int[1024];
    private final byte[] mask=new byte[Storm.CELLS];
    private final BlockPos.MutableBlockPos pos=new BlockPos.MutableBlockPos();
    private int phase;
    Terrain(){Arrays.fill(columnY,Integer.MIN_VALUE);}

    Storm.Grid update(ClientLevel level,BlockPos center){
        grid.x=center.getX()-16;grid.z=center.getZ()-16;
        grid.y=(center.getY()&~3)-6;
        for(int z=0;z<32;z++)for(int x=0;x<32;x++){
            int wx=grid.x+x,wz=grid.z+z;
            int slot=(wx&31)+32*(wz&31);
            if(columnX[slot]!=wx||columnZ[slot]!=wz||columnY[slot]!=grid.y||
               ((wx+7*wz+phase)&7)==0){
                refresh(level,wx,wz,slot);
            }
            int i=x+32*z;
            grid.surface[i]=top[slot];
            for(int y=0;y<16;y++)grid.put(i+1024*y,mask[16*slot+y]);
        }
        phase++;
        return grid;
    }
    private void refresh(ClientLevel level,int wx,int wz,int slot){
        columnX[slot]=wx;columnY[slot]=grid.y;columnZ[slot]=wz;
        var chunk=level.getChunkSource().getChunk(wx>>4,wz>>4,ChunkStatus.FULL,false);
        if(chunk==null){
            top[slot]=Integer.MIN_VALUE;
            Arrays.fill(mask,slot*16,slot*16+16,(byte)255);
            return;
        }
        int h=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING,wx&15,wz&15)+1;
        top[slot]=h;
        if(h>grid.y&&h<=grid.y+16){
            var surface=chunk.getBlockState(pos.set(wx,h-1,wz));
            if(!surface.getFluidState().isEmpty())top[slot]=Integer.MIN_VALUE;
        }
        for(int y=0;y<16;y++){
            pos.set(wx,grid.y+y,wz);
            BlockState s=chunk.getBlockState(pos);
            int bits=0;
            if(!s.isAir()){
                if(!s.getFluidState().isEmpty()||s.isCollisionShapeFullBlock(level,pos))bits=255;
                else{
                    VoxelShape shape=s.getCollisionShape(level,pos);
                    if(!shape.isEmpty())bits=raster(shape);
                }
            }
            mask[slot*16+y]=(byte)bits;
        }
    }
    // Overlap, not just the centre point. A thin fence will not vanish from the mask.
    private static int raster(VoxelShape shape){
        int bits=0;
        for(var box:shape.toAabbs())for(int k=0;k<8;k++){
            double x=(k&1)*.5,z=(k&2)*.25,y=(k&4)*.125;
            if(box.intersects(x,y,z,x+.5,y+.5,z+.5))bits|=1<<k;
        }
        return bits;
    }
}
