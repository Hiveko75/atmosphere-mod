package vf.atmosphere;

import com.mojang.blaze3d.pipeline.PipelineBuilder;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.renderpearl.api.device.*;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.frontend.shaders.SPIRVModule;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.resources.Identifier;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;

/** Headless checks of the native End Veil pipeline. Optional --shaders also uses the game's native shader compiler. */
public final class TestEndVeil {
    public static void main(String[] args) throws Exception {
        RenderPipeline vanilla = RenderPipelines.sky(new RenderPipelines.SkyParameters(SkyRenderer.SkyElement.END_SKY));
        RenderPipeline veil = EndVeilRenderer.pipeline();
        assert veil.getLocation().equals(Identifier.parse("vf_atmosphere:pipeline/end_veil"));
        assert veil.getShaders().values().stream().allMatch(id -> id.equals(Identifier.parse("vf_atmosphere:core/end_veil")));
        assert veil.getShaders().size() == 2;
        assert veil.getBindGroupLayouts().equals(vanilla.getBindGroupLayouts());
        assert veil.getVertexFormatBindings().equals(vanilla.getVertexFormatBindings());
        assert veil.getPrimitiveTopology() == vanilla.getPrimitiveTopology();
        assert Objects.equals(veil.getDepthStencilState(), vanilla.getDepthStencilState());
        assert veil.getPolygonMode() == vanilla.getPolygonMode();
        assert veil.isCull() == vanilla.isCull();
        assert veil.getColorTargetStates().size() == vanilla.getColorTargetStates().size();
        for (int i = 0; i < veil.getColorTargetStates().size(); i++) {
            assert veil.getColorTargetStates().get(i).equals(vanilla.getColorTargetStates().get(i));
        }
        assert veil.pushConstantSize() == vanilla.pushConstantSize();
        assert veil.getShaderDefines().equals(vanilla.getShaderDefines());
        assert EndVeilRenderer.compatible(vanilla);
        assert !EndVeilRenderer.compatible(veil);
        System.out.println("End Veil pipeline state matches vanilla End sky");
        hook();

        Path resources = Path.of("src/main/resources");
        assert Files.isRegularFile(resources.resolve("resourcepacks/end_veil/assets/vf_atmosphere/end_veil/enabled.json"));
        try (var files = Files.walk(resources)) {
            assert files.noneMatch(path -> path.toString().replace('\\', '/').contains("/assets/minecraft/shaders/core/position_tex_color."));
        }
        if (Arrays.asList(args).contains("--shaders")) {
            for (boolean zeroToOne : new boolean[]{false, true}) compile(veil, resources, zeroToOne);
        }
    }

    /** Check precisely one targeted pipeline call in the actual game class, not just a matching method name. */
    private static void hook() throws Exception {
        int[] matches = {0};
        try (var in = TestEndVeil.class.getClassLoader().getResourceAsStream(
                "net/minecraft/client/renderer/SkyRenderer.class")) {
            assert in != null;
            new ClassReader(in).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override public MethodVisitor visitMethod(int access, String name, String descriptor,
                                                           String signature, String[] exceptions) {
                    if (!name.equals("renderEndSky") ||
                        !descriptor.equals("(Lcom/mojang/renderpearl/api/commands/RenderPass;)V")) return null;
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override public void visitMethodInsn(int opcode, String owner, String name,
                                                              String descriptor, boolean itf) {
                            if (opcode == Opcodes.INVOKESTATIC &&
                                owner.equals("com/mojang/blaze3d/systems/RenderSystem") &&
                                name.equals("getCompiledPipeline") &&
                                descriptor.equals("(Lcom/mojang/blaze3d/pipeline/RenderPipeline;" +
                                    "Lcom/mojang/renderpearl/api/pipeline/RenderPassLayout$Subpass;)" +
                                    "Lcom/mojang/renderpearl/api/pipeline/CompiledRenderPipeline;")) matches[0]++;
                        }
                    };
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        assert matches[0] == 1 : "Expected one End sky pipeline hook, found " + matches[0];
        System.out.println("One matching native End sky pipeline invocation in the game jar");
    }

    /** Exercise the real 26.4.1 PipelineBuilder and SPIR-V reflection, without creating a graphics device. */
    private static void compile(RenderPipeline pipeline, Path resources, boolean zeroToOne) throws Exception {
        var info = new DeviceInfo("test", "test", "test", zeroToOne, "test", 1f,
            new DeviceLimits(16, 256, 16384, 1L << 30, 1, 1, 65536),
            new DeviceFeatures(false, false, false, false, false, false, false, false, false),
            Set.of(), new HintsAndWorkarounds(false, false, false, false), DeviceType.DISCRETE);
        List<SPIRVModule> modules = new ArrayList<>();
        GpuDevice device = (GpuDevice) Proxy.newProxyInstance(GpuDevice.class.getClassLoader(),
            new Class<?>[]{GpuDevice.class}, (proxy, method, args) -> switch (method.getName()) {
                case "getDeviceInfo" -> info;
                case "createSpvModule" -> {
                    SPIRVModule module = new SPIRVModule((String) args[0], (ByteBuffer) args[1],
                        (ShaderType) args[2], (String) args[3]);
                    modules.add(module);
                    yield module;
                }
                default -> throw new UnsupportedOperationException(method.getName());
            });
        try (var builder = new PipelineBuilder(device); var source = new Source(resources)) {
            var generate = PipelineBuilder.class.getDeclaredMethod("generateBackendCreateInfo",
                RenderPipeline.class, RenderPassLayout.Subpass.class, ShaderSource.class);
            generate.setAccessible(true);
            var result = (CompiledRenderPipeline.CreateInfo) generate.invoke(builder, pipeline,
                RenderPassLayouts.COLOR_DEPTH.subpass(0), source);
            assert result.shaders().size() == 2;
            Set<String> uniforms = new HashSet<>();
            for (var uniform : result.uniforms()) uniforms.add(uniform.name());
            assert uniforms.containsAll(Set.of("Globals", "DynamicTransforms", "Projection")) : uniforms;
            System.out.println("End Veil shaders and bind groups accepted (zeroToOne=" + zeroToOne + "): " + uniforms);
        } finally {
            for (SPIRVModule module : modules) module.close();
        }
    }

    private static final class Source implements ShaderSource {
        private final Path resources;
        private final Map<Identifier, CachedIncludeSource> includes = new HashMap<>();

        Source(Path resources) {
            this.resources = resources;
        }

        private String read(String path) {
            try {
                Path local = resources.resolve(path);
                if (Files.isRegularFile(local)) return Files.readString(local);
                try (var in = TestEndVeil.class.getClassLoader().getResourceAsStream(path)) {
                    return in == null ? null : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                }
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }

        @Override public String getShader(Identifier id, ShaderType type) {
            return read("assets/" + id.getNamespace() + "/shaders/" + id.getPath() + type.getExtension());
        }

        @Override public CachedIncludeSource getInclude(Identifier id) {
            return includes.computeIfAbsent(id, key -> {
                String text = read("assets/" + key.getNamespace() + "/shaders/include/" + key.getPath());
                return text == null ? CachedIncludeSource.createError("Missing include: " + key) : CachedIncludeSource.create(key, text);
            });
        }

        @Override public void close() {
            includes.values().forEach(CachedIncludeSource::close);
        }
    }
}
