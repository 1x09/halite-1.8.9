package dev.halite.render;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GLContext;

/**
 * One GPU buffer holding the geometry of a whole region for a single render
 * layer, plus the allocator that hands out slices of it.
 *
 * <p>This is the 1.8.9 stand-in for Sodium's {@code GlBufferArena} +
 * {@code SectionRenderDataStorage}. Vanilla gives every chunk its own
 * {@code VertexBuffer} and issues one {@code glDrawArrays} per chunk per layer;
 * here thousands of chunk meshes live in a few region buffers, and a frame's
 * worth of chunks in one region becomes a single
 * {@code glMultiDrawArrays} call.</p>
 *
 * <p>Design choices that differ from Sodium, and why:</p>
 * <ul>
 *   <li><b>No persistent mapped buffers.</b> {@code ARB_buffer_storage} is GL
 *       4.4; 1.8.9 runs in a 2.1-era context. Uploads are
 *       {@code glBufferSubData} from a CPU mirror.</li>
 *   <li><b>A CPU mirror is kept.</b> Resizing a buffer needs either
 *       {@code glCopyBufferSubData} (GL 3.1) or the data again. Keeping the
 *       bytes is the portable option and costs one extra copy of the region's
 *       vertex data in RAM.</li>
 *   <li><b>First-fit, no compaction.</b> Chunk rebuilds free their slice and
 *       allocate a new one, which fragments the buffer over time. A later
 *       milestone should add Sodium-style compaction; for now the growth path
 *       (1.5x) bounds the waste and the allocator is deliberately simple.</li>
 * </ul>
 */
final class RegionBuffer {

    private static final Logger LOG = LogManager.getLogger("halite");

    /** Vanilla's terrain format: POSITION_3F + COLOR_4UB + TEX_2F + TEX_2S = 28 bytes. */
    static final int VERTEX_STRIDE = DefaultVertexFormats.BLOCK.getNextOffset();

    private static final int POSITION_OFFSET = DefaultVertexFormats.BLOCK.getOffset(0);
    private static final int COLOR_OFFSET = DefaultVertexFormats.BLOCK.getOffset(1);
    private static final int TEXTURE_OFFSET = DefaultVertexFormats.BLOCK.getOffset(2);
    private static final int LIGHTMAP_OFFSET = DefaultVertexFormats.BLOCK.getOffset(3);

    /**
     * Allocation granularity. It must be a multiple of the vertex stride:
     * glMultiDrawArrays takes <em>vertex</em> indices, and a slice's start is
     * computed as offsetBytes / VERTEX_STRIDE.
     */
    private static final int ALLOC_UNIT = VERTEX_STRIDE * 16;

    private static final int INITIAL_CAPACITY = 128 * 1024;

    private static Boolean multiDrawSupported;

    final int originX;
    final int originY;
    final int originZ;

    private int glBufferId = -1;
    private ByteBuffer mirror;
    private int capacity;
    private int allocatedEnd;

    private final List<Segment> freeSegments = new ArrayList<Segment>();

    private int[] batchFirst = new int[256];
    private int[] batchCount = new int[256];
    private int batchSize;
    private IntBuffer multiDrawFirst;
    private IntBuffer multiDrawCount;

    RegionBuffer(int originX, int originY, int originZ) {
        this.originX = originX;
        this.originY = originY;
        this.originZ = originZ;
    }

    // ---------------------------------------------------------------- allocation

    Slot allocate(int bytes) {
        int size = roundUp(bytes, ALLOC_UNIT);

        for (int i = 0; i < this.freeSegments.size(); i++) {
            Segment segment = this.freeSegments.get(i);

            if (segment.size >= size) {
                int offset = segment.offset;

                if (segment.size == size) {
                    this.freeSegments.remove(i);
                } else {
                    segment.offset += size;
                    segment.size -= size;
                }

                ensureCapacity(offset + size);
                return new Slot(this, offset, size);
            }
        }

        int offset = this.allocatedEnd;
        ensureCapacity(offset + size);
        this.allocatedEnd = offset + size;
        return new Slot(this, offset, size);
    }

    void free(Slot slot) {
        if (slot.owner != this) {
            throw new IllegalArgumentException("slot belongs to another region buffer");
        }

        this.freeSegments.add(new Segment(slot.offsetBytes, slot.sizeBytes));
    }

    // ---------------------------------------------------------------- upload

    /**
     * Copies a chunk mesh into this region's buffer, rebasing every vertex
     * position to region-local space.
     *
     * <p>Vanilla's chunk vertex data is chunk-local (RenderChunk builds with a
     * translation of {@code -chunkOrigin}), which is why vanilla can draw it
     * after a per-chunk matrix translate. For a shared buffer all meshes have to
     * live in one coordinate space, so each position gets
     * {@code chunkOrigin - regionOrigin} added here, once, at upload time - off
     * the render hot path.</p>
     */
    void writeChunk(Slot slot, ByteBuffer source, int vertexCount, float dx, float dy, float dz) {
        ByteBuffer dst = this.mirror;
        int base = slot.offsetBytes;

        for (int v = 0; v < vertexCount; v++) {
            int sourceBase = v * VERTEX_STRIDE;
            int destBase = base + sourceBase;

            for (int b = 0; b < VERTEX_STRIDE; b++) {
                dst.put(destBase + b, source.get(sourceBase + b));
            }

            dst.putFloat(destBase + POSITION_OFFSET, source.getFloat(sourceBase + POSITION_OFFSET) + dx);
            dst.putFloat(destBase + POSITION_OFFSET + 4, source.getFloat(sourceBase + POSITION_OFFSET + 4) + dy);
            dst.putFloat(destBase + POSITION_OFFSET + 8, source.getFloat(sourceBase + POSITION_OFFSET + 8) + dz);
        }

        upload(base, vertexCount * VERTEX_STRIDE);
    }

    private void ensureCapacity(int minimum) {
        if (minimum <= this.capacity) {
            return;
        }

        int newCapacity = this.capacity == 0 ? INITIAL_CAPACITY : this.capacity;

        while (newCapacity < minimum) {
            newCapacity += newCapacity >> 1;
        }

        ByteBuffer newMirror = BufferUtils.createByteBuffer(newCapacity);

        if (this.mirror != null) {
            this.mirror.position(0);
            this.mirror.limit(this.capacity);
            newMirror.put(this.mirror);
        }

        newMirror.clear();
        this.mirror = newMirror;

        int oldBuffer = this.glBufferId;
        this.glBufferId = OpenGlHelper.glGenBuffers();
        OpenGlHelper.glBindBuffer(OpenGlHelper.GL_ARRAY_BUFFER, this.glBufferId);
        OpenGlHelper.glBufferData(OpenGlHelper.GL_ARRAY_BUFFER, newMirror, GL15.GL_DYNAMIC_DRAW);
        OpenGlHelper.glBindBuffer(OpenGlHelper.GL_ARRAY_BUFFER, 0);

        if (oldBuffer >= 0) {
            OpenGlHelper.glDeleteBuffers(oldBuffer);
        }

        this.capacity = newCapacity;
    }

    private void upload(int offset, int length) {
        ByteBuffer view = this.mirror.duplicate();
        view.position(offset);
        view.limit(offset + length);

        OpenGlHelper.glBindBuffer(OpenGlHelper.GL_ARRAY_BUFFER, this.glBufferId);
        GL15.glBufferSubData(GL15.GL_ARRAY_BUFFER, offset, view);
        OpenGlHelper.glBindBuffer(OpenGlHelper.GL_ARRAY_BUFFER, 0);
    }

    // ---------------------------------------------------------------- batching

    void clearBatch() {
        this.batchSize = 0;
    }

    int batchSize() {
        return this.batchSize;
    }

    void addBatch(Slot slot) {
        if (this.batchSize == this.batchFirst.length) {
            int[] first = new int[this.batchSize * 2];
            int[] count = new int[this.batchSize * 2];
            System.arraycopy(this.batchFirst, 0, first, 0, this.batchSize);
            System.arraycopy(this.batchCount, 0, count, 0, this.batchSize);
            this.batchFirst = first;
            this.batchCount = count;
        }

        this.batchFirst[this.batchSize] = slot.offsetBytes / VERTEX_STRIDE;
        this.batchCount[this.batchSize] = slot.vertexCount;
        this.batchSize++;
    }

    /**
     * Draws every batched chunk with the client states vanilla's
     * {@code VboRenderList} sets up. The format is untouched (28-byte BLOCK),
     * so fixed-function vertex arrays work exactly as they do upstream.
     */
    void draw() {
        if (this.glBufferId < 0 || this.batchSize == 0) {
            return;
        }

        OpenGlHelper.glBindBuffer(OpenGlHelper.GL_ARRAY_BUFFER, this.glBufferId);

        GL11.glVertexPointer(3, GL11.GL_FLOAT, VERTEX_STRIDE, (long) POSITION_OFFSET);
        GL11.glColorPointer(4, GL11.GL_UNSIGNED_BYTE, VERTEX_STRIDE, (long) COLOR_OFFSET);
        GL11.glTexCoordPointer(2, GL11.GL_FLOAT, VERTEX_STRIDE, (long) TEXTURE_OFFSET);
        OpenGlHelper.setClientActiveTexture(OpenGlHelper.lightmapTexUnit);
        GL11.glTexCoordPointer(2, GL11.GL_SHORT, VERTEX_STRIDE, (long) LIGHTMAP_OFFSET);
        OpenGlHelper.setClientActiveTexture(OpenGlHelper.defaultTexUnit);

        if (supportsMultiDraw()) {
            IntBuffer first = this.multiDrawFirst;
            IntBuffer count = this.multiDrawCount;

            if (first == null || first.capacity() < this.batchSize) {
                first = BufferUtils.createIntBuffer(this.batchFirst.length);
                count = BufferUtils.createIntBuffer(this.batchFirst.length);
                this.multiDrawFirst = first;
                this.multiDrawCount = count;
            }

            first.clear();
            count.clear();
            first.put(this.batchFirst, 0, this.batchSize);
            count.put(this.batchCount, 0, this.batchSize);
            first.flip();
            count.flip();

            GL14.glMultiDrawArrays(GL11.GL_QUADS, first, count);
        } else {
            for (int i = 0; i < this.batchSize; i++) {
                GL11.glDrawArrays(GL11.GL_QUADS, this.batchFirst[i], this.batchCount[i]);
            }
        }
    }

    private static boolean supportsMultiDraw() {
        if (multiDrawSupported == null) {
            boolean supported = false;

            if (dev.halite.HaliteConfig.multiDrawEnabled()) {
                try {
                    supported = GLContext.getCapabilities().OpenGL14;
                } catch (Throwable t) {
                    // No current context (or a driver that lies): fall back.
                    supported = false;
                }
            }

            if (!supported) {
                LOG.info("Halite: glMultiDrawArrays unavailable, falling back to per-chunk draws");
            }

            multiDrawSupported = Boolean.valueOf(supported);
        }

        return multiDrawSupported.booleanValue();
    }

    void delete() {
        if (this.glBufferId >= 0) {
            OpenGlHelper.glDeleteBuffers(this.glBufferId);
            this.glBufferId = -1;
        }

        this.mirror = null;
        this.capacity = 0;
        this.allocatedEnd = 0;
        this.freeSegments.clear();
        this.batchSize = 0;
    }

    private static int roundUp(int value, int unit) {
        return (value + unit - 1) / unit * unit;
    }

    // ---------------------------------------------------------------- types

    static final class Slot {
        final RegionBuffer owner;
        final int offsetBytes;
        final int sizeBytes;
        int vertexCount;

        Slot(RegionBuffer owner, int offsetBytes, int sizeBytes) {
            this.owner = owner;
            this.offsetBytes = offsetBytes;
            this.sizeBytes = sizeBytes;
        }
    }

    private static final class Segment {
        int offset;
        int size;

        Segment(int offset, int size) {
            this.offset = offset;
            this.size = size;
        }
    }
}
