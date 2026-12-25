package vf.atmosphere;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import net.minecraft.client.renderer.pipeline.RenderPipelines;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;

/** Checks of the cloud pipelines that need no running game; --shaders also uses the game's shader compiler. */
public final class TestClouds {
    public static void main(String[] args) throws Exception {
        for (boolean cull : new boolean[]{false, true}) {
            RenderPipeline vanilla = RenderPipelines.clouds(new RenderPipelines.CloudParameters(cull));
            for (boolean lit : new boolean[]{false, true}) {
                RenderPipeline own = Clouds.pipeline(lit, cull);
                assert own != vanilla && !own.getLocation().equals(vanilla.getLocation());
                assert own.getLocation().getNamespace().equals("vf_atmosphere");
                assert own.getShaders().size() == 2 && own.getShaders().values().stream().allMatch(id -> id.getNamespace().equals("vf_atmosphere"));
                // Everything but the shaders, the name and the light's own block of values is the game's.
                assert own.isCull() == vanilla.isCull() && own.isCull() == cull;
                assert own.getPrimitiveTopology() == vanilla.getPrimitiveTopology();
                // These two lists compare their entries by identity, so their written-out forms are compared.
                assert own.getColorTargetStates().toString().equals(vanilla.getColorTargetStates().toString());
                assert java.util.Objects.equals(own.getDepthStencilState(), vanilla.getDepthStencilState());
                assert own.getShaderDefines().equals(vanilla.getShaderDefines());
                assert own.getVertexFormatBindings().toString().equals(vanilla.getVertexFormatBindings().toString());
                var layouts = own.getBindGroupLayouts();
                // The order of the groups is not the order they were given in, so they are compared as sets.
                java.util.Set<String> mine = new java.util.TreeSet<>(), theirs = new java.util.TreeSet<>();
                layouts.forEach(layout -> mine.add(layout.toString()));
                vanilla.getBindGroupLayouts().forEach(layout -> theirs.add(layout.toString()));
                assert mine.containsAll(theirs) : mine + " | " + theirs;
                mine.removeAll(theirs);
                assert lit ? mine.size() == 1 && mine.iterator().next().contains("AtmosphereSky") : mine.isEmpty() : mine;
                assert layouts.size() == vanilla.getBindGroupLayouts().size() + (lit ? 1 : 0);
            }
        }
        if (Arrays.asList(args).contains("--shaders")) {
            Path resources = Path.of("src/main/resources");
            for (boolean zeroToOne : new boolean[]{false, true}) {
                for (boolean cull : new boolean[]{false, true}) {
                    assert !TestEndVeil.compile(Clouds.pipeline(false, cull), resources, zeroToOne, Set.of("CloudInfo", "CloudFaces", "Fog")).contains("AtmosphereSky");
                    TestEndVeil.compile(Clouds.pipeline(true, cull), resources, zeroToOne, Set.of("CloudInfo", "CloudFaces", "Fog", "AtmosphereSky"));
                }
            }
        }
        System.out.println("Cloud checks passed");
    }
}
