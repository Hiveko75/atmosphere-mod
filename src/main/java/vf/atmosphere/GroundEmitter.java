package vf.atmosphere;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;

import java.util.function.Predicate;

/**
 * Lifts grains off the ground, starts tumbleweeds, plays the wind and draws rain rings on water. Each tick it looks
 * at random blocks around the player, as often and as far as the game does for its own block effects (667 blocks
 * within 16 and 667 within 32 blocks). Sand, red sand, terracotta, coarse dirt and savanna grass under open sky
 * give off dust; still water under open sky gets rings. Client thread only.
 *
 * <p>With rain rings alone (no dust biome near) the looks are left out while no water can be in reach: twice a
 * second the chunk sections around the player are asked whether their block lists hold water at all.
 */
final class GroundEmitter {
    private static final Identifier SPRITE = Identifier.parse("vf_atmosphere:dust");
    private static final Identifier DEAD_BUSH = Identifier.withDefaultNamespace("block/dead_bush");
    private static final Identifier[] RING = new Identifier[RainRing.FRAMES];

    static {
        for (int i = 0; i < RING.length; i++) RING[i] = Identifier.parse("vf_atmosphere:rain_ring_" + i);
    }
    private static final Identifier SOFT_WIND = Identifier.parse("vf_atmosphere:sandstorm.soft_wind");
    private static final Identifier STRONG_WIND = Identifier.parse("vf_atmosphere:sandstorm.strong_wind");
    private static final SoundEvent SOFT = SoundEvent.createVariableRangeEvent(SOFT_WIND);
    private static final SoundEvent STRONG = SoundEvent.createVariableRangeEvent(STRONG_WIND);
    private static final int TRIES = 667;
    /** How far a look can land from the player, and how much further the water check reaches (see waterNear). */
    private static final int REACH = 32, WATER_MARGIN = 16, WATER_LOOK_TICKS = 10;
    private static final Predicate<BlockState> IS_WATER = state -> state.is(Blocks.WATER);

    private final RandomSource random = RandomSource.create();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
    private boolean near;
    private boolean warned;
    private boolean windSounds;
    private TextureAtlasSprite bush;
    private final TextureAtlasSprite[] ring = new TextureAtlasSprite[RainRing.FRAMES];
    private int untilLook;
    private boolean waterNear;
    private int untilWaterLook;

    void reset() {
        near = false;
        untilLook = 0;
        waterNear = false;
        untilWaterLook = 0;
    }

    /** dust: the sandstorm is on. Rain rings follow their own setting and need no dust biome. */
    void tick(Minecraft client, ClientLevel level, Air air, Settings settings, boolean dust) {
        int px = client.player.getBlockX(), py = client.player.getBlockY(), pz = client.player.getBlockZ();
        if (dust && --untilLook <= 0) {
            untilLook = 20;
            near = dustBiomeNear(level, px, py, pz);
        }
        dust &= near;
        boolean rings = Water.rainRings() && air.storm() > 0;
        if (!dust && !rings) return;
        if (!dust) {
            // Rain rings alone: the looks can only ever find water, so they wait until some is in reach.
            if (--untilWaterLook <= 0) {
                untilWaterLook = WATER_LOOK_TICKS;
                waterNear = waterNear(level, px, py, pz);
            }
            if (!waterNear) return;
        }
        TextureAtlas atlas = client.getAtlasManager().getAtlasOrThrow(AtlasIds.PARTICLES);
        TextureAtlasSprite sprite = atlas.getSprite(SPRITE);
        for (int i = 0; i < RainRing.FRAMES; i++) ring[i] = atlas.getSprite(RING[i]);
        if (sprite == atlas.missingSprite() || ring[0] == atlas.missingSprite()) {
            if (!warned) Atmosphere.LOG.warn("Particle textures {} or {} are missing: no grains and no rain rings", SPRITE, RING[0]);
            warned = true;
            return;
        }
        bush = dust && air.thunder() > 0.5f ? client.getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS).getSprite(DEAD_BUSH) : null;
        windSounds = client.getSoundManager().getSoundEvent(SOFT_WIND) != null
            && client.getSoundManager().getSoundEvent(STRONG_WIND) != null;
        Vec3 eye = client.gameRenderer.mainCamera().position();
        ParticleStatus amount = client.options.particles().get();
        double x = client.player.getX(), z = client.player.getZ();
        for (int i = 0; i < TRIES; i++) {
            look(client, level, air, settings, sprite, eye, amount, x, z, px, py, pz, REACH / 2, dust, rings);
            look(client, level, air, settings, sprite, eye, amount, x, z, px, py, pz, REACH, dust, rings);
        }
    }

    /** Is a desert, badlands or savanna within reach? Checked on a grid of 25 points, once a second. */
    private boolean dustBiomeNear(ClientLevel level, int px, int py, int pz) {
        for (int dx = -32; dx <= 32; dx += 16) {
            for (int dz = -32; dz <= 32; dz += 16) {
                pos.set(px + dx, py, pz + dz);
                if (level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4) && Dust.blowsIn(level.getBiome(pos))) return true;
            }
        }
        return false;
    }

    /**
     * Can a look find water? True when a chunk section within the looks' reach, or up to 16 blocks beyond it, has
     * water in its list of blocks (a section with very many kinds of blocks always counts). The 16 blocks cover
     * the way a player goes until the next check at up to 32 blocks a second.
     */
    static boolean waterNear(ClientLevel level, int px, int py, int pz) {
        int far = REACH + WATER_MARGIN;
        int lowest = Math.max(py - far, level.getMinY()) >> 4, highest = Math.min(py + far, level.getMaxY()) >> 4;
        for (int cx = px - far >> 4; cx <= px + far >> 4; cx++) {
            for (int cz = pz - far >> 4; cz <= pz + far >> 4; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
                if (chunk == null) continue;
                LevelChunkSection[] sections = chunk.getSections();
                for (int sy = lowest; sy <= highest; sy++) {
                    int index = chunk.getSectionIndexFromSectionY(sy);
                    if (index < 0 || index >= sections.length) continue;
                    LevelChunkSection section = sections[index];
                    if (!section.hasOnlyAir() && section.maybeHas(IS_WATER)) return true;
                }
            }
        }
        return false;
    }

    private void look(Minecraft client, ClientLevel level, Air air, Settings settings, TextureAtlasSprite sprite,
                      Vec3 eye, ParticleStatus amount, double playerX, double playerZ, int px, int py, int pz, int reach,
                      boolean dust, boolean rings) {
        pos.set(px + random.nextInt(reach) - random.nextInt(reach),
            py + random.nextInt(reach) - random.nextInt(reach),
            pz + random.nextInt(reach) - random.nextInt(reach));
        Block block = level.getBlockState(pos).getBlock();
        if (block == Blocks.WATER) {
            if (rings) rings(client, level, air, eye, amount);
            return;
        }
        Dust.Source source = dust ? Dust.source(block) : null;
        if (source == null) return;
        Holder<Biome> biome = level.getBiome(pos);
        if (!Dust.gives(source, biome)) return;

        double cx = pos.getX() + 0.5, cy = pos.getY() + 0.5, cz = pos.getZ() + 0.5;
        // Fewer grains start far downwind of the player: they would only fly away from them.
        double speed = air.speed() + 0.0001;
        double downwind = ((cx - playerX) * air.windX() + (cz - playerZ) * air.windZ()) / speed;
        float storm = air.storm(), thunder = air.thunder();

        double chance = source.ground() * storm * settings.groundGrains * weight(downwind, 30 * speed);
        if (chance > 0 && random.nextDouble() < chance && free(level, 3, 8)) {
            int count = Mth.floor(1 + 1.5 * thunder + random.nextDouble());
            double swirl = air.swirl(cx, cz);
            float shade = air.shade(cx, cy, cz);
            for (int i = 0; i < count; i++) {
                double x = cx + between(-0.5, 0.5), y = cy + 0.56, z = cz + between(-0.5, 0.5);
                if (!wanted(amount) || eye.distanceToSqr(x, y, z) > 1024) continue;
                double up = random.nextDouble() < 0.45 ? between(0.11, 0.176) : between(0.033, 0.098);
                client.particleEngine.add(new Grain.OnGround(level, x, y, z,
                    air.flowX(swirl) * between(0.5, 0.9), up, air.flowZ(swirl) * between(0.5, 0.9), sprite,
                    tint(source.red(), shade), tint(source.green(), shade), tint(source.blue(), shade)));
            }
        }

        chance = source.storm() * (0.03 + 0.6 * storm + 0.35 * thunder) * settings.stormGrains * weight(downwind, 60 * speed);
        if (chance > 0 && random.nextDouble() < chance && free(level, 3, 8)) {
            double x = cx + between(-0.5, 0.5), y = cy + between(1.5, 13), z = cz + between(-0.5, 0.5);
            probe.set(Mth.floor(x), Mth.floor(y), Mth.floor(z));
            if (wanted(amount) && eye.distanceToSqr(x, y, z) <= 1024 && level.canSeeSky(probe)) {
                double swirl = air.swirl(cx, cz);
                float shade = air.shade(x, y, z);
                float[] colour = Dust.inTheAir(level.getBiome(probe));
                client.particleEngine.add(new Grain.InStorm(level, x, y, z,
                    air.flowX(swirl) * between(0.75, 1), between(-0.004, 0.004), air.flowZ(swirl) * between(0.75, 1), sprite,
                    tint(colour[0], shade), tint(colour[1], shade), tint(colour[2], shade),
                    (float) between(55, 100) * air.calm()));
            }
        }

        // Tumbleweeds: in a thunderstorm, on sand and red sand of deserts and badlands, never two close together.
        if (source.tumbleweeds() && bush != null && !Dust.savanna(biome) && random.nextDouble() < 0.0012 * thunder
                && free(level, 1, 8)) {
            double x = cx + between(-0.3, 0.3), y = cy + 0.6, z = cz + between(-0.3, 0.3);
            if (wanted(amount) && eye.distanceToSqr(x, y, z) <= 1024 && !Tumbleweed.near(x, y, z, level.getGameTime())) {
                client.particleEngine.add(new Tumbleweed(level, x, y, z, bush));
            }
        }

        // The wind: soft in rain, strong in thunder; dry grass rustles now and then in clear weather.
        if (windSounds && storm >= 0.7f && thunder <= 0.5f && random.nextFloat() < 0.02f && free(level, 2, 2)) {
            level.playLocalSound(cx + between(-0.5, 0.5), cy + between(1, 4), cz + between(-0.5, 0.5), SOFT,
                SoundSource.WEATHER, 0.7f, 1f, false);
        }
        if (windSounds && thunder > 0.5f && random.nextFloat() < 0.02f && free(level, 2, 2)) {
            level.playLocalSound(cx + between(-0.5, 0.5), cy + between(1, 4), cz + between(-0.5, 0.5), STRONG,
                SoundSource.WEATHER, 0.3f, 1f, false);
        }
        if (storm < 0.05f && random.nextFloat() < 0.0008f && free(level, 2, 2)) {
            level.playLocalSound(cx + between(-0.5, 0.5), cy + 1, cz + between(-0.5, 0.5), SoundEvents.DRY_GRASS,
                SoundSource.AMBIENT, 1f, 1f, false);
        }
    }

    /**
     * Rain rings: where it rains (not snows) on still water under open sky, two rings near the block, more often
     * the harder it rains.
     */
    private void rings(Minecraft client, ClientLevel level, Air air, Vec3 eye, ParticleStatus amount) {
        if (random.nextFloat() >= air.storm() || level.getFluidState(pos).getType() != Fluids.WATER) return;
        Holder<Biome> biome = level.getBiome(pos);
        if (!biome.value().hasPrecipitation() || biome.value().getBaseTemperature() < 0.15f || !free(level, 1, 1)) return;
        for (int i = 0; i < 2; i++) {
            double x = pos.getX() + 0.5 + between(-1, 1), y = pos.getY() + 0.905, z = pos.getZ() + 0.5 + between(-1, 1);
            probe.set(Mth.floor(x), pos.getY(), Mth.floor(z));
            if (level.getFluidState(probe).getType() != Fluids.WATER || !wanted(amount) || eye.distanceToSqr(x, y, z) > 1024) continue;
            client.particleEngine.add(new RainRing(level, x, y, z, ring, Water.rain(biome)));
        }
    }

    /** Open sky above the block and free air in the blocks from..to above it. */
    private boolean free(ClientLevel level, int from, int to) {
        probe.set(pos.getX(), pos.getY() + 1, pos.getZ());
        if (!level.canSeeSky(probe)) return false;
        for (int up = from; up <= to; up++) {
            probe.setY(pos.getY() + up);
            if (!level.isEmptyBlock(probe)) return false;
        }
        return true;
    }

    private static double weight(double downwind, double drift) {
        return Math.clamp((30 - drift - downwind) / 8, 0, 1) * (1 + drift / 40);
    }

    /**
     * The game's own rule for particles it calls "always visible", which is how the pack's grains are added:
     * with Particles on Minimal one in ten is treated as Decreased, and Decreased drops one in three.
     */
    private boolean wanted(ParticleStatus amount) {
        if (amount == ParticleStatus.MINIMAL && random.nextInt(10) == 0) amount = ParticleStatus.DECREASED;
        if (amount == ParticleStatus.DECREASED && random.nextInt(3) == 0) amount = ParticleStatus.MINIMAL;
        return amount != ParticleStatus.MINIMAL;
    }

    private double between(double low, double high) {
        return low + random.nextDouble() * (high - low);
    }

    private float tint(float colour, float shade) {
        return Math.clamp(colour * shade * (float) between(0.98, 1.02), 0f, 1f);
    }
}
