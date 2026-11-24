# Notice and attribution

## What this project is

Halite is an independent, clean-room re-implementation of a small number of
rendering techniques popularised by **Sodium**
(<https://github.com/CaffeineMC/sodium>), written from scratch against the
Minecraft 1.8.9 rendering pipeline.

- It contains **no Sodium source code**, no Sodium assets, and no Sodium
  binaries.
- It is **not** an official CaffeineMC project, is not endorsed by CaffeineMC,
  and must not be presented as "Sodium for 1.8.9". The mod is named Halite for
  that reason.
- The techniques themselves (region batching, buffer arenas, compact vertex
  formats, graph-based culling) are general graphics engineering; the specific
  code here was written for 1.8.9's fixed-function GL 2.1 pipeline, which Sodium
  does not target at all.

## Sodium's license

Sodium is licensed under the **PolyForm Shield License 1.0.0**
(<https://polyformproject.org/licenses/shield/1.0.0>), copyright JellySquid.
It is source-available, not open source. Key obligations if you copy or modify
Sodium code, or build a "new work" from it:

1. **Notices.** Anyone who receives the software from you must also receive the
   license text (or its URL) and any `Required Notice:` lines shipped with it.
2. **Noncompete.** You may not use it to provide a product that competes with
   Sodium or another CaffeineMC product. The license explicitly says products
   compete even on different technical platforms, even when free, and that
   marketing something as a practical substitute definitely competes.
3. **No sublicensing.** You cannot relicense Sodium-derived code, and you cannot
   transfer these rights. In practice: a Sodium-derived port cannot be published
   under MIT/GPL/LGPL, it can only be distributed under PolyForm Shield terms.
4. **Patent license and defense clause**, plus the 32-day cure period for
   violations. Read the full text before reusing anything.

Because of (2) and (3), this project deliberately reimplements rather than
forks. If you later want to port actual Sodium files (for example its BSP
translucency sorter), you must:

- keep Sodium's license and `Required Notice:` lines with the distribution,
- publish under PolyForm Shield-compatible terms (not MIT),
- and get a legal read on whether a 1.8.9 build counts as a competing product.
  It probably does not compete *for 1.8.9 players* (Sodium has no 1.8.x build),
  but the license's "different technical platforms" wording is broad enough that
  this should not be assumed.

If you want to reuse code from a **fork** instead, check that fork's license:
older Sodium-derived projects (Vintagium, Radium 1.16, Relictium) are
LGPL-3.0 because they forked before the 2024 license change; that does not grant
rights to current Sodium code.

## Halite's license

Halite's original code is MIT. That covers only the files in this directory.
