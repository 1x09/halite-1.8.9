package dev.halite.mixin;

import dev.halite.render.HaliteRegionRenderer;
import net.minecraft.client.renderer.chunk.RenderChunk;
import net.minecraft.util.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Keeps region allocations in sync with chunk lifetime.
 *
 * <p>{@code RenderChunk} instances are recycled: when the render distance
 * changes or the player moves far enough, vanilla calls {@code setPosition} to
 * move a chunk object to a new coordinate, and {@code deleteGlResources} when it
 * drops the frustum. Both must release the chunk's region slices, otherwise the
 * old slice leaks and the chunk would draw stale geometry at its new position.</p>
 */
@Mixin(RenderChunk.class)
public class MixinRenderChunk {

    @Inject(method = "setPosition", at = @At("HEAD"))
    private void halite$freeBeforeMove(BlockPos position, CallbackInfo ci) {
        HaliteRegionRenderer.INSTANCE.freeChunk((RenderChunk) (Object) this);
    }

    @Inject(method = "deleteGlResources", at = @At("HEAD"))
    private void halite$freeOnDelete(CallbackInfo ci) {
        HaliteRegionRenderer.INSTANCE.freeChunk((RenderChunk) (Object) this);
    }
}
