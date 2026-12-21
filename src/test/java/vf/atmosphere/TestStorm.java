package vf.atmosphere;
import java.util.Arrays;

public final class TestStorm {
    static Storm.Grid fixture(){
        var g=new Storm.Grid();
        Arrays.fill(g.surface,4);
        for(int i=0;i<4096;i++)g.put(i,255);
        for(int y=4;y<12;y++)for(int z=2;z<30;z++)g.put(12+z*32+y*1024,255);
        return g;
    }
    public static void main(String[] args){
        var g=fixture();
        assert g.solid(-1,5000,8000)&&g.solid(32768,5000,8000);
        for(int sub=0;sub<8;sub++){
            g.put(1024*5+32*6+5,1<<sub);
            for(int t=0;t<8;t++)assert g.solid(5120+(t&1)*512,5120+(t&4)*128,6144+(t&2)*256)==(sub==t);
        }
        int[] wall={13400,8000,8200,5,-200,0,0,100};
        Storm.simulate(g,wall,0);
        assert wall[4]==13400 && wall[5]<8000 && wall[7]<100;
        int[] ground={8000,4100,8000,-2,-210,-50,0,90};
        Storm.simulate(g,ground,0);
        assert ground[5]>=4096;
        var a=new Storm();var b=new Storm();
        Storm.Frame old=a.step(g,Storm.Mode.GPU,1,1);
        int[] saved=old.cells().clone(),seeds=old.grains().clone();
        a.reset(); int checked=0;
        for(int t=0;t<100;t++){
            if(t%5==0)g.x++;
            Storm.Frame gpu=a.step(g,Storm.Mode.GPU,1,1),cpu=b.step(g,Storm.Mode.HYBRID,1,1);
            assert gpu.count()==cpu.count()&&gpu.count()<=Storm.CAP;
            for(int i=0;i<gpu.count();i++){
                int k=i*8;
                int[] input=Arrays.copyOfRange(gpu.grains(),k,k+8);
                Storm.simulate(g,input,0);
                assert Arrays.equals(input,0,8,cpu.grains(),k,k+8);
                assert !g.solid(input[4],input[5],input[6]);
                checked++;
            }
        }
        g.put(0,0);
        assert Arrays.equals(old.cells(),saved)&&Arrays.equals(old.grains(),seeds);
        var test=new Benchmark();
        for(int t=0;t<1200;t++){
            var s=test.record(5000,4000);
            if(s!=null)s.frame(1L+t*50000000L);
        }
        assert test.done()&&Arrays.stream(test.results()).allMatch(s->s.contains("50.00/50.00/50.00"));
        var repeat=new Benchmark();
        for(int i=0;i<60;i++)repeat.record(5000,4000);
        var fast=repeat.record(5000,4000);
        for(int i=0;i<50001;i++)fast.frame(1L+i*300000L);
        assert fast.summary(0).contains("50000 frames");
        System.out.println("PASS "+checked+" seed/reference comparisons, collisions, snapshots and benchmark");
    }
}
