package dev.halite.mixin;

import java.util.List;
import net.minecraft.client.renderer.ChunkRenderContainer;
import net.minecraft.client.renderer.chunk.RenderChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Vanilla keeps the visible-chunk list and the camera position private in
 * {@code ChunkRenderContainer}. The region renderer needs both: the list to
 * group chunks by region, the camera position to build the modelview
 * translation the same way {@code preRenderChunk} does.
 *
 * <p>Accessors are used instead of shadowing because {@code VboRenderList}
 * inherits these fields from its superclass, and {@code @Shadow} only resolves
 * members declared on the target class.</p>
 */
@Mixin(ChunkRenderContainer.class)
public interface MixinChunkRenderContainer {

    @Accessor("renderChunks")
    List<RenderChunk> halite$getRenderChunks();

    @Accessor("viewEntityX")
    double halite$getViewEntityX();

    @Accessor("viewEntityY")
    double halite$getViewEntityY();

    @Accessor("viewEntityZ")
    double halite$getViewEntityZ();
}
