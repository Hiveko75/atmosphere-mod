package vf.atmosphere;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.List;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.ARGB;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * The haze ring: a soft band of colour around the horizon, per biome, from the resource packs'
 * {@code assets/sky-fade/haze.json} ({@link HazeSettings}); the mod's own "Sky, fog and colours" pack carries one.
 * It came from Presentation Tweaks' sky fade, which drew it until 25 December 2026.
 *
 * <p>The ring is part of the sky picture the game's Improved Fog fades the terrain into. It is drawn with the game's
 * own pipeline for the sunrise glow (coloured triangles, blended, no depth), as small fans on a cylinder around the
 * camera; the band heights are set with the transform, so the meshes are made once. Not drawn while an Iris shader
 * pack is in use (the shader pack draws its own sky), and left to the mod Atmospherics while that is installed.
 */
public final class HazeRing {
    private static final int SEGMENTS = 16;
    private static final int ROWS = 3;
    private static final int FANS = SEGMENTS * ROWS;
    private static final float RADIUS = 50f;
    private static final long BIOME_MS = 250;
    private static final long PACKS_MS = 1000;

    private static final HazeState STATE = new HazeState();
    private static HazeSettings settings = new HazeSettings();
    private static int packsKey;
    private static long packsCheckedAt;

    private static float fogR = 0.7f, fogG = 0.8f, fogB = 1f;
    private static String biome;
    private static long biomeCheckedAt;
    /** Time of day in ticks, 0 to 24000 (0 = sunrise). */
    private static float dayTicks;
    private static float rain;
    private static float thunder;
    private static Object lastLevel;
    private static long lastFrame;

    /** Band going up from y = 0 (clear) to y = 1 (solid), and the same going down to y = -1. */
    private static GpuBuffer bandUp;
    private static GpuBuffer bandDown;
    /** The same two bands, strongest towards +x and fading to nothing at the sides (for the twilight side). */
    private static GpuBuffer sideUp;
    private static GpuBuffer sideDown;
    private static boolean failed;

    private HazeRing() {}

    /** The fog colour, the time, the weather and the biome of this frame. */
    private static void frame(Camera camera, ClientLevel level, Vector4f fogColor) {
        fogR = fogColor.x();
        fogG = fogColor.y();
        fogB = fogColor.z();
        dayTicks = (float) (level.getOverworldClockTime() % 24000L);
        rain = Math.max(0f, Math.min(1f, level.getRainLevel(1f)));
        thunder = Math.max(0f, Math.min(1f, level.getThunderLevel(1f)));
        if (level != lastLevel) {
            lastLevel = level;
            biome = null;
            biomeCheckedAt = 0;
            STATE.reset();
        }
        long now = System.currentTimeMillis();
        if (now - biomeCheckedAt >= BIOME_MS) {
            biomeCheckedAt = now;
            biome = level.getBiome(camera.blockPosition()).unwrapKey()
                    .map(key -> key.identifier().toString()).orElse(null);
        }
    }

    /**
     * Draws the haze ring into the sky pass. {@code sunAngle} in radians, 0 at noon; {@code fogColor} is the fog
     * colour the game hands to its own sky drawing.
     */
    public static void draw(RenderPass pass, float sunAngle, Vector4f fogColor) {
        if (failed || fogColor == null || !Atmosphere.settings().hazeRing || Atmosphere.atmosphericsInstalled()
                || Atmosphere.olderPresentationTweaks() || EndVeilRenderer.shaderPackInUse()) return;
        Minecraft client = Minecraft.getInstance();
        if (client.level == null) return;
        try {
            frame(client.gameRenderer.mainCamera(), client.level, fogColor);
            long now = System.nanoTime();
            float seconds = lastFrame == 0 ? 0f : (now - lastFrame) / 1.0e9f;
            lastFrame = now;

            reloadIfPacksChanged();
            float day = settings.nightStart >= 0
                    ? 1f - HazeSettings.window(dayTicks, settings.nightStart, settings.nightEnd)
                    : Math.max(0f, Math.min(1f, (float) Math.cos(sunAngle) * 2f + 0.5f));
            HazeSettings.Tint violet = settings.violet;
            STATE.ring(settings.isEmpty() ? null : settings.look(biome), day, fogR, fogG, fogB, seconds,
                    violet == null ? -1 : violet.color, violet == null ? 0f : violet.at(dayTicks),
                        violet == null ? Float.NaN : violet.top, rain, thunder);

            boolean drawRing = STATE.strength > 0.003f;
            ringDrawnAt = drawRing ? now : 0;
            if (!drawRing) return;
            if (bandUp == null) build();

            Matrix4f base = RenderSystem.getModelViewMatrixCopy().scale(RADIUS);
            pass.pushDebugGroup(() -> "Atmosphere haze ring");
            // 26.4: the sunrise glow's pipeline comes from RenderPipelines.sky, compiled for the pass's subpass
            pass.setPipeline(RenderSystem.getCompiledPipeline(
                    RenderPipelines.sky(new RenderPipelines.SkyParameters(SkyRenderer.SkyElement.SUNRISE_SUNSET)),
                    pass.activeSubpass()));
            RenderSystem.bindDefaultUniforms(pass);
            float[] angles = STATE.ringAngles();
            float bottom = tan(angles[0]);
            float middle = tan(angles[1]);
            float top = tan(angles[2]);
            Vector4f color = new Vector4f(STATE.r, STATE.g, STATE.b, STATE.strength);
            fans(pass, bandUp, FANS, 4,
                    new Matrix4f(base).translate(0f, bottom, 0f).scale(1f, middle - bottom, 1f), color);
            fans(pass, bandDown, FANS, 4,
                    new Matrix4f(base).translate(0f, top, 0f).scale(1f, top - middle, 1f), color);
            // Twilight: the ring turned towards the twilight colour on the side of the sun. The sun is in
            // the east (+x) at sunrise and in the west at sunset; the side bands fade out to both sides.
            HazeSettings.Tint twilight = settings.twilight;
            float glow = twilight == null ? 0f : twilight.at(dayTicks);
            if (glow > 0.01f) {
                float sunX = (float) -Math.sin(dayTicks / 24000.0 * Math.PI * 2.0 - Math.PI / 2.0);
                float amount = Math.min(1f, glow * (1f - rain) * Math.abs(sunX) * 1.57f) * 0.85f;
                if (amount > 0.01f) {
                    Matrix4f side = new Matrix4f(base);
                    if (sunX < 0f) side.rotateY((float) Math.PI);
                    Vector4f tint = new Vector4f(((twilight.color >> 16) & 255) / 255f,
                            ((twilight.color >> 8) & 255) / 255f, (twilight.color & 255) / 255f,
                            amount * Math.min(1f, STATE.strength));
                    fans(pass, sideUp, FANS, 4,
                            new Matrix4f(side).translate(0f, bottom, 0f).scale(1f, middle - bottom, 1f), tint);
                    fans(pass, sideDown, FANS, 4,
                            new Matrix4f(side).translate(0f, top, 0f).scale(1f, top - middle, 1f), tint);
                }
            }
            pass.popDebugGroup();
        } catch (RuntimeException e) {
            failed = true;
            Atmosphere.LOG.error("The haze ring could not be drawn; it is off until the game restarts", e);
        }
    }

    private static long ringDrawnAt;

    /**
     * The colour at the horizon while a haze ring is being drawn: the ring over the game's fog colour, as
     * strong as the ring is. Null when there is no ring (off, strength 0, shader pack, not drawn lately).
     */
    public static float[] horizonColor() {
        if (ringDrawnAt == 0 || System.nanoTime() - ringDrawnAt > 1_000_000_000L) return null;
        float a = Math.min(1f, STATE.strength);
        return new float[] {fogR + (STATE.r - fogR) * a, fogG + (STATE.g - fogG) * a, fogB + (STATE.b - fogB) * a};
    }

    private static void fans(RenderPass pass, GpuBuffer buffer, int count, int vertices, Matrix4f transform, Vector4f color) {
        GpuBufferSlice slice = RenderSystem.getDynamicUniforms().writeTransform(transform, color);
        pass.setUniform("DynamicTransforms", slice);
        pass.setVertexBuffer(0, buffer.slice());
        for (int i = 0; i < count; i++) {
            pass.draw(vertices, 1, i * vertices, 0);
        }
    }

    private static float tan(float degrees) {
        return (float) Math.tan(Math.toRadians(degrees));
    }

    /** Opacity across a band: 0 at one edge, 1 at the other, flat at both ends. */
    private static float ease(float u) {
        return u * u * (3f - 2f * u);
    }

    private static void build() {
        bandUp = band(true, false);
        bandDown = band(false, false);
        sideUp = band(true, true);
        sideDown = band(false, true);
    }

    /**
     * A band on a cylinder of radius 1 as one small fan (a quad) per piece. The corners are ordered so
     * that each piece faces the camera in the middle, as the game's sunrise fan does.
     */
    private static GpuBuffer band(boolean up, boolean oneSide) {
        int vertices = FANS * 4;
        try (ByteBufferBuilder bytes = ByteBufferBuilder.exactlySized(vertices * DefaultVertexFormat.POSITION_COLOR.getVertexSize())) {
            BufferBuilder builder = new BufferBuilder(bytes, PrimitiveTopology.TRIANGLE_FAN, DefaultVertexFormat.POSITION_COLOR);
            for (int row = 0; row < ROWS; row++) {
                float u0 = row / (float) ROWS;
                float u1 = (row + 1) / (float) ROWS;
                float e0 = ease(u0);
                float e1 = ease(u1);
                float y0 = up ? u0 : -u0;
                float y1 = up ? u1 : -u1;
                for (int i = 0; i < SEGMENTS; i++) {
                    double a = (up ? i : i + 1) * (Math.PI * 2.0 / SEGMENTS);
                    double b = (up ? i + 1 : i) * (Math.PI * 2.0 / SEGMENTS);
                    float ax = (float) Math.cos(a), az = (float) Math.sin(a);
                    float bx = (float) Math.cos(b), bz = (float) Math.sin(b);
                    // One-sided bands: full towards +x (where cos is 1), nothing from the sides on.
                    float wa = oneSide ? Math.max(0f, ax) : 1f;
                    float wb = oneSide ? Math.max(0f, bx) : 1f;
                    builder.addVertex(ax, y0, az).setColor(ARGB.white(e0 * wa));
                    builder.addVertex(bx, y0, bz).setColor(ARGB.white(e0 * wb));
                    builder.addVertex(bx, y1, bz).setColor(ARGB.white(e1 * wb));
                    builder.addVertex(ax, y1, az).setColor(ARGB.white(e1 * wa));
                }
            }
            return upload(builder, (up ? "Atmosphere haze band up" : "Atmosphere haze band down") + (oneSide ? " (one side)" : ""));
        }
    }

    private static GpuBuffer upload(BufferBuilder builder, String name) {
        try (MeshData mesh = builder.buildOrThrow()) {
            return RenderSystem.getDevice().createBuffer(() -> name, GpuBuffer.USAGE_VERTEX, mesh.vertexBuffer());
        }
    }

    /** Reads the haze files again when the list of loaded resource packs is not the one it was read from. */
    private static void reloadIfPacksChanged() {
        long now = System.currentTimeMillis();
        if (now - packsCheckedAt < PACKS_MS) return;
        packsCheckedAt = now;
        ResourceManager resources = Minecraft.getInstance().getResourceManager();
        int key = resources.listPacks().mapToInt(System::identityHashCode).reduce(17, (a, b) -> a * 31 + b);
        if (key == packsKey) return;
        packsKey = key;
        HazeSettings read = new HazeSettings();
        List<Resource> files = resources.getResourceStack(Identifier.fromNamespaceAndPath("sky-fade", "haze.json"));
        for (Resource file : files) {
            try (BufferedReader reader = file.openAsReader()) {
                read.add(reader, file.sourcePackId());
            } catch (IOException e) {
                Atmosphere.LOG.warn("Haze ring: could not open haze.json from {} ({})", file.sourcePackId(), e.toString());
            }
        }
        settings = read;
        if (read.isEmpty()) {
            Atmosphere.LOG.info("Haze ring: no resource pack has assets/sky-fade/haze.json; no haze ring");
        } else {
            Atmosphere.LOG.info("Haze ring: haze ring settings for {} biomes from {} resource pack file(s)",
                    read.biomeCount(), files.size());
        }
    }
}
