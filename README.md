# FrameGen

**Frame generation for Minecraft 1.21.1**

Version **1.2.3**

No RTX. No DLSS. No Vulkan renderer. Any GPU from the last decade.

Your game renders 120 frames. FrameGen shows you 960 (maybe).

## The trick

Every real frame gets photographed — colour *and* depth. On the next frame, instead of rendering the world again, FrameGen takes that photograph and bends it into your new camera position through the depth buffer. Geometry that moved closer gets bigger. Geometry that moved behind something gets occluded. Silhouettes get cut instead of smeared.

It is the same technique VR headsets use to keep you from getting sick when a frame is late. Here it just makes Minecraft fast.

And it extrapolates forward, so it costs you nothing in latency. Not one millisecond. Your camera is exactly as responsive at 8x as at 1x.

## What you get

**2x → 8x.** One slider. Set it where your eyes are happy.

**Shaders work.** Iris and Oculus, complex shader packs included. 47 real frames became 371 displayed frames in testing with a shader pack running.

**HUD caching.** Big modded HUD — minimap, waypoints, Jade tooltip, twelve overlays? FrameGen draws it once per real frame and reuses the texture. On a heavy pack this alone was worth 30 fps.

**Pause while sprinting.** Optional: above a speed you set, generation stands down and hands the whole frame budget back to the real renderer. Clean world while travelling, high frame rate while looking around.

**F9** toggles. **F10** opens settings. Every option has a tooltip explaining exactly what it does and where it breaks.

## What it will not do

Minecraft gives no motion vectors, so entities, particles and water animate at the real frame rate. Your camera is smooth at 8x; a walking cow is not. Above 4x you will see that. Areas uncovered by camera movement were never captured and get approximated.

## Requirements

- Minecraft 1.21.1
- NeoForge 21.1.0+
- Client-side only

## Supported GPUs

FrameGen uses OpenGL 3.2 core — exactly what Minecraft 1.21.1 already requires — plus framebuffer objects, a floating-point depth texture and instanced drawing, all part of the same generation. There is no vendor path and no fallback path, because none is needed.

**If Minecraft 1.21.1 runs on your GPU, FrameGen runs on your GPU.**

| Vendor | Supported |
|---|---|
| NVIDIA | GeForce 400 series (Fermi, 2010) and newer — GTX 400/500/600/700/900/10, GTX 16, RTX 20/30/40/50 |
| AMD | Radeon HD 5000 (TeraScale 2, 2009) and newer — HD 5000/6000/7000, R5/R7/R9, RX 400/500/Vega/5000/6000/7000/9000 |
| Intel | HD Graphics 2500/4000 (Ivy Bridge, 2012) and newer — HD/UHD Graphics, Iris/Iris Xe, Arc A- and B-series |
| Apple | M1 and newer, via the OpenGL 4.1 compatibility layer |

For contrast: DLSS Frame Generation requires an RTX 40-series card or newer. AMD Fluid Motion Frames requires RX 6000 or newer and driver-level injection. FrameGen requires a graphics card that can run the game.

## Installation

Drop the jar into `mods/`. Nothing else. The mod is client-side and is not required on the server.

## Building from source

```
./gradlew build
```

Requires JDK 21. The jar lands in `build/libs/`.

To run a development client:

```
./gradlew runClient
```

## Settings

Open with **F10**, or from Video Settings → **FrameGen...**

| Setting | What it does |
|---|---|
| Generation | Master switch, same as F9 |
| Multiplier | Frames shown per real frame. Snaps to 2x, 3x, 4x, 6x or 8x |
| Warp grid | Reprojection grid spacing in pixels. Lower is sharper at depth edges and costs more |
| Silhouette | How steep a depth jump counts as an edge. Lower means fewer smears, more holes |
| Sharpness | Puts back the edges that resampling softens |
| Hand lock | Treats anything closer than this as camera-locked, for the held item |
| Max turn | Falls back to a real frame when the camera turns further than this |
| Pause above speed | Hands the budget back to the real renderer while travelling |
| Cache HUD | Draw the interface once per real frame and reuse it. The biggest fps gain in the mod |
| Chunk streaming | Keep uploading chunk meshes on synthesised frames |
| Shaders | What to do while a shader pack is active |
| Counter | Corner readout: multiplier, real and generated frames, GPU cost of the warp |
| Tint frames | Tints synthesised frames red, so you can see the mod working |
| Depth view | Shows the captured depth buffer, for diagnosing parallax problems |
| Diagnostics | Records a few frames of GPU state into the log, then stops. Send `latest.log` with a bug report |

## Compatibility

Tested alongside Sodium, Iris, Oculus, Distant Horizons, Xaero's Minimap and Jade.

Mods that draw into the world through `RenderLevelStageEvent` do not run on synthesised frames and may flicker at high multipliers. If you find one, open an issue.

## License

FrameGen is free software under the **GNU Lesser General Public License v3.0 or later**. The full text is in [`COPYING`](COPYING) (GPLv3) and [`COPYING.LESSER`](COPYING.LESSER) (the LGPLv3 additional permissions).

You may read, modify, fork and port it, provided derivative works stay open under the same licence.

You may include FrameGen in any modpack, public or private, on any platform, with credit and a link back to this repository. No permission request needed.
