package dev.halite.core;

import java.util.Map;
import net.minecraftforge.fml.relauncher.IFMLLoadingPlugin;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.Mixins;

/**
 * Coremod entry point whose only job is to bring Mixin up on Forge 1.8.9.
 *
 * <p>1.8.9 has no Mixin service of its own, so the runtime has to be started
 * before any vanilla class loads. FML constructs coremods at that point.
 * {@code MixinBootstrap.init()} registers the LaunchWrapper service and
 * {@code Mixins.addConfiguration} queues our config; the actual class
 * transformation happens later, when Minecraft loads the target classes.</p>
 *
 * <p>In a ForgeGradle dev run this class is loaded through
 * {@code -Dfml.coreMods.load}; in a jar it is loaded through the
 * {@code FMLCorePlugin} manifest attribute set in build.gradle.</p>
 */
@IFMLLoadingPlugin.Name("Halite Core")
@IFMLLoadingPlugin.MCVersion("1.8.9")
@IFMLLoadingPlugin.TransformerExclusions({"dev.halite."})
public final class HaliteCorePlugin implements IFMLLoadingPlugin {

    private static final Logger LOG = LogManager.getLogger("halite");

    public HaliteCorePlugin() {
        try {
            MixinBootstrap.init();
            Mixins.addConfiguration("halite.mixins.json");
            LOG.info("Halite: Mixin bootstrap complete");
        } catch (Throwable t) {
            // A broken Mixin install must not brick the game: the mod is a
            // client-side optimisation, so fail open and play vanilla.
            LOG.error("Halite: could not start Mixin - the mod will be inactive", t);
        }
    }

    @Override
    public String[] getASMTransformerClass() {
        return new String[0];
    }

    @Override
    public String getModContainerClass() {
        return null;
    }

    @Override
    public String getSetupClass() {
        return null;
    }

    @Override
    public void injectData(Map<String, Object> data) {
    }

    @Override
    public String getAccessTransformerClass() {
        return null;
    }
}
