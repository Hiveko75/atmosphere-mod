package vf.atmosphere;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.fabric.api.resource.v1.pack.PackActivationType;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

/**
 * Atmosphere effects without Polytone. Dust and sandstorms in deserts, badlands and savannas: light in clear
 * weather, a storm in rain, stronger in thunder. Rain rings on water, rain and bubbles in the colour of their
 * biome, an animated End sky. Client-only. The grains that collide, the tumbleweeds and the rain rings are
 * ordinary particles of the game; the dust in the air is drawn by this mod. Five small mixins colour the game's
 * rain drops and bubbles as they are made; nothing hooks the particle engine. No calls into AsyncParticles, no
 * worker threads of its own.
 */
public final class Atmosphere implements ClientModInitializer {
    static final Logger LOG = LoggerFactory.getLogger("Atmosphere");
    /** Present when the Atmosphere resource pack draws the same dust through Polytone. */
    private static final Identifier PACK_DUST = Identifier.parse("vf_atmosphere:polytone/custom_particles/storm_grain.json");

    /** A resource pack inside the mod that holds Atmosphere's settings for the mod Atmospherics. Off at first. */
    static final String ATMOSPHERICS_PRESET = "vf_atmosphere:atmospherics_preset";

    private record Frame(AirDust.Packet dust, Haze.Packet haze, Benchmark.Sample sample) {}

    private static final RenderStateDataKey<Frame> KEY = RenderStateDataKey.create(() -> "vf_atmosphere:dust");
    private static volatile Air air = Air.CALM;
    private static volatile Vec3 viewer = Vec3.ZERO;
    private static volatile boolean packsLoaded = true;

    private static final Settings settings = new Settings();
    private final GroundEmitter ground = new GroundEmitter();
    private final AirDust airDust = new AirDust();
    private final Haze haze = new Haze();
    private boolean hazing;
    private ClientLevel world;
    private volatile Frame frame;
    private volatile boolean failed;
    private boolean packDraws;
    private boolean drawing;
    private Benchmark benchmark;
    private boolean openSettings;

    /** The wind and storm strength of the current tick. */
    static Air air() {
        return air;
    }

    static Settings settings() {
        return settings;
    }

    /**
     * True while the mod Atmospherics is installed: it has its own sky, fog and haze for the same biomes, and two
     * of each are never wanted.
     */
    static boolean atmosphericsInstalled() {
        return FabricLoader.getInstance().isModLoaded("atmospherics");
    }

    private static Boolean olderPresentationTweaks;

    /**
     * True beside a Presentation Tweaks from before 25 December 2026, which still draws the haze ring, colours the
     * rain of the pale garden and keeps the sun in the rain itself. The mod leaves those three to it then.
     */
    static boolean olderPresentationTweaks() {
        Boolean known = olderPresentationTweaks;
        if (known == null) {
            boolean found = false;
            if (FabricLoader.getInstance().isModLoaded("presentation-tweaks")) {
                try {
                    Class.forName("io.github.hiveko.presentationtweaks.sky.SunInRain", false, Atmosphere.class.getClassLoader());
                    found = true;
                } catch (ClassNotFoundException | LinkageError e) {
                    found = false;
                }
            }
            if (found) LOG.info("An older Presentation Tweaks is installed: the haze ring, black rain and the sun in the rain are left to it");
            olderPresentationTweaks = known = found;
        }
        return known;
    }

    /** Where the own player stood at the current tick. */
    static Vec3 viewer() {
        return viewer;
    }

    @Override
    public void onInitializeClient() {
        settings.load();
        LOG.info("Atmosphere 0.1.0, dust and sandstorms {}, AsyncParticles {}", settings.sandstorm ? "on" : "off",
            FabricLoader.getInstance().getModContainer("asyncparticles")
                .map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("absent"));
        // Textures and presets ship as resource packs inside the mod. End Veil uses its existing pack as a
        // switch only, so all four can be switched from either settings screen.
        FabricLoader.getInstance().getModContainer("vf_atmosphere").ifPresent(mod -> {
            pack(mod, Water.RAIN_LOOK, "rain", PackActivationType.DEFAULT_ENABLED);
            pack(mod, Water.BUBBLES, "bubbles", PackActivationType.DEFAULT_ENABLED);
            pack(mod, EndVeilRenderer.PACK_ID, "end_veil", PackActivationType.DEFAULT_ENABLED);
            pack(mod, Sky.PACK_ID, "sky_and_fog", PackActivationType.DEFAULT_ENABLED);
            pack(mod, ATMOSPHERICS_PRESET, "atmospherics_preset", PackActivationType.NORMAL);
        });
        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(Identifier.parse("vf_atmosphere:settings"),
            (ResourceManagerReloadListener) manager -> {
                EndVeilRenderer.reload(manager);
                HazeRenderer.reload(manager);
                Sky.reload(manager);
                packsLoaded = true;
            });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> dispatcher.register(
            literal("atmosphere").executes(c -> {
                settings.load();
                c.getSource().sendFeedback(status());
                return 1;
            }).then(literal("on").executes(c -> {
                c.getSource().sendFeedback(turn(true));
                return 1;
            })).then(literal("off").executes(c -> {
                c.getSource().sendFeedback(turn(false));
                return 1;
            })).then(literal("settings").executes(c -> {
                // The chat screen closes after the command, so the settings screen opens on the next tick.
                openSettings = true;
                return 1;
            })).then(literal("test").executes(c -> {
                if (failed || packDraws) {
                    c.getSource().sendError(status());
                    return 0;
                }
                benchmark = new Benchmark();
                LOG.info("Atmosphere test started");
                c.getSource().sendFeedback(Component.translatable("vf_atmosphere.test.start"));
                return 1;
            }))));
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        LevelExtractionEvents.END_EXTRACTION.register(ctx -> ((FabricRenderState) ctx.levelState()).setData(KEY, frame));
        LevelRenderEvents.AFTER_RENDER_PASS.register(ctx -> {
            Frame current = ((FabricRenderState) ctx.levelState()).getData(KEY);
            if (failed || current == null) return;
            try {
                if (current.haze != null) HazeRenderer.draw(ctx, current.haze);
                if (current.dust != null && !current.dust.isEmpty()) DustRenderer.draw(ctx, current.dust);
                if (current.sample != null) current.sample.frame(System.nanoTime());
            } catch (RuntimeException | LinkageError e) {
                failed = true;
                LOG.error("Drawing the dust or the haze failed. Both are off until the game is restarted", e);
            }
        });
    }

    private static void pack(ModContainer mod, String id, String name, PackActivationType type) {
        ResourceLoader.registerBuiltinPack(Identifier.parse(id), mod,
            Component.translatable("config.vf_atmosphere." + name), type);
    }

    /** Works out again which effects are on: after resource packs were loaded and after a setting changed. */
    static void settingsChanged() {
        packsLoaded = true;
    }

    private Component status() {
        if (failed) return Component.translatable("vf_atmosphere.dust.failed");
        if (packDraws) return Component.translatable("vf_atmosphere.dust.pack");
        // "Dust and sandstorms: ON", with the game's own words for on and off.
        return Component.translatable("options.generic_value", Component.translatable("config.vf_atmosphere.sandstorm"),
            Component.translatable(settings.sandstorm ? "options.on" : "options.off"));
    }

    private Component turn(boolean on) {
        if (benchmark != null) {
            // During a test, on and off only end the test.
            benchmark = null;
            LOG.info("Atmosphere test ended early");
            return status();
        }
        settings.sandstorm = on;
        settings.save();
        return status();
    }

    private void tick(Minecraft client) {
        if (openSettings) {
            openSettings = false;
            client.gui.setScreen(new SettingsScreen(null));
        }
        ClientLevel level = client.level;
        if (level != world) {
            world = level;
            benchmark = null;
            stop();
            haze.reset();
            hazing = false;
            // The buffers that keep a tick's dust and haze on the graphics card are made again when needed.
            DustRenderer.close();
            HazeRenderer.closeBuffers();
            // Never two storms at once: where the resource pack draws the dust with Polytone, this mod leaves it alone.
            packDraws = level != null && FabricLoader.getInstance().isModLoaded("polytone")
                && client.getResourceManager().getResource(PACK_DUST).isPresent();
            packsLoaded = true;
            if (packDraws) LOG.info("The Atmosphere resource pack draws the dust and sandstorms through Polytone; the mod's dust stays off");
        }
        if (packsLoaded) {
            packsLoaded = false;
            Water.refresh(packDraws);
            // Sky, fog and colours: not where the resource pack sets them through Polytone, and not beside Atmospherics.
            // The clouds: not where the resource pack replaces the game's cloud shaders for Polytone.
            Clouds.set(settings.softClouds && !packDraws, settings.cloudLight && !packDraws);
            Sky.choose(Sky.enabled() && !packDraws && !atmosphericsInstalled(), Clouds.inUse(), settings.cloudLight && !packDraws);
        }
        if (level == null || client.player == null || failed) {
            frame = null;
            return;
        }
        if (client.isPaused()) return;
        if (benchmark != null && benchmark.done()) {
            for (String line : benchmark.results()) LOG.info("{}", line);
            client.player.sendSystemMessage(Component.translatable("vf_atmosphere.test.done"));
            benchmark = null;
        }
        boolean on = !packDraws && (benchmark != null ? benchmark.dust() : settings.sandstorm);
        long begin = System.nanoTime();
        AirDust.Packet dust = null;
        Air now = Air.at(level.getGameTime(), level.getRainLevel(1f), level.getThunderLevel(1f));
        air = now;
        viewer = client.player.position();
        if (!packDraws) ground.tick(client, level, now, settings, on);
        if (on) {
            dust = airDust.tick(client, level, now, settings.floatingDust);
            drawing = true;
        } else if (drawing) {
            stop();
        }
        // The haze: not where the resource pack draws it through Polytone, and not beside Atmospherics' own.
        Haze.Packet puffs = null;
        if (!packDraws && !atmosphericsInstalled() && HazeRenderer.ready()
                && (settings.netherHaze || settings.endHaze || settings.overworldHaze)) {
            puffs = haze.tick(client, level, settings);
            hazing = true;
        } else if (hazing) {
            haze.reset();
            hazing = false;
        }
        Benchmark.Sample sample = benchmark == null ? null
            : benchmark.record(System.nanoTime() - begin, dust == null ? 0 : dust.openCount() + dust.shelteredCount());
        frame = dust == null && puffs == null && sample == null ? null : new Frame(dust, puffs, sample);
    }

    /** Drops the dust in the air. Grains already handed to the game's particle engine run out by themselves. */
    private void stop() {
        frame = null;
        drawing = false;
        ground.reset();
        airDust.reset();
    }
}
