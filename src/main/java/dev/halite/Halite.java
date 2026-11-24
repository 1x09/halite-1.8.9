package dev.halite;

import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Mod entry point.
 *
 * <p>Halite does its work in mixins, so there is very little to do here: the
 * class exists so Forge has a mod container, and so the log tells the user
 * whether the region renderer actually came up. If Mixin failed to apply, the
 * game still starts and behaves like vanilla - the backend flags report that
 * in the log instead of crashing.</p>
 */
@Mod(modid = Halite.MODID, name = Halite.NAME, version = Halite.VERSION)
public final class Halite {

    public static final String MODID = "halite";
    public static final String NAME = "Halite";
    public static final String VERSION = "0.1.0";

    private static final Logger LOG = LogManager.getLogger(MODID);

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        LOG.info("Halite {} loaded (region batching={}, multi-draw={})",
                VERSION,
                HaliteConfig.regionBatchingEnabled() ? "on" : "off",
                HaliteConfig.multiDrawEnabled() ? "on" : "off");
    }
}
