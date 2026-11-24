package dev.halite.mixin;

import dev.halite.render.HaliteRegionRenderer;
import java.util.List;
import net.minecraft.client.renderer.VboRenderList;
import net.minecraft.client.renderer.chunk.RenderChunk;
import net.minecraft.util.EnumWorldBlockLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Replaces vanilla's terrain draw loop:
 *
 * <pre>
 * for (RenderChunk chunk : renderChunks) {
 *     pushMatrix(); translate(chunkPos - viewPos); chunk.multModelviewMatrix();
 *     chunk.getVertexBufferByLayer(layer).bindBuffer();
 *     setupArrayPointers();
 *     glDrawArrays(GL_QUADS, 0, count);
 *     popMatrix();
 * }
 * </pre>
 *
 * <p>with one bind + one multi-draw per region. Nothing about culling changes:
 * {@code renderChunks} is exactly the list {@code RenderGlobal} filled from its
 * visibility graph and frustum walk, so the set of drawn chunks is identical.</p>
 *
 * <p>The hook runs at HEAD and cancels only when the region renderer actually
 * took the layer. For TRANSLUCENT (and when the backend is off) vanilla runs
 * unchanged.</p>
 */
@Mixin(VboRenderList.class)
public class MixinVboRenderList {

    @Inject(method = "renderChunkLayer", at = @At("HEAD"), cancellable = true)
    private void halite$renderRegionBatches(EnumWorldBlockLayer layer, CallbackInfo ci) {
        MixinChunkRenderContainer access = (MixinChunkRenderContainer) (Object) this;
        List<RenderChunk> visible = access.halite$getRenderChunks();

        if (!HaliteRegionRenderer.INSTANCE.renderLayer(visible, layer,
                access.halite$getViewEntityX(),
                access.halite$getViewEntityY(),
                access.halite$getViewEntityZ())) {
            return;
        }

        visible.clear();
        ci.cancel();
    }
}
