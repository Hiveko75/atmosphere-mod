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

        // The pipeline that reads the stars from a picture: the same in everything but its name and the define.
        RenderPipeline texture = EndVeilRenderer.starTexturePipeline();
        assert texture.getLocation().equals(Identifier.parse("vf_atmosphere:pipeline/end_veil_star_texture"));
        assert texture.getShaders().equals(veil.getShaders());
        assert texture.getBindGroupLayouts().equals(veil.getBindGroupLayouts());
        assert texture.getVertexFormatBindings().equals(veil.getVertexFormatBindings());
        assert texture.getPrimitiveTopology() == veil.getPrimitiveTopology();
        assert Objects.equals(texture.getDepthStencilState(), veil.getDepthStencilState());
        assert texture.getPolygonMode() == veil.getPolygonMode() && texture.isCull() == veil.isCull();
        // Element by element: the game's list compares its entries by identity.
        assert texture.getColorTargetStates().size() == veil.getColorTargetStates().size();
        for (int i = 0; i < veil.getColorTargetStates().size(); i++) {
            assert texture.getColorTargetStates().get(i).equals(veil.getColorTargetStates().get(i));
        }
        assert texture.pushConstantSize() == veil.pushConstantSize();
        assert !texture.getShaderDefines().equals(veil.getShaderDefines());
        assert texture.getShaderDefines().flags().equals(Set.of(EndVeilRenderer.STAR_TEXTURE));
        assert texture.getShaderDefines().values().isEmpty();
        System.out.println("End Veil star picture pipeline differs only by its define");
        hook();
        flash();
        stars();

        Path resources = Path.of("src/main/resources");
        assert Files.isRegularFile(resources.resolve("resourcepacks/end_veil/assets/vf_atmosphere/end_veil/enabled.json"));
        try (var files = Files.walk(resources)) {
            assert files.noneMatch(path -> path.toString().replace('\\', '/').contains("/assets/minecraft/shaders/core/position_tex_color."));
        }
        if (Arrays.asList(args).contains("--shaders")) {
            for (boolean zeroToOne : new boolean[]{false, true}) {
                assert !compile(veil, resources, zeroToOne).contains("Sampler0");
                assert compile(texture, resources, zeroToOne).contains("Sampler0");
            }
        }
    }

    /**
     * The End flash: its direction is the middle of the game's flash picture, worked out the way the game places
     * that picture; and the three places in the game's class the hooks rely on are there once each, in the order
     * they are relied on.
     */
    private static void flash() throws Exception {
        float[][] angles = {{0f, 0f}, {-60f, 0f}, {10f, 0f}, {-25f, 90f}, {-25f, -90f}, {-40f, 137f}, {5f, -180f}, {-13.5f, 61.25f}};
        for (float[] angle : angles) {
            // SkyRenderer.renderEndFlash and applyCelestialBodyTransform, read in the 26.4.1 jar.
            com.mojang.blaze3d.vertex.PoseStack pose = new com.mojang.blaze3d.vertex.PoseStack();
            pose.rotateDegrees(com.mojang.math.Axis.YP, 180f - angle[1]);
            pose.rotateDegrees(com.mojang.math.Axis.XP, -90f - angle[0]);
            org.joml.Vector3f middle = new org.joml.Matrix4f(pose.last().pose()).translate(0f, 100f, 0f).scale(60f, 1f, 60f)
                .transformPosition(new org.joml.Vector3f(0f, 0f, 0f)).normalize();
            org.joml.Vector3f direction = EndVeilRenderer.flashDirection(angle[0], angle[1]);
            assert Math.abs(direction.length() - 1f) < 1e-5f;
            assert direction.distance(middle) < 1e-5f : angle[0] + " " + angle[1] + ": " + direction + " " + middle;
            // The same as a formula: up by -xAngle, and yAngle 0 is towards +z.
            double x = Math.toRadians(angle[0]), y = Math.toRadians(angle[1]);
            assert direction.distance((float) (-Math.cos(x) * Math.sin(y)), (float) -Math.sin(x), (float) (Math.cos(x) * Math.cos(y))) < 1e-5f;
        }
        // The game's flashes lie between 10 degrees below and 60 degrees above the horizon (EndFlashState).
        assert Math.abs(EndVeilRenderer.flashDirection(-60f, 0f).y - Math.sin(Math.toRadians(60))) < 1e-5;
        assert Math.abs(EndVeilRenderer.flashDirection(10f, 0f).y + Math.sin(Math.toRadians(10))) < 1e-5;

        List<String> endSky = new ArrayList<>(), render = new ArrayList<>();
        try (var in = TestEndVeil.class.getClassLoader().getResourceAsStream(
                "net/minecraft/client/renderer/SkyRenderer.class")) {
            assert in != null;
            new ClassReader(in).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override public MethodVisitor visitMethod(int access, String name, String descriptor,
                                                           String signature, String[] exceptions) {
                    List<String> calls;
                    if (name.equals("renderEndSky") && descriptor.equals("(Lcom/mojang/renderpearl/api/commands/RenderPass;)V")) calls = endSky;
                    else if (name.equals("render") && descriptor.equals("(Lnet/minecraft/client/renderer/state/level/SkyRenderState;"
                        + "Lcom/mojang/renderpearl/api/commands/RenderPass;Lorg/joml/Vector4f;)V")) calls = render;
                    else return null;
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override public void visitMethodInsn(int opcode, String owner, String name,
                                                              String descriptor, boolean itf) {
                            calls.add(owner + "." + name + descriptor);
                        }
                    };
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        String values = "com/mojang/renderpearl/api/commands/RenderPass.setUniform(Ljava/lang/String;"
            + "Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;)V";
        String pipeline = "com/mojang/blaze3d/systems/RenderSystem.getCompiledPipeline(Lcom/mojang/blaze3d/pipeline/RenderPipeline;"
            + "Lcom/mojang/renderpearl/api/pipeline/RenderPassLayout$Subpass;)Lcom/mojang/renderpearl/api/pipeline/CompiledRenderPipeline;";
        String written = "net/minecraft/client/renderer/DynamicGpuData.writeTransform(Lorg/joml/Matrix4f;)"
            + "Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;";
        assert Collections.frequency(endSky, values) == 1 : "per-draw value binds in renderEndSky: " + Collections.frequency(endSky, values);
        // The pipeline is chosen before the values are bound, and the game wrote them from the model view alone.
        assert endSky.indexOf(pipeline) >= 0 && endSky.indexOf(pipeline) < endSky.indexOf(values);
        assert Collections.frequency(endSky, written) == 1 && endSky.indexOf(written) < endSky.indexOf(values);
        String sky = "net/minecraft/client/renderer/SkyRenderer.renderEndSky(Lcom/mojang/renderpearl/api/commands/RenderPass;)V";
        String picture = "net/minecraft/client/renderer/SkyRenderer.renderEndFlash(Lcom/mojang/renderpearl/api/commands/RenderPass;"
            + "Lcom/mojang/blaze3d/vertex/PoseStack;FFF)V";
        assert Collections.frequency(render, sky) == 1 && Collections.frequency(render, picture) == 1;
        assert render.indexOf(sky) < render.indexOf(picture) : "the End sky is drawn before the flash picture";
        System.out.println("End flash: direction equals the middle of the game's picture for " + angles.length
            + " pairs of angles; one bind of per-draw values in the End sky draw and one flash picture call, in that order");
    }

    /** Check precisely one targeted pipeline call in the actual game class, not just a matching method name. */
    private static void hook() throws Exception {
        int[] matches = {0};
        int[] textures = {0};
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
                            // The one texture bind of the draw, where the star picture goes in.
                            if (opcode == Opcodes.INVOKEINTERFACE &&
                                owner.equals("com/mojang/renderpearl/api/commands/RenderPass") &&
                                name.equals("setUniform") &&
                                descriptor.equals("(Ljava/lang/String;" +
                                    "Lcom/mojang/renderpearl/api/textures/GpuTextureView;" +
                                    "Lcom/mojang/renderpearl/api/textures/GpuSampler;)V")) textures[0]++;
                        }
                    };
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        assert matches[0] == 1 : "Expected one End sky pipeline hook, found " + matches[0];
        assert textures[0] == 1 : "Expected one End sky texture bind, found " + textures[0];
        System.out.println("One matching native End sky pipeline invocation in the game jar");
        System.out.println("One texture bind in the End sky draw");
    }

    /**
     * What the shader relies on when it looks at one tile only: a tile lists every star in it and within 5 places
     * of its edges, and no other; the 3665 stars are all there; and a star keeps its place in the order wherever
     * it is listed, so a pixel adds up its stars in the same order whatever the tile size.
     */
    private static void tiles(int[] entries) {
        int across = EndVeilStars.TILES_ACROSS, size = EndVeilStars.PLACES / across, margin = EndVeilStars.MARGIN;
        assert across * size == EndVeilStars.PLACES && margin < size;
        int distinct = 0;
        for (int face = 0; face < 6; face++) {
            // Every star of the face with the tile it lies in, in the order of that tile's list.
            List<List<Integer>> home = new ArrayList<>();
            for (int i = 0; i < across * across; i++) home.add(new ArrayList<>());
            for (int j = 0; j < across; j++) {
                for (int k = 0; k < across; k++) {
                    int entry = entries[(face * across + j) * across + k], first = entry & 0xffffff, count = entry >>> 24;
                    for (int i = 0; i < count; i++) {
                        int star = entries[EndVeilStars.TILES + first + i], x = star & 1023, y = star >>> 10 & 1023;
                        assert x >= k * size - margin && x < (k + 1) * size + margin
                            && y >= j * size - margin && y < (j + 1) * size + margin : "a star outside its tile's reach";
                        if (x / size == k && y / size == j) {
                            home.get(j * across + k).add(star);
                            distinct++;
                        }
                    }
                }
            }
            for (int j = 0; j < across; j++) {
                for (int k = 0; k < across; k++) {
                    int entry = entries[(face * across + j) * across + k], first = entry & 0xffffff, count = entry >>> 24;
                    List<Integer> listed = new ArrayList<>();
                    for (int i = 0; i < count; i++) listed.add(entries[EndVeilStars.TILES + first + i]);
                    // Everything within reach lies in this tile or in one of the eight around it.
                    int wanted = 0;
                    for (int dj = -1; dj <= 1; dj++) {
                        for (int dk = -1; dk <= 1; dk++) {
                            int nj = j + dj, nk = k + dk;
                            if (nj < 0 || nk < 0 || nj >= across || nk >= across) continue;
                            for (int star : home.get(nj * across + nk)) {
                                int x = star & 1023, y = star >>> 10 & 1023;
                                if (x < k * size - margin || x >= (k + 1) * size + margin
                                    || y < j * size - margin || y >= (j + 1) * size + margin) continue;
                                wanted++;
                                assert listed.contains(star) : "a star within reach of a tile is missing from it";
                            }
                        }
                    }
                    assert wanted == count : "tile " + j + "," + k + " of face " + face + " lists " + count + ", reach holds " + wanted;
                    // The stars of the tile itself come in the same order in every tile that lists them.
                    for (int dj = -1; dj <= 1; dj++) {
                        for (int dk = -1; dk <= 1; dk++) {
                            int nj = j + dj, nk = k + dk;
                            if (nj < 0 || nk < 0 || nj >= across || nk >= across) continue;
                            int other = entries[(face * across + nj) * across + nk], from = other & 0xffffff, n = other >>> 24;
                            int last = -1;
                            for (int star : home.get(j * across + k)) {
                                int at = -1;
                                for (int i = 0; i < n; i++) if (entries[EndVeilStars.TILES + from + i] == star) at = i;
                                if (at < 0) continue;
                                assert at > last : "two stars change places between tiles";
                                last = at;
                            }
                        }
                    }
                }
            }
        }
        assert distinct == 3665 : distinct + " stars";
    }

    /** The star picture's numbers are the shader file's numbers, in the layout the shader reads. */
    private static void stars() throws Exception {
        String shader = Files.readString(Path.of("src/main/resources/assets/vf_atmosphere/shaders/include/end_veil_tables.glsl"));
        int[] entries = EndVeilStars.parse(shader);
        // Counted here a second way: every number between the start of a table and the start of the next.
        int tile = shader.indexOf("const uvec4 EV_TILE["), star = shader.indexOf("const uvec4 EV_STARS["), beams = shader.indexOf("const vec4 EV_BEAMS[");
        assert tile >= 0 && star > tile && beams > star;
        List<Integer> expected = new ArrayList<>();
        var number = java.util.regex.Pattern.compile("0x([0-9a-fA-F]+)u").matcher(shader);
        while (number.find()) {
            if (number.start() > tile && number.start() < beams) expected.add(Integer.parseUnsignedInt(number.group(1), 16));
        }
        assert expected.size() == entries.length : expected.size() + " numbers in the file, " + entries.length + " read";
        for (int i = 0; i < entries.length; i++) assert entries[i] == expected.get(i) : "entry " + i;
        assert entries.length == EndVeilStars.TILES + 6296 : entries.length;
        // What the shader has as plain numbers.
        String sky = Files.readString(Path.of("src/main/resources/assets/vf_atmosphere/shaders/include/end_veil_sky.glsl"));
        assert EndVeilStars.WIDTH == 128 && sky.contains("ivec2(index & 127, index >> 7)");
        assert EndVeilStars.TILES == 6144 && EndVeilStars.TILES_ACROSS == 32;
        assert sky.contains("#define EV_TILES 6144\n") && sky.contains("#define EV_TILES_ACROSS 32\n")
            && sky.contains("#define EV_TILE_SIZE 32.0\n") && sky.contains("evEntry(EV_TILES + (index))")
            && sky.contains("ivec2 tile = ivec2(pos/EV_TILE_SIZE);")
            && sky.contains("int key = (face*EV_TILES_ACROSS+tile.y)*EV_TILES_ACROSS+tile.x;");
        assert EndVeilStars.height(entries.length) == 98;
        tiles(entries);
        int most = 0, drawn = 0;
        for (int i = 0; i < EndVeilStars.TILES; i++) {
            most = Math.max(most, entries[i] >>> 24);
            drawn += entries[i] >>> 24;
        }
        // The star table is filled up to whole groups of four with empty entries.
        int stars = entries.length - EndVeilStars.TILES;
        assert most == 9 && drawn <= stars && stars - drawn < 4 : most + " " + drawn;
        // On average about one star to go through for a pixel (3.17 with tiles of 64 places).
        assert drawn == 6296 && Math.abs(drawn / (double) EndVeilStars.TILES - 1.025) < 0.001 : drawn;
        for (int i = EndVeilStars.TILES + drawn; i < entries.length; i++) assert entries[i] == 0;
        for (String broken : new String[]{"", shader.replace("EV_STARS", "EV_OTHER"), shader.replaceFirst("0x[0-9a-f]+u, ", "")}) {
            try {
                EndVeilStars.parse(broken);
                assert false : "a broken table file was accepted";
            } catch (IllegalArgumentException expectedFailure) {
                // refused, as it should be
            }
        }
        System.out.println("Star picture: " + entries.length + " entries, the numbers of the shader file");
    }

    /** Exercise the real 26.4.1 PipelineBuilder and SPIR-V reflection, without creating a graphics device. */
    private static Set<String> compile(RenderPipeline pipeline, Path resources, boolean zeroToOne) throws Exception {
        return compile(pipeline, resources, zeroToOne, Set.of("Globals", "DynamicTransforms", "Projection"));
    }

    /** The same for any pipeline of the mod: expected names the uniforms the compiled shaders must have. */
    static Set<String> compile(RenderPipeline pipeline, Path resources, boolean zeroToOne, Set<String> expected) throws Exception {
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
            assert uniforms.containsAll(expected) : uniforms;
            System.out.println(pipeline.getLocation() + " shaders and bind groups accepted (zeroToOne=" + zeroToOne + "): " + uniforms);
            return uniforms;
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
