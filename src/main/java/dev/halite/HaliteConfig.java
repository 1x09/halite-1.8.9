package dev.halite;

/**
 * Deliberately tiny: system-property toggles instead of a config screen.
 *
 * <p>Every switch is read once at class-load time, so changing one requires a
 * game restart. That is on purpose for the first milestone: toggling the
 * backend while chunks are already uploaded would leave the world with meshes
 * in region buffers that nobody draws. Put the properties in the JVM args, e.g.
 * {@code -Dhalite.multiDraw=false}.</p>
 */
public final class HaliteConfig {

    private static final boolean REGION_BATCHING =
            !"false".equalsIgnoreCase(System.getProperty("halite.regionBatching", "true"));

    private static final boolean MULTI_DRAW =
            !"false".equalsIgnoreCase(System.getProperty("halite.multiDraw", "true"));

    private static final boolean DEBUG =
            !"false".equalsIgnoreCase(System.getProperty("halite.debug", "false"));

    private HaliteConfig() {
    }

    /** Master switch for the region-batched VBO backend (solid + cutout). */
    public static boolean regionBatchingEnabled() {
        return REGION_BATCHING;
    }

    /** Use glMultiDrawArrays when the driver exposes it; otherwise loop glDrawArrays. */
    public static boolean multiDrawEnabled() {
        return MULTI_DRAW;
    }

    public static boolean debugEnabled() {
        return DEBUG;
    }
}
