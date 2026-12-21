package vf.atmosphere;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

/** Client-only. No ParticleEngine or AsyncParticles mixins, calls or shared queues. */
public final class Atmosphere implements ClientModInitializer {
    static final Logger LOG=LoggerFactory.getLogger("Atmosphere");
    private record Packet(Storm.Frame frame, Benchmark.Sample sample) {}
    private static final RenderStateDataKey<Packet> KEY=RenderStateDataKey.create(()->"vf_atmosphere:dust");
    private final Storm storm=new Storm();
    private Terrain terrain=new Terrain();
    private Storm.Mode mode=Storm.Mode.OFF;
    private ClientLevel world;
    private volatile Packet packet;
    private volatile boolean failed;
    private boolean forced;
    private Benchmark benchmark;

    @Override public void onInitializeClient(){
        LOG.info("Atmosphere 0.1.0, AsyncParticles {}, use /atmosphere",
            FabricLoader.getInstance().getModContainer("asyncparticles")
                .map(m->m.getMetadata().getVersion().getFriendlyString()).orElse("absent"));
        ClientCommandRegistrationCallback.EVENT.register((dispatcher,registry)->{
            var root=literal("atmosphere").executes(c->{
                c.getSource().sendFeedback(Component.literal("Atmosphere "+mode+" | gpu / hybrid (local storm), natural (biome + weather), bench, off"));
                return 1;
            });
            for(String option:new String[]{"gpu","hybrid","natural","bench","off"}){
                root.then(literal(option).executes(c->{
                    if(failed && !option.equals("off")){
                        c.getSource().sendError(Component.literal("Atmosphere renderer stopped. Check latest.log and restart."));
                        return 0;
                    }
                    String result=select(option);
                    LOG.info("{}",result);
                    c.getSource().sendFeedback(Component.literal(result));
                    return 1;
                }));
            }
            dispatcher.register(root);
        });
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        LevelExtractionEvents.END_EXTRACTION.register(ctx->{
            var state=(FabricRenderState)ctx.levelState();
            state.setData(KEY,packet);
        });
        LevelRenderEvents.AFTER_RENDER_PASS.register(ctx->{
            Packet current=((FabricRenderState)ctx.levelState()).getData(KEY);
            if(failed||current==null)return;
            try{
                if(current.frame.count()>0)DustRenderer.draw(ctx,current.frame);
                if(current.sample!=null)current.sample.frame(System.nanoTime());
            }catch(RuntimeException|LinkageError e){
                failed=true;
                LOG.error("Dust rendering stopped for this session",e);
            }
        });
    }

    private String select(String key){
        benchmark=null;
        packet=null;
        storm.reset();
        forced=!key.equals("natural");
        mode=switch(key){
            case "hybrid" -> Storm.Mode.HYBRID;
            case "off" -> Storm.Mode.OFF;
            case "natural" -> mode==Storm.Mode.OFF?Storm.Mode.GPU:mode;
            default -> Storm.Mode.GPU;
        };
        if(key.equals("bench")){
            benchmark=new Benchmark();
            return "Atmosphere test started. Stay still outdoors for 60 seconds. /atmosphere off cancels.";
        }
        return "Atmosphere "+mode+(mode==Storm.Mode.OFF?"":forced?" | local full storm":" | natural weather");
    }
    private void tick(Minecraft client){
        var level=client.level;
        if(level!=world){
            packet=null;
            world=level;
            terrain=new Terrain();
            storm.reset();
            if(benchmark!=null)select("off");
        }
        if(level==null||client.player==null||mode==Storm.Mode.OFF||failed){
            packet=null;
            return;
        }
        if(client.isPaused())return;
        if(benchmark!=null){
            if(benchmark.done()){
                for(String s:benchmark.results()){
                    LOG.info("{}",s);
                    client.player.sendSystemMessage(Component.literal(s));
                }
                select("off");
                return;
            }
            if(benchmark.startPhase()){
                mode=benchmark.mode();
                storm.reset();
                LOG.info("Atmosphere benchmark phase {} {}",benchmark.phase()+1,mode);
            }
        }
        long begin=System.nanoTime();
        var center=client.gameRenderer.mainCamera().blockPosition();
        if(!level.hasChunk(center.getX()>>4,center.getZ()>>4)){packet=null;return;}
        var biome=level.getBiome(center.getX(),center.getY(),center.getZ());
        boolean bad=biome.is(Biomes.BADLANDS)||biome.is(Biomes.ERODED_BADLANDS)||biome.is(Biomes.WOODED_BADLANDS);
        boolean savanna=biome.is(Biomes.SAVANNA)||biome.is(Biomes.SAVANNA_PLATEAU)||biome.is(Biomes.WINDSWEPT_SAVANNA);
        if(!forced && (level.dimension()!=Level.OVERWORLD||!(bad||savanna||biome.is(Biomes.DESERT)))){
            if(packet!=null)storm.reset();
            packet=null;return;
        }
        float density=forced?1f:Math.min(1f,.025f+.74f*level.getRainLevel(1)+.235f*level.getThunderLevel(1));
        var grid=terrain.update(level,center);
        var frame=storm.step(grid,mode,density,bad?0xc47852:savanna?0xb99c66:0xe3c98d);
        Benchmark.Sample sample=benchmark==null?null:benchmark.record(System.nanoTime()-begin,frame.count());
        packet=new Packet(frame,sample);
    }
}
