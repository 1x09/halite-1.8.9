package dev.halite.mixin;

import dev.halite.render.HaliteRegionRenderer;
import net.minecraft.client.renderer.RenderGlobal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Drops every region buffer when vanilla throws away the renderer set
 * (world change, render distance change, resource reload). This runs on the
 * client thread with a live GL context, which is required to delete VBOs.
 */
@Mixin(RenderGlobal.class)
public class MixinRenderGlobal {

    @Inject(method = "loadRenderers", at = @At("HEAD"))
    private void halite$resetRegionBuffers(CallbackInfo ci) {
        HaliteRegionRenderer.INSTANCE.reset();
    }
}
