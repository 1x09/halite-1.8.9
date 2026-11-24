package dev.halite.mixin;

import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import dev.halite.render.HaliteRegionRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.chunk.ChunkRenderDispatcher;
import net.minecraft.client.renderer.chunk.CompiledChunk;
import net.minecraft.client.renderer.chunk.RenderChunk;
import net.minecraft.util.EnumWorldBlockLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Takes over the GPU upload of chunk meshes.
 *
 * <p>1.8.9 builds chunk meshes on two worker threads and then hands the vertex
 * buffer to {@code ChunkRenderDispatcher.uploadChunk}, which runs on the client
 * thread. That is the one place where the finished bytes are available together
 * with the chunk and layer identity - the natural seam for redirecting geometry
 * into region buffers.</p>
 *
 * <p>The method is also re-entered from the worker thread (it re-queues itself
 * as a future), so the hook only intercepts the client-thread invocation and
 * lets vanilla do the hop.</p>
 */
@Mixin(ChunkRenderDispatcher.class)
public class MixinChunkRenderDispatcher {

    @Inject(method = "uploadChunk", at = @At("HEAD"), cancellable = true)
    private void halite$uploadToRegion(EnumWorldBlockLayer layer, WorldRenderer builder, RenderChunk chunk,
                                       CompiledChunk compiledChunk,
                                       CallbackInfoReturnable<ListenableFuture<Object>> cir) {
        if (!Minecraft.getMinecraft().isCallingFromMinecraftThread()) {
            return;
        }

        if (!HaliteRegionRenderer.INSTANCE.handleUpload(layer, chunk, builder)) {
            return;
        }

        // Match the tail of vanilla's version so the shared WorldRenderer is
        // left in the state the next chunk build expects.
        builder.setTranslation(0.0D, 0.0D, 0.0D);
        builder.reset();
        cir.setReturnValue(Futures.<Object>immediateFuture(null));
    }
}
