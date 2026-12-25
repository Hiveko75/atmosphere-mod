package vf.atmosphere;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleLimit;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.List;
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
    /** What the game takes off the sideways speed of a particle on the ground, each tick. */
    private static final float GROUND_DRAG = 0.7f;
    /** Above this speed (100 blocks per tick, squared) the game does not look for blocks in a particle's way. */
    private static final double NO_COLLISION_SPEED_SQUARED = 10000;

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

    /**
     * One tick in the order of the resource pack's grains: the game's own step first (move, friction, the drag of
     * the ground), then the rules every few ticks, then "gone once it has come to rest".
     */
    @Override
    public void tick() {
        xo = x;
        yo = y;
        zo = z;
        if (age++ >= lifetime) {
            remove();
            return;
        }
        move(xd, yd, zd);
        xd *= friction;
        yd *= friction;
        zd *= friction;
        if (onGround) {
            xd *= GROUND_DRAG;
            zd *= GROUND_DRAG;
        }
        if (age % interval == 0) {
            steer(Atmosphere.air());
            if (removed) return;
        }
        if (x == xo && y == yo && z == zo) remove();
    }

    /**
     * The game's own move for a particle, without its rule that a particle never moves again once the ground has
     * stopped its fall. A grain that has landed keeps going along the ground with the wind, as the pack's grains do;
     * a wall still sets its speed on that axis to exactly 0.
     */
    @Override
    public void move(double xa, double ya, double za) {
        double wantedX = xa, wantedY = ya, wantedZ = za;
        if (hasPhysics && (xa != 0 || ya != 0 || za != 0) && xa * xa + ya * ya + za * za < NO_COLLISION_SPEED_SQUARED) {
            Vec3 free = collide(new Vec3(xa, ya, za));
            xa = free.x;
            ya = free.y;
            za = free.z;
        }
        if (xa != 0 || ya != 0 || za != 0) {
            setBoundingBox(getBoundingBox().move(xa, ya, za));
            setLocationFromBoundingbox();
        }
        onGround = wantedY != ya && wantedY < 0;
        if (wantedX != xa) xd = 0;
        if (wantedZ != za) zd = 0;
    }

    /** How far the grain gets of the way it wants to go, with the blocks around it. */
    Vec3 collide(Vec3 wanted) {
        return Entity.collideBoundingBox(CollisionContext.positionContext(y), wanted, getBoundingBox(), level, List.of());
    }

    /** True when nothing is between the grain and the sky. */
    boolean seesSky() {
        return level.canSeeSky(BlockPos.containing(x, y, z));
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

    /** Hops off the ground in the colour of its block, falls back and drifts on along the ground until it fades. */
    static class OnGround extends Grain {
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
            if (!seesSky() && random.nextFloat() < 0.125f) {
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
