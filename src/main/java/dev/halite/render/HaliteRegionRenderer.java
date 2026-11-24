package dev.halite.render;

import dev.halite.HaliteConfig;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.chunk.RenderChunk;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumWorldBlockLayer;
import org.lwjgl.opengl.GL11;

/**
 * The bridge between vanilla's chunk pipeline and the region buffers.
 *
 * <p>Two entry points, both called from mixins:</p>
 * <ol>
 *   <li>{@link #handleUpload} replaces vanilla's per-chunk VBO upload. Vanilla
 *       has just finished building a chunk's vertices on a worker thread and
 *       queued them for the main thread; here the bytes are copied into the
 *       region buffer instead of a per-chunk {@code VertexBuffer}.</li>
 *   <li>{@link #renderLayer} replaces vanilla's per-chunk draw loop. The
 *       visible chunk list vanilla already computed (frustum + occlusion graph)
 *       is grouped by region, and each region becomes one multi-draw call.</li>
 * </ol>
 *
 * <p>Only SOLID and CUTOUT go through this path. TRANSLUCENT is left entirely
 * to vanilla: its geometry is re-sorted per frame, and moving it into static
 * region slices would either break blending order or force a re-upload every
 * frame. That is milestone 3.</p>
 */
public final class HaliteRegionRenderer {

    public static final HaliteRegionRenderer INSTANCE = new HaliteRegionRenderer();

    private static final int LAYER_COUNT = EnumWorldBlockLayer.values().length;

    /** 8 x 4 x 8 chunks per region, matching Sodium's default region shape. */
    private static final int REGION_CHUNKS_X = 8;
    private static final int REGION_CHUNKS_Y = 4;
    private static final int REGION_CHUNKS_Z = 8;

    private final Map<Long, ChunkEntry> chunks = new HashMap<Long, ChunkEntry>();
    private final Map<Long, RegionEntry> regions = new HashMap<Long, RegionEntry>();
    private final List<RegionBuffer> pendingBatchClear = new ArrayList<RegionBuffer>();

    /** Updated every frame; read by the debug logger and useful in a profiler. */
    public long lastFrameDrawCalls;
    public long lastFrameChunks;

    private long lastDebugLogAt;

    private HaliteRegionRenderer() {
    }

    // ---------------------------------------------------------------- upload path

    /**
     * @return true when this upload was consumed and vanilla must not touch the
     *         chunk's own VertexBuffer
     */
    public boolean handleUpload(EnumWorldBlockLayer layer, RenderChunk chunk, WorldRenderer builder) {
        if (!HaliteConfig.regionBatchingEnabled() || !OpenGlHelper.useVbo()) {
            return false;
        }

        // Translucent stays on the vanilla path (see class comment).
        if (layer == EnumWorldBlockLayer.TRANSLUCENT) {
            return false;
        }

        if (builder.getDrawMode() != GL11.GL_QUADS) {
            return false;
        }

        BlockPos position = chunk.getPosition();
        int chunkX = position.getX() >> 4;
        int chunkY = position.getY() >> 4;
        int chunkZ = position.getZ() >> 4;

        ChunkEntry entry = this.chunks.get(Long.valueOf(key(chunkX, chunkY, chunkZ)));

        if (entry == null) {
            entry = new ChunkEntry(chunkX, chunkY, chunkZ);
            this.chunks.put(Long.valueOf(key(chunkX, chunkY, chunkZ)), entry);
        }

        int layerIndex = layer.ordinal();
        RegionBuffer.Slot previous = entry.slots[layerIndex];

        if (previous != null) {
            previous.owner.free(previous);
            entry.slots[layerIndex] = null;
        }

        int vertexCount = builder.getVertexCount();

        if (vertexCount == 0) {
            // Layer was started but produced nothing: there is no slot, which
            // is exactly what the draw loop wants.
            return true;
        }

        int stride = DefaultVertexFormats.BLOCK.getNextOffset();
        ByteBuffer source = builder.getByteBuffer();

        if (source == null || source.limit() < vertexCount * stride) {
            return false;
        }

        int regionChunkX = chunkX >> 3;
        int regionChunkY = chunkY >> 2;
        int regionChunkZ = chunkZ >> 3;
        RegionEntry region = getRegion(regionChunkX, regionChunkY, regionChunkZ);
        RegionBuffer buffer = region.buffer(layerIndex);
        RegionBuffer.Slot slot = buffer.allocate(vertexCount * stride);
        slot.vertexCount = vertexCount;

        float dx = (float) (chunkX * 16 - region.originX);
        float dy = (float) (chunkY * 16 - region.originY);
        float dz = (float) (chunkZ * 16 - region.originZ);
        buffer.writeChunk(slot, source, vertexCount, dx, dy, dz);

        entry.slots[layerIndex] = slot;
        return true;
    }

    // ---------------------------------------------------------------- draw path

    /**
     * @param visibleChunks vanilla's per-layer render list (already culled)
     * @return true when the layer was drawn here, false to let vanilla draw it
     */
    public boolean renderLayer(List<RenderChunk> visibleChunks, EnumWorldBlockLayer layer,
                               double viewX, double viewY, double viewZ) {
        if (!HaliteConfig.regionBatchingEnabled() || !OpenGlHelper.useVbo()) {
            return false;
        }

        if (layer == EnumWorldBlockLayer.TRANSLUCENT) {
            return false;
        }

        // Batches from the previous pass/layer are still queued in the buffers
        // they were recorded in; reset them before recording this layer.
        for (int i = 0; i < this.pendingBatchClear.size(); i++) {
            this.pendingBatchClear.get(i).clearBatch();
        }

        this.pendingBatchClear.clear();

        int layerIndex = layer.ordinal();

        for (int i = 0; i < visibleChunks.size(); i++) {
            RenderChunk chunk = visibleChunks.get(i);
            ChunkEntry entry = this.chunks.get(Long.valueOf(keyOf(chunk)));

            if (entry == null) {
                continue;
            }

            RegionBuffer.Slot slot = entry.slots[layerIndex];

            if (slot == null || slot.vertexCount == 0) {
                continue;
            }

            RegionBuffer buffer = slot.owner;

            if (buffer.batchSize() == 0) {
                this.pendingBatchClear.add(buffer);
            }

            buffer.addBatch(slot);
        }

        long drawCalls = 0L;
        long chunkDraws = 0L;

        for (int i = 0; i < this.pendingBatchClear.size(); i++) {
            RegionBuffer buffer = this.pendingBatchClear.get(i);

            if (buffer.batchSize() == 0) {
                continue;
            }

            GlStateManager.pushMatrix();
            // Vanilla translates per chunk by (chunkPos - viewPos). Positions in
            // the region buffer are relative to the region origin, so one
            // translate for the whole region replaces N chunk translates.
            GlStateManager.translate(
                    (float) (buffer.originX - viewX),
                    (float) (buffer.originY - viewY),
                    (float) (buffer.originZ - viewZ));
            buffer.draw();
            GlStateManager.popMatrix();

            drawCalls++;
            chunkDraws += buffer.batchSize();
        }

        OpenGlHelper.glBindBuffer(OpenGlHelper.GL_ARRAY_BUFFER, 0);
        GlStateManager.resetColor();

        this.lastFrameDrawCalls = drawCalls;
        this.lastFrameChunks = chunkDraws;

        if (HaliteConfig.debugEnabled() && layer == EnumWorldBlockLayer.SOLID) {
            long now = System.currentTimeMillis();

            if (now - this.lastDebugLogAt >= 1000L) {
                this.lastDebugLogAt = now;
                org.apache.logging.log4j.LogManager.getLogger("halite").info(
                        "Halite: {} chunk meshes in {} region draw calls (solid layer)",
                        Long.valueOf(chunkDraws), Long.valueOf(drawCalls));
            }
        }

        return true;
    }

    // ---------------------------------------------------------------- lifecycle

    /** Called when a RenderChunk is deleted or moved: release its slices. */
    public void freeChunk(RenderChunk chunk) {
        ChunkEntry entry = this.chunks.remove(Long.valueOf(keyOf(chunk)));

        if (entry == null) {
            return;
        }

        for (int i = 0; i < entry.slots.length; i++) {
            RegionBuffer.Slot slot = entry.slots[i];

            if (slot != null) {
                slot.owner.free(slot);
                entry.slots[i] = null;
            }
        }
    }

    /** Called on world change / render distance change; needs a live GL context. */
    public void reset() {
        for (RegionEntry region : this.regions.values()) {
            for (int i = 0; i < region.buffers.length; i++) {
                if (region.buffers[i] != null) {
                    region.buffers[i].delete();
                }
            }
        }

        this.regions.clear();
        this.chunks.clear();
        this.pendingBatchClear.clear();
    }

    private RegionEntry getRegion(int regionChunkX, int regionChunkY, int regionChunkZ) {
        long key = key(regionChunkX, regionChunkY, regionChunkZ);
        RegionEntry region = this.regions.get(Long.valueOf(key));

        if (region == null) {
            region = new RegionEntry(
                    regionChunkX * REGION_CHUNKS_X * 16,
                    regionChunkY * REGION_CHUNKS_Y * 16,
                    regionChunkZ * REGION_CHUNKS_Z * 16);
            this.regions.put(Long.valueOf(key), region);
        }

        return region;
    }

    private static long keyOf(RenderChunk chunk) {
        BlockPos position = chunk.getPosition();
        return key(position.getX() >> 4, position.getY() >> 4, position.getZ() >> 4);
    }

    private static long key(int x, int y, int z) {
        return ((long) (x & 0x1FFFFF) << 42) | ((long) (y & 0x1FFFFF) << 21) | (long) (z & 0x1FFFFF);
    }

    // ---------------------------------------------------------------- types

    private static final class ChunkEntry {
        final RegionBuffer.Slot[] slots = new RegionBuffer.Slot[LAYER_COUNT];

        ChunkEntry(int chunkX, int chunkY, int chunkZ) {
            // Coordinates live in the map key; the object itself only owns slices.
        }
    }

    private static final class RegionEntry {
        final int originX;
        final int originY;
        final int originZ;
        final RegionBuffer[] buffers = new RegionBuffer[LAYER_COUNT];

        RegionEntry(int originX, int originY, int originZ) {
            this.originX = originX;
            this.originY = originY;
            this.originZ = originZ;
        }

        RegionBuffer buffer(int layer) {
            RegionBuffer buffer = this.buffers[layer];

            if (buffer == null) {
                buffer = new RegionBuffer(this.originX, this.originY, this.originZ);
                this.buffers[layer] = buffer;
            }

            return buffer;
        }
    }
}
