package vf.atmosphere;

import java.util.Arrays;
import java.util.SplittableRandom;

/** Tick-owned emitter. Coordinates in the draw packet are relative to the grid, in 1/1024 blocks. */
final class Storm {
    enum Mode { OFF, GPU, HYBRID }
    static final int SCALE=1024, LIFE=32, RATE=128, CAP=LIFE*RATE, BATCH=512;
    static final int WIDTH=32, HEIGHT=16, CELLS=WIDTH*HEIGHT*WIDTH;
    static final int WORDS=CELLS/4, STRIDE=8;
    static final long SEED=0x5ad516eeL;
    static final class Grid {
        final int[] bits=new int[WORDS], surface=new int[WIDTH*WIDTH];
        int x,y,z;
        Grid(){Arrays.fill(surface,Integer.MIN_VALUE);}
        void put(int i,int mask){
            int shift=(i&3)*8;
            bits[i>>2]=(bits[i>>2]&~(255<<shift))|((mask&255)<<shift);
        }
        boolean solid(int x,int y,int z){
            if((x|y|z)<0 || x>=32768 || y>=16384 || z>=32768)return true;
            int i=(x>>10)+32*(z>>10)+1024*(y>>10);
            int sub=((x>>9)&1)|((z>>8)&2)|((y>>7)&4);
            return ((bits[i>>2]>>>((i&3)*8+sub))&1)!=0;
        }
    }
    // Never mutate arrays after publication. The render thread can still be drawing an earlier tick.
    record Frame(Mode mode,int x,int y,int z,int[] cells,int[] grains,int count,int tint,long tick) {}
    private final int[] live=new int[CAP*STRIDE];
    private final int[] path=new int[CAP*STRIDE];
    private final int[] cachedCells=new int[WORDS];
    private int cachedX,cachedY,cachedZ;
    private boolean cached;
    private SplittableRandom random=new SplittableRandom(SEED);
    private int cursor;
    private long tick;
    void reset(){
        Arrays.fill(live,0); cursor=0; tick=0; random=new SplittableRandom(SEED); cached=false;
    }

    Frame step(Grid g,Mode mode,float density,int tint){
        // Fixed random stream per tick, including rejected spawns.
        double gust=0.86+0.14*Math.sin(tick*.079);
        double turn=.19*Math.sin(tick*.037);
        for(int i=0;i<RATE;i++){
            int b=cursor*STRIDE;
            cursor=(cursor+1)%CAP;
            live[b+3]=0;
            int x=random.nextInt(6000,32200),z=random.nextInt(1000,31768);
            boolean ground=(i&3)==0;
            int height=g.surface[(x>>10)+32*(z>>10)];
            int y=random.nextInt(3800,15400);
            int vx=-(int)(random.nextInt(205,439)*gust);
            int vz=(int)(-vx*turn)+random.nextInt(-47,48);
            int vy=ground?random.nextInt(62,115):random.nextInt(-24,32);
            double pick=random.nextDouble();
            if(pick>=density || height==Integer.MIN_VALUE)continue;
            int floor=(height-g.y)*SCALE;
            if(ground)y=floor+45;
            if(y<floor || g.solid(x,y,z))continue;
            live[b]=(g.x<<10)+x; live[b+1]=(g.y<<10)+y; live[b+2]=(g.z<<10)+z;
            // Modular subtraction keeps camera-relative coordinates precise, even far from spawn.
            live[b+3]=ground?-1:1;
            live[b+4]=vx;live[b+5]=vy;live[b+6]=vz;live[b+7]=random.nextInt(60,101);
        }
        boolean reuse=mode==Mode.HYBRID && cached && g.x==cachedX && g.y==cachedY && g.z==cachedZ
                && Arrays.equals(cachedCells,g.bits);
        cached=mode==Mode.HYBRID;
        if(cached&&!reuse){
            cachedX=g.x;cachedY=g.y;cachedZ=g.z;
            System.arraycopy(g.bits,0,cachedCells,0,WORDS);
        }
        int[] out=new int[CAP*STRIDE];
        int n=0;
        for(int b=0;b<live.length;b+=STRIDE){
            int age=live[b+3];
            if(age==0)continue;
            live[b+3]=Math.abs(age)>=LIFE?0:age+Integer.signum(age);
            int x=live[b]-(g.x<<10),y=live[b+1]-(g.y<<10),z=live[b+2]-(g.z<<10);
            if(g.solid(x,y,z))continue;
            int a=n*STRIDE;
            out[a]=x;out[a+1]=y;out[a+2]=z;out[a+3]=age;
            System.arraycopy(live,b+4,out,a+4,4);
            if(mode==Mode.HYBRID)simulate(g,out,a,path,b,reuse && Math.abs(age)>1);
            n++;
        }
        return new Frame(mode,g.x,g.y,g.z,mode==Mode.GPU?g.bits.clone():null,out,n,tint,tick++);
    }

    // Mirror of the vertex shader. Publish the endpoints of the current simulation tick.
    static void simulate(Grid g,int[] data,int b){
        simulate(g,data,b,null,0,false);
    }
    // Reuse the previous endpoint only if the entire local collision field still matches.
    private static void simulate(Grid g,int[] data,int b,int[] path,int slot,boolean reuse){
        int x=data[b],y=data[b+1],z=data[b+2],age=data[b+3];
        int vx=data[b+4],vy=data[b+5],vz=data[b+6],hit=0;
        if(reuse){
            x=path[slot];y=path[slot+1];z=path[slot+2];hit=path[slot+3];
            vx=path[slot+4];vy=path[slot+5];vz=path[slot+6];
        }
        for(int i=reuse?Math.abs(age)-1:0;i<Math.abs(age);i++){
            data[b]=x;data[b+1]=y;data[b+2]=z;
            if(hit==0 && g.solid(x+vx,y,z+vz)){hit=i+1;vx=vz=0;vy=-18;}
            x+=vx;z+=vz;
            vy=Math.max(-274,vy-(hit>0?22:age<0?11:2));
            if(g.solid(x,y+vy,z))vy=(age<0&&hit==0&&vy<0)?-vy/2:0;
            y+=vy;
        }
        data[b+4]=x;data[b+5]=y;data[b+6]=z;
        if(path!=null){
            path[slot]=x;path[slot+1]=y;path[slot+2]=z;path[slot+3]=hit;
            path[slot+4]=vx;path[slot+5]=vy;path[slot+6]=vz;
        }
        if(hit>0)data[b+7]=Math.max(0,12-Math.abs(age)+hit)*data[b+7]/12;
    }
}
