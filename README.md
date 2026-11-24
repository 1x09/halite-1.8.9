# Halite — a 1.8.x terrain renderer inspired by Sodium

Halite is an independent re-implementation of a few core Sodium ideas for
Minecraft **1.8.9** on Forge. It does not contain Sodium source code, and it is
not affiliated with or endorsed by CaffeineMC.

Milestone 1 replaces vanilla's per-chunk terrain draw loop with **region-batched
VBOs**: chunk meshes are copied into shared 8x4x8-chunk buffers as they are
uploaded, and each visible region is drawn with one `glMultiDrawArrays` call
instead of one `glDrawArrays` per chunk per layer.

## Requirements

| Item | Version |
| --- | --- |
| Minecraft | 1.8.9 |
| Forge | 11.15.1.2318 (any 1.8.9 build) |
| Java | 8 |
| Gradle | 2.14.1 (ForgeGradle 2.1 does not support newer Gradle) |

1.8 support is deliberate but **not** yet verified: 1.8 shares the
`RenderChunk`/`ChunkRenderDispatcher`/`VboRenderList` pipeline with 1.8.9, and
Forge's 1.8 build is `11.14.4.1577`. Point `minecraft.version` at
`1.8-11.14.4.1577-1.8` and re-run the build. See "Known limitations".

## Build and run

```bash
export JAVA_HOME=/path/to/jdk8
./gradlew setupDecompWorkspace     # once, downloads + decompiles MC 1.8.9
./gradlew runClient                # dev client with the mod loaded
./gradlew build                    # jar in build/libs
```

`build.gradle` loads the coremod in dev with
`-Dfml.coreMods.load=dev.halite.core.HaliteCorePlugin`, and in production with
the `FMLCorePlugin` manifest attribute. Both routes start Mixin and register
`halite.mixins.json`.

## Toggles

All read once at startup:

| Property | Default | Effect |
| --- | --- | --- |
| `-Dhalite.regionBatching` | `true` | Master switch for the region backend |
| `-Dhalite.multiDraw` | `true` | Use `glMultiDrawArrays`; `false` loops `glDrawArrays` |
| `-Dhalite.debug` | `false` | Verbose log lines |

If Mixin cannot start, the mod logs an error and the game runs vanilla.

## What milestone 1 does and does not do

**Does** (solid + cutout layers only):

- Copies finished chunk meshes into a per-region, per-layer VBO.
- Rebases vertex positions to region-local space at upload time.
- Draws a region's visible chunks with one multi-draw, cutting terrain draw calls
  from O(chunks) to O(regions).
- Keeps vanilla's block models, AO, biome colours, lightmap and texture atlas
  untouched, because vanilla still builds every mesh.
- Leaves vanilla's frustum + occlusion-graph culling in charge of which chunks
  are visible. Same visible set, fewer submissions.

**Does not** (yet):

- Touch the TRANSLUCENT layer. It is re-sorted per frame, so it still uses
  per-chunk VBOs and per-chunk draws.
- Change vertex format, chunk build threading, world snapshotting or culling.
- Compact fragmented region buffers (allocation is first-fit; buffers grow 1.5x).
- Work with OptiFine's terrain renderer (both mods replace the same code).

## Verification status

Checked in this workspace with JDK 8u514, Gradle 2.14.1 and ForgeGradle 2.1:

- `gradle clean build` passes; `build/libs/halite-1.8.9-0.1.0.jar` is produced
  with the `FMLCorePlugin` / `MixinConfigs` manifest attributes.
- Sources compile against real MCP-named Minecraft 1.8.9 + Forge (not stubs).
- Mixin's annotation processor generates `halite.refmap.json`, it is packaged in
  the jar, and `reobfJar` rewrote direct MC calls to SRG names.
- All five injection targets were confirmed with `javap` against the 1.8.9 jar,
  including exact descriptors for `uploadChunk` and `renderChunkLayer`.

**Not** verified: runtime behaviour and performance. The build environment has
no GPU or display, so the mod was never launched. FPS expectations in this
README and in the design doc are predictions to measure, not results.

### Note on slow decompilation

`setupDecompWorkspace` runs Fernflower and can take a very long time on a
CPU-throttled machine. ForgeGradle also exposes `deobfMcMCP`, which produces the
same MCP-named classes in minutes by remapping instead of decompiling:

```bash
./gradlew deobfMcMCP   # build/tmp/deobfMcMCP/deobfed.jar
```

That is enough to compile against, but `runClient` still needs the full
decompiled workspace, because the dev runtime is built from it.

## Layout

```
src/main/java/dev/halite/
  Halite.java                    mod entry point
  HaliteConfig.java              system-property switches
  core/HaliteCorePlugin.java     starts Mixin, registers the config
  render/RegionBuffer.java       region VBO + allocator + multi-draw
  render/HaliteRegionRenderer.java  capture + draw bridging
  mixin/MixinChunkRenderDispatcher.java  intercepts chunk mesh upload
  mixin/MixinVboRenderList.java  replaces the per-chunk draw loop
  mixin/MixinChunkRenderContainer.java   accessors (visible list, camera pos)
  mixin/MixinRenderChunk.java    frees slices on move/delete
  mixin/MixinRenderGlobal.java   drops buffers on renderer reload
src/main/resources/
  mcmod.info, halite.mixins.json
```

## License and attribution

Halite's own code is MIT (see `LICENSE`). Sodium itself is Polyform Shield
1.0.0 by JellySquid; see `NOTICE.md` for what that means for this project and
for any future code reuse.
