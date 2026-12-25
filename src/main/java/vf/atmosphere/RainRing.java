package vf.atmosphere;

import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.particles.ParticleLimit;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

import java.util.Optional;

/**
 * A ring where a rain drop lands on water: a one-pixel line on a square of 0.38 blocks lying flat on the surface,
 * growing through eight pre-drawn steps over its life. Weaker close to the camera (never below a quarter), fading
 * in over two ticks and out towards the end. An ordinary particle of the game, drawn from both sides.
 */
final class RainRing extends SingleQuadParticle {
    static final ParticleLimit LIMIT = new ParticleLimit(3000);
    static final int FRAMES = 8;
    private static final Quaternionf UP = new Quaternionf().rotateX((float) -Math.PI / 2);
    private static final Quaternionf DOWN = new Quaternionf().rotateX((float) Math.PI / 2);

    private final TextureAtlasSprite[] frames;
    private final float life;

    RainRing(ClientLevel level, double x, double y, double z, TextureAtlasSprite[] frames, float[] colour) {
        super(level, x, y, z, frames[0]);
        this.frames = frames.clone();
        life = 9 + 5 * random.nextFloat();
        lifetime = Mth.ceil(life);
        hasPhysics = false;
        gravity = 0;
        quadSize = 0.19f;
        xd = yd = zd = 0;
        setColor(colour[0], colour[1], colour[2]);
        setAlpha(0);
    }

    @Override
    public void tick() {
        xo = x;
        yo = y;
        zo = z;
        if (++age >= life) remove();
    }

    /** Flat on the water, seen from above and from below. Also keeps AsyncParticles to its ordinary drawing. */
    @Override
    public void extract(QuadParticleRenderState state, Camera camera, float partial) {
        float now = age + partial;
        if (now >= life) return;
        float done = now / life;
        setSprite(frames[Math.min((int) (done * FRAMES), FRAMES - 1)]);
        Vec3 eye = camera.position();
        float px = (float) (x - eye.x()), py = (float) (y - eye.y()), pz = (float) (z - eye.z());
        float near = Math.clamp((Mth.sqrt(px * px + py * py + pz * pz) - 1.5f) / 6.5f, 0.25f, 1f);
        alpha = Math.clamp(near * Math.min(1f, now / 2f) * (1f - done * done), 0f, 1f);
        extractRotatedQuad(state, UP, px, py, pz, partial);
        extractRotatedQuad(state, DOWN, px, py, pz, partial);
    }

    @Override
    protected Layer getLayer() {
        return Layer.TRANSLUCENT;
    }

    @Override
    public Optional<ParticleLimit> getParticleLimit() {
        return Optional.of(LIMIT);
    }
}
