package vf.atmosphere;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleLimit;
import net.minecraft.util.Mth;

import java.util.Optional;

/**
 * A dust grain that collides with blocks. It is an ordinary particle of the game: the game's particle engine ticks,
 * lights, fogs and draws it, and AsyncParticles treats it like any other particle. The grain only reads the world
 * and the wind of the current tick, and changes nothing but itself. It overrides none of the drawing methods.
 */
abstract class Grain extends SingleQuadParticle {
    /** Half the edge of the square: one pixel of a block texture. */
    static final float SIZE = 0.03125f;
    /** The square is drawn this far above the bottom of its box, so a grain on the ground does not sink into it. */
    private static final float LIFT = 0.035f;

    private final ParticleLimit limit;
    private final int interval;

    Grain(ClientLevel level, double x, double y, double z, double xd, double yd, double zd,
          TextureAtlasSprite sprite, ParticleLimit limit, int interval) {
        super(level, x, y, z, sprite);
        // A speed of exactly 0 along x or z means "stopped by a block" (see blocked), so a grain never starts with one.
        this.xd = xd == 0 ? 0.000001 : xd;
        this.yd = yd;
        this.zd = zd == 0 ? 0.000001 : zd;
        this.limit = limit;
        this.interval = interval;
        this.quadSize = SIZE;
        this.alpha = 0;
        this.gravity = 0;
        this.y += LIFT;
        this.yo = this.y;
    }

    /** The game sets the speed along an axis to exactly 0 when a block stops the grain on that axis. */
    protected final boolean blocked() {
        return xd == 0 || zd == 0;
    }

    /** New speed and opacity. Called every few ticks; may remove the grain. */
    protected abstract void steer(Air air);

    @Override
    public void tick() {
        xo = x;
        yo = y;
        zo = z;
        if (age++ >= lifetime) {
            remove();
            return;
        }
        if (age % interval == 0) {
            steer(Atmosphere.air());
            if (removed) return;
        }
        move(xd, yd, zd);
        xd *= friction;
        yd *= friction;
        zd *= friction;
        // Landed or wedged in: the game does not move a particle again once the ground has stopped it.
        if (x == xo && y == yo && z == zo) remove();
    }

    /**
     * The game puts a particle at the bottom of its box. Drawing it a little higher is done here and not in the
     * drawing methods: AsyncParticles only uses its fast drawing for particles that leave those methods alone.
     */
    @Override
    protected void setLocationFromBoundingbox() {
        super.setLocationFromBoundingbox();
        y += LIFT;
    }

    @Override
    protected Layer getLayer() {
        return Layer.TRANSLUCENT;
    }

    @Override
    public Optional<ParticleLimit> getParticleLimit() {
        return Optional.of(limit);
    }

    /** Hops off the ground in the colour of its block and falls back. */
    static final class OnGround extends Grain {
        static final ParticleLimit LIMIT = new ParticleLimit(1600);

        OnGround(ClientLevel level, double x, double y, double z, double xd, double yd, double zd,
                 TextureAtlasSprite sprite, float red, float green, float blue) {
            super(level, x, y, z, xd, yd, zd, sprite, LIMIT, 2);
            lifetime = 25 + random.nextInt(36);
            friction = 0.98f;
            setColor(red, green, blue);
        }

        @Override
        protected void steer(Air air) {
            if (blocked()) {
                alpha = Math.max(alpha - 0.3f, 0f);
                if (alpha < 0.05f) {
                    remove();
                    return;
                }
            } else {
                float done = (float) age / lifetime;
                alpha = Math.clamp(done / 0.15f, 0f, 1f) * Math.clamp((1f - done) / 0.3f, 0f, 1f) * 0.95f;
                xd = toward(xd, air.windX() * 0.7, 0.25);
                zd = toward(zd, air.windZ() * 0.7, 0.25);
            }
            // Blown under a roof: gone within a few ticks.
            if (!level.canSeeSky(BlockPos.containing(x, y, z)) && random.nextFloat() < 0.125f) {
                remove();
                return;
            }
            yd -= 0.02;
        }
    }

    /** Flies with the wind well above the ground. A wall stops it; it then slides down and fades. */
    static final class InStorm extends Grain {
        static final ParticleLimit LIMIT = new ParticleLimit(1680);
        /** Ticks to fly; once a wall has stopped the grain, minus the age at which that happened, minus 1. */
        private float flight;

        InStorm(ClientLevel level, double x, double y, double z, double xd, double yd, double zd,
                TextureAtlasSprite sprite, float red, float green, float blue, float flight) {
            super(level, x, y, z, xd, yd, zd, sprite, LIMIT, 4);
            this.flight = flight;
            lifetime = 300;
            friction = 1f;
            setSize(0.06f, 0.06f);
            setColor(red, green, blue);
        }

        @Override
        protected void steer(Air air) {
            if (blocked()) {
                boolean sliding = flight < 0;
                int since = sliding ? age + (int) flight + 1 : 0;
                if (sliding) {
                    alpha *= Math.clamp((24 - since) / 8f, 0f, 1f);
                    if (alpha <= 0f || since >= 24) {
                        remove();
                        return;
                    }
                } else {
                    flight = -age - 1;
                }
                xd = Math.abs(xd) < 0.002 ? 0 : xd * 0.41;
                zd = Math.abs(zd) < 0.002 ? 0 : zd * 0.41;
                yd = -Math.min(0.3, 0.01 * since + 0.03);
                return;
            }
            float end = Math.max(flight, 55f);
            if (age > 1 && (age > end || xd * xd + zd * zd < 0.0001)) {
                remove();
                return;
            }
            alpha = Math.clamp(age / 8f, 0f, 1f) * Math.clamp((end - age) / 15f, 0f, 1f) * 0.9f;
            double swirl = air.swirl(x, z);
            xd = toward(xd, air.flowX(swirl) * 0.85, 0.76);
            zd = toward(zd, air.flowZ(swirl) * 0.85, 0.76);
            yd = yd * 0.656 + Mth.lerp(random.nextDouble(), -0.0069, 0.0052);
        }
    }

    /** Moves a speed part of the way to a target. Never returns exactly 0, which would read as "blocked". */
    private static double toward(double speed, double target, double share) {
        double result = speed + (target - speed) * share;
        return result == 0 ? 0.000001 : result;
    }
}
