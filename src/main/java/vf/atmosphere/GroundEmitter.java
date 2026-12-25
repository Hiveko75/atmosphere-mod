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
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.phys.Vec3;

/**
 * Lifts grains off the ground. Each tick it looks at random blocks around the player, as often and as far as the
 * game does for its own block effects (667 blocks within 16 and 667 within 32 blocks), and lets sand, red sand,
 * terracotta, coarse dirt and savanna grass under open sky give off grains. Client thread only.
 */
final class GroundEmitter {
    private static final Identifier SPRITE = Identifier.parse("vf_atmosphere:dust");
    private static final int TRIES = 667;

    private final RandomSource random = RandomSource.create();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
    private boolean near;
    private boolean warned;
    private int untilLook;

    void reset() {
        near = false;
        untilLook = 0;
    }

    void tick(Minecraft client, ClientLevel level, Air air, Settings settings) {
        if (settings.stormGrains <= 0 && settings.groundGrains <= 0) return;
        int px = client.player.getBlockX(), py = client.player.getBlockY(), pz = client.player.getBlockZ();
        if (--untilLook <= 0) {
            untilLook = 20;
            near = dustBiomeNear(level, px, py, pz);
        }
        if (!near) return;
        TextureAtlas atlas = client.getAtlasManager().getAtlasOrThrow(AtlasIds.PARTICLES);
        TextureAtlasSprite sprite = atlas.getSprite(SPRITE);
        if (sprite == atlas.missingSprite()) {
            if (!warned) Atmosphere.LOG.warn("Particle texture {} is missing: no grains off the ground", SPRITE);
            warned = true;
            return;
        }
        Vec3 eye = client.gameRenderer.mainCamera().position();
        ParticleStatus amount = client.options.particles().get();
        double x = client.player.getX(), z = client.player.getZ();
        for (int i = 0; i < TRIES; i++) {
            look(client, level, air, settings, sprite, eye, amount, x, z, px, py, pz, 16);
            look(client, level, air, settings, sprite, eye, amount, x, z, px, py, pz, 32);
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

    private void look(Minecraft client, ClientLevel level, Air air, Settings settings, TextureAtlasSprite sprite,
                      Vec3 eye, ParticleStatus amount, double playerX, double playerZ, int px, int py, int pz, int reach) {
        pos.set(px + random.nextInt(reach) - random.nextInt(reach),
            py + random.nextInt(reach) - random.nextInt(reach),
            pz + random.nextInt(reach) - random.nextInt(reach));
        Dust.Source source = Dust.source(level.getBlockState(pos).getBlock());
        if (source == null) return;
        Holder<Biome> biome = level.getBiome(pos);
        if (!Dust.gives(source, biome)) return;

        double cx = pos.getX() + 0.5, cy = pos.getY() + 0.5, cz = pos.getZ() + 0.5;
        // Fewer grains start far downwind of the player: they would only fly away from them.
        double speed = air.speed() + 0.0001;
        double downwind = ((cx - playerX) * air.windX() + (cz - playerZ) * air.windZ()) / speed;
        float storm = air.storm(), thunder = air.thunder();

        double chance = source.ground() * storm * settings.groundGrains * weight(downwind, 30 * speed);
        if (chance > 0 && random.nextDouble() < chance && open(level)) {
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
        if (chance > 0 && random.nextDouble() < chance && open(level)) {
            double x = cx + between(-0.5, 0.5), y = cy + between(1.5, 13), z = cz + between(-0.5, 0.5);
            probe.set(Mth.floor(x), Mth.floor(y), Mth.floor(z));
            if (!wanted(amount) || eye.distanceToSqr(x, y, z) > 1024 || !level.canSeeSky(probe)) return;
            double swirl = air.swirl(cx, cz);
            float shade = air.shade(x, y, z);
            float[] colour = Dust.inTheAir(level.getBiome(probe));
            client.particleEngine.add(new Grain.InStorm(level, x, y, z,
                air.flowX(swirl) * between(0.75, 1), between(-0.004, 0.004), air.flowZ(swirl) * between(0.75, 1), sprite,
                tint(colour[0], shade), tint(colour[1], shade), tint(colour[2], shade),
                (float) between(55, 100) * air.calm()));
        }
    }

    private static double weight(double downwind, double drift) {
        return Math.clamp((30 - drift - downwind) / 8, 0, 1) * (1 + drift / 40);
    }

    /** Open sky above the block and free air from three to eight blocks up. */
    private boolean open(ClientLevel level) {
        probe.set(pos.getX(), pos.getY() + 1, pos.getZ());
        if (!level.canSeeSky(probe)) return false;
        for (int up = 3; up <= 8; up++) {
            probe.setY(pos.getY() + up);
            if (!level.isEmptyBlock(probe)) return false;
        }
        return true;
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
