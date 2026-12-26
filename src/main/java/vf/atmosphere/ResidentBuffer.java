package vf.atmosphere;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import net.minecraft.client.renderer.MappableRingBuffer;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.function.Consumer;

/**
 * Keeps what one tick's packet holds on the graphics card, so that it is written once a tick and only read on the
 * frames in between. The shader reads it as a buffer of texels, each four 32-bit numbers ({@link #FORMAT}), the
 * same kind the game's terrain shader reads its vertices from.
 *
 * <p>It works the way the game's cloud renderer keeps its cloud faces: three buffers in a ring
 * ({@link MappableRingBuffer}). A new packet goes into the next buffer of the ring, so a frame that is still being
 * drawn from the previous one is never written to; the ring waits for the graphics card before it hands a buffer
 * out again. Render thread only.
 */
final class ResidentBuffer {
    /** What a texel is: four unsigned 32-bit numbers. Floats are stored bit for bit. */
    static final GpuFormat FORMAT = GpuFormat.RGBA32_UINT;
    static final int TEXEL_BYTES = 16;

    private final String name;
    private final int texels;
    private MappableRingBuffer ring;
    private Object held;

    ResidentBuffer(String name, int texels) {
        this.name = name;
        this.texels = texels;
    }

    /** Can the graphics card read a buffer of this many texels in a shader? */
    static boolean fits(int texels) {
        return RenderSystem.getDevice().getDeviceInfo().limits().maxTexelBufferElements() >= texels;
    }

    /**
     * The buffer that holds this packet. A packet seen for the first time is written by write, which gets the whole
     * buffer in the machine's byte order; after that the same packet costs nothing.
     */
    GpuBuffer hold(Object packet, Consumer<ByteBuffer> write) {
        if (ring == null) {
            ring = new MappableRingBuffer(() -> name, GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER | GpuBuffer.USAGE_MAP_WRITE,
                texels * TEXEL_BYTES);
        }
        if (packet != held) {
            // No packet counts as held while the next buffer is being written.
            held = null;
            ring.rotate();
            try (var mapped = ring.currentBuffer().map(false, true)) {
                write.accept(mapped.data().order(ByteOrder.nativeOrder()));
            }
            held = packet;
        }
        return ring.currentBuffer();
    }

    /** Gives the buffers back. The next packet makes new ones. */
    void close() {
        held = null;
        if (ring != null) {
            ring.close();
            ring = null;
        }
    }
}
