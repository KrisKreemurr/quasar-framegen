# Quasar MC changes to FrameGen

Fork of [Screamix1/FrameGen](https://github.com/Screamix1/FrameGen) (1.3, Minecraft 1.21.1, OpenGL), ported to
**Minecraft 26.4 / NeoForge on Mojang's Vulkan backend** for the Quasar MC pack. Licence unchanged:
LGPL-3.0-or-later (see `COPYING`, `COPYING.LESSER`). All credit for the technique and the original code to Screamix.

Branch `quasar/26.4`.

## What changed
- **Rendering rewritten for Vulkan.** The OpenGL passes (framebuffers, `GlProgram`, raw GL calls) are now Mojang render
  pipelines: history = a copy of the main colour + a shader pass that keeps the depth as R32; the rotation-only
  background layer and the parallax grid warp draw into the main target (grid from a static vertex buffer instead of
  `gl_VertexID` / instancing). Shaders are files under `assets/framegen/shaders` (GLSL 330 compiled by Minecraft),
  adapted to 26.4's reverse-Z depth with a [0, 1] clip range; linear depth now comes from the un-projected position.
- **Hooks moved to 26.4's split frame** (`GameRendererMixin`): the level *extract* is skipped on a synthesised frame
  (no culling or entity extraction), the level *render* is replaced by the warp, and the history is captured at the
  start of `render3dHud` (world drawn, hand not yet). The hand, screen effects, post effects and the HUD still run.
- **Removed for now:** HUD caching (26.4's GUI is extract + render; to be redone), the settings screen (F10) and its
  neon widgets, the Iris/shader-pack integration (no Iris in this pack), OpenGL diagnostics, the GL state mixin.
  Settings are in `config/framegen-client.toml`; **F9** toggles. F3 shows a FrameGen line.
- Build: ModDevGradle 2.0.150, Java 25, NeoForge 26.4. CI compiles the shaders with glslc.

## Planned (Quasar MC)
- Adaptive mode (a warped frame only when a real one would be late) and covering hitches with a native present thread.
- Object motion vectors (mobs, avatars, particles move smoothly in generated frames).
- HUD caching on 26.4's GUI renderer.
