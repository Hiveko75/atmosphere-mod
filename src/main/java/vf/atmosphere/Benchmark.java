package vf.atmosphere;

import java.util.Arrays;
import java.util.Locale;

/** Four 15 second legs at 20 TPS. Excludes the first 3 seconds of each leg. */
final class Benchmark {
    static final int LEG=300,WARM=60;
    static final Storm.Mode[] ORDER={Storm.Mode.GPU,Storm.Mode.HYBRID,Storm.Mode.HYBRID,Storm.Mode.GPU};
    private final Sample[] samples={new Sample(),new Sample(),new Sample(),new Sample()};
    private int tick;
    int phase(){return tick/LEG;}
    boolean startPhase(){return tick%LEG==0;}
    Storm.Mode mode(){return ORDER[phase()];}
    boolean done(){return tick>=LEG*ORDER.length;}
    Sample record(long duration,int count){
        Sample s=tick%LEG<WARM?null:samples[phase()];
        if(s!=null){s.ticks[tick%LEG-WARM]=duration;s.count+=count;}
        tick++;
        return s;
    }
    String[] results(){
        String[] result=new String[4];
        for(int i=0;i<4;i++)result[i]=samples[i].summary(i);
        return result;
    }
    static final class Sample {
        final long[] ticks=new long[LEG-WARM];
        private long[] frames=new long[16384];
        private long previous,count;
        private int n;
        synchronized void frame(long now){
            if(previous!=0){
                if(n==frames.length)frames=Arrays.copyOf(frames,n*2);
                frames[n++]=now-previous;
            }
            previous=now;
        }
        private double percentile(long[] sorted,double q){
            return sorted[(int)Math.ceil(q*sorted.length)-1]/1e6;
        }
        synchronized String summary(int i){
            if(n<2||count==0)return "Atmosphere "+(i+1)+" "+ORDER[i]+" invalid (no dust or frames)";
            long[] f=Arrays.copyOf(frames,n);
            Arrays.sort(f);Arrays.sort(ticks);
            return String.format(Locale.ROOT,
                "Atmosphere %d %s | frame p50/95/99 %.2f/%.2f/%.2f ms | CPU tick p95 %.3f ms | %d grains | %d frames",
                i+1,ORDER[i],percentile(f,.5),percentile(f,.95),percentile(f,.99),percentile(ticks,.95),count/ticks.length,n);
        }
    }
}
