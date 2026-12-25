package vf.atmosphere;

import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleLimit;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * A dead bush that rolls with the wind in a thunderstorm: it bounces, hops, climbs over what is in
 * its way, and gives up when it is stuck. Drawn with the game's dead bush texture as two crossed squares, so texture packs change it too. An
 * ordinary particle of the game. It does its own collisions, because the game never moves a particle again once
 * the ground has stopped it.
 */
final class Tumbleweed extends SingleQuadParticle {
    static final ParticleLimit LIMIT = new ParticleLimit(8);
    /** The middle of the bush above the bottom of its box. */
    private static final float MIDDLE = 0.38f;
    private static final List<Tumbleweed> ROLLING = new ArrayList<>();

    private final Layer layer;
    private final float seed, scale;
    private float size, fade = 1;
    private boolean grounded;
    private int climb, stuck;
    private double lastX, lastY, lastZ, sentX, sentY, sentZ;
    private volatile long seen;

    Tumbleweed(ClientLevel level, double x, double y, double z, TextureAtlasSprite sprite) {
        super(level, x, y, z, sprite);
        layer = Layer.bySprite(sprite);
        seed = random.nextFloat();
        scale = 0.68f + 0.16f * random.nextFloat();
        lifetime = 300;
        friction = 1;
        gravity = 0;
        quadSize = 0;
        xd = yd = zd = 0;
        setSize(0.9f, 0.9f);
        setColor(1, 1, 1);
        setAlpha(1);
        seen = level.getGameTime();
        synchronized (ROLLING) {
            ROLLING.add(this);
        }
    }

    /** Is another tumbleweed rolling within four blocks? Also forgets those that are gone. */
    static boolean near(double x, double y, double z, long gameTime) {
        synchronized (ROLLING) {
            ROLLING.removeIf(t -> t.removed || Math.abs(gameTime - t.seen) > 40);
            for (Tumbleweed t : ROLLING) {
                double dx = t.x - x, dy = t.y - y, dz = t.z - z;
                if (dx * dx + dy * dy + dz * dz < 16) return true;
            }
            return false;
        }
    }

    @Override
    public void tick() {
        xo = x;
        yo = y;
        zo = z;
        oRoll = roll;
        seen = level.getGameTime();
        if (age++ >= lifetime) {
            remove();
            return;
        }
        Air air = Atmosphere.air();
        float thunder = air.thunder(), storm = air.storm();
        double drive = Math.clamp(thunder * 1.5, 0, 1);
        double speed = air.speed() + 0.0001, swirl = air.swirl(x, z);
        double ux = air.flowX(swirl) / speed, uz = air.flowZ(swirl) / speed;
        double roll0 = 0.2016 * drive;

        // What happened to last tick's push: how far the bush really moved against how far it was sent.
        double mx = x - lastX, my = y - lastY, mz = z - lastZ;
        boolean started = age > 1;
        boolean blockedX = started && Math.abs(sentX) > 0.01 && Math.abs(mx) < 0.3 * Math.abs(sentX);
        boolean blockedZ = started && Math.abs(sentZ) > 0.01 && Math.abs(mz) < 0.3 * Math.abs(sentZ);
        boolean wall = (blockedX || blockedZ) && grounded;
        boolean landed = started && sentY < 0 && my - sentY > 0.0005;
        boolean ceiling = started && sentY > 0 && my < 0.5 * sentY;
        boolean hop = Math.sin(age * 0.09 + seed * 11) > 0.94 - 0.27 * thunder;
        boolean bounce = landed && !grounded && sentY < -0.045;

        int nextClimb = climb > 0 ? (ceiling ? 0 : climb - 1) : (wall ? 12 : 0);
        boolean nextGrounded = climb > 0 ? (ceiling ? grounded : true) : (landed ? !bounce : (ceiling && grounded));

        double turning = Math.sqrt(sentX * sentX + sentZ * sentZ) * (grounded ? 0.935 : 0.978);
        if (wall) turning = Math.max(turning, roll0 * (blockedX && blockedZ ? 0.34 : 0.22));
        roll -= (float) (0.63 * turning);

        float in = smoother(Math.clamp(age / 20f, 0f, 1f)), out = smoother(Math.clamp((lifetime - age) / 20f, 0f, 1f));
        Vec3 eye = Atmosphere.viewer();
        double ex = x - eye.x, ez = z - eye.z, away = ex * ex + ez * ez;
        float far = (float) Math.clamp((80 - Math.sqrt(away)) / 10, 0, 1);
        float giveUp = Math.clamp(1 - (stuck - 80) / 20f, 0f, 1f);
        size = scale * (0.18f + 0.82f * in * out) * Math.min(in * 4, 1) * far * giveUp * Math.clamp(fade, 0f, 1f);
        quadSize = size / 2;

        double along = roll0 + (0.05 * Math.sin(age * 0.15 + seed * 5) + Mth.lerp(random.nextDouble(), -0.017, 0.017)) * drive;
        double across = 0.02 * Math.sin(age * 0.2 + seed * 2) * drive;
        double up = climb > 0 ? 0 : landed ? (bounce ? Math.clamp(-sentY * 0.35, 0.02, 0.06) : hop ? 0.004 + 0.006 * storm : 0)
            : ceiling ? 0 : sentY;
        up = (hop ? up + 0.0022 + 0.0032 * storm + 0.0014 * Math.sin(age * 0.12 + seed * 5) : up - 0.04392)
            + 0.0014 * Math.sin(age * 0.08 + seed * 3);
        up = Math.clamp(up, -0.09, hop ? 0.038 : 0.016);

        stuck = started && roll0 > 0.02 && mx * mx + mz * mz < 0.0004 ? stuck + 1 : 0;
        climb = nextClimb;
        grounded = nextGrounded;
        fade = thunder > 0.05f ? 1 : fade - 0.05f;
        xd = ux * along - uz * across;
        yd = climb > 0 ? 0.082 : up;
        zd = uz * along + ux * across;

        BlockPos here = BlockPos.containing(x, y + MIDDLE, z);
        if (level.getBrightness(LightLayer.SKY, here) < 12 || stuck > 100 || fade <= 0 || away > 6400
                || !level.getFluidState(here).isEmpty()) {
            remove();
            return;
        }
        lastX = x;
        lastY = y;
        lastZ = z;
        sentX = xd;
        sentY = yd;
        sentZ = zd;
        Vec3 moved = Entity.collideBoundingBox(CollisionContext.positionContext(y), new Vec3(xd, yd, zd),
            getBoundingBox(), level, List.of());
        if (moved.x != 0 || moved.y != 0 || moved.z != 0) {
            setBoundingBox(getBoundingBox().move(moved.x, moved.y, moved.z));
            setLocationFromBoundingbox();
        }
    }

    private static float smoother(float t) {
        return t * t * t * (t * (t * 6 - 15) + 10);
    }

    /**
     * Two crossed squares, each drawn from both sides, turned to the way the bush rolls. Overriding this method
     * also keeps AsyncParticles from drawing the bush with its fast path, which only knows squares facing the camera.
     */
    @Override
    public void extract(QuadParticleRenderState state, Camera camera, float partial) {
        if (quadSize <= 0.001f) return;
        Vec3 eye = camera.position();
        float px = (float) (Mth.lerp(partial, xo, x) - eye.x());
        float py = (float) (Mth.lerp(partial, yo, y) - eye.y()) + MIDDLE;
        float pz = (float) (Mth.lerp(partial, zo, z) - eye.z());
        float heading = (float) (Math.atan2(-sentZ, sentX) + 1.5 * seed);
        float turned = Mth.lerp(partial, oRoll, roll);
        for (int face = 0; face < 4; face++) {
            Quaternionf rotation = new Quaternionf().rotateY(heading).rotateZ(turned)
                .rotateY((float) (Math.PI / 4 + face * Math.PI / 2));
            extractRotatedQuad(state, rotation, px, py, pz, partial);
        }
    }

    @Override
    protected Layer getLayer() {
        return layer;
    }

    @Override
    public Optional<ParticleLimit> getParticleLimit() {
        return Optional.of(LIMIT);
    }
}
