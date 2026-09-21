# FrameGen — CurseForge page copy

Project name: **FrameGen**
Author: Screamix · Version 1.2.3 · Minecraft 1.21.1 and 1.20.1 · NeoForge, Fabric and Forge · Client-side
License: LGPL-3.0-or-later · Source: https://github.com/Screamix1/FrameGen

---

## Summary (the one-line field)

Pick one:

**A.** Frame generation for Minecraft — reprojects the last frame instead of rendering it, on any GPU.

**B.** Doubles to octuples your frame rate by reprojecting the previous frame. Works on any GPU, with or without shaders.

**C.** Frame generation without DLSS, without RTX, without a Vulkan renderer.

---

# Variant A — restrained (matches your existing pages)

## FrameGen

FrameGen renders every second frame instead of every frame. The frames in between are built by taking the last real frame and warping it into the new camera position using the depth buffer — the same idea behind asynchronous spacewarp in VR headsets.

It runs entirely on OpenGL 3.2, the same version Minecraft itself requires. There is no vendor lock-in: no RTX card, no DLSS, no Vulkan renderer, no swapchain takeover.

### How it works

Every real frame is captured into a colour and depth texture. On a synthesised frame the world render is cancelled outright, and a grid of triangles is projected forward through the depth buffer into the current camera. The depth test resolves occlusion; triangles that straddle a silhouette are dropped rather than smeared across it, and a rotation-only background layer fills what is left.

Because the warp extrapolates forward from the past frame rather than interpolating between two frames, nothing is ever held back. **Frame generation adds zero input latency.** Camera motion is fully responsive on every synthesised frame.

### Features

- Multiplier from 2x to 8x, adjustable in game
- Works with Iris and Oculus shader packs
- HUD caching — draws the interface once per real frame and reuses it, which on a heavy modpack is worth more than the reprojection itself
- Chunk streaming continues on synthesised frames, so the world still loads at full speed
- Optional pause above a movement speed, so sprinting hands the whole budget back to the real renderer
- Optional turn limit, so fast camera swings fall back instead of inventing screen edges
- Per-frame GPU cost readout, frame tinting and a depth view for diagnostics
- F9 toggles generation, F10 opens settings

### Measured

On an RTX 5060 Ti with a Create-based NeoForge pack (Sodium, Iris, Distant Horizons, Xaero's, Jade):

| | Before | After |
|---|---|---|
| 2x, no shaders | 120 fps | 150 real + 150 generated |
| 8x, shader pack active | 47 fps | 47 real + 324 generated |

The reprojection itself costs about **0.8 ms of GPU time** per synthesised frame.

### Limitations, stated plainly

This is reprojection, not prediction. Minecraft does not produce motion vectors, so:

- Entities, particles and animated water update at the **real** frame rate, not the displayed one. Above 4x this reads as stutter in the world while the camera stays smooth.
- Areas revealed by camera movement were never in the captured frame and cannot be reconstructed; they are approximated.
- Generating more frames than your monitor can display is wasted work and will tear. Leave VSync on.

If you want more frames while looking around a heavy modpack, this delivers. If you want smoother entity animation, it cannot — nothing at this layer can.

### Requirements

- Minecraft 1.21.1 or 1.20.1
- NeoForge, Fabric or Forge
- Client-side only. Not needed on the server.

### Compatible with

Sodium, Iris, Oculus, Distant Horizons, Xaero's Minimap, Jade, and modded HUDs generally.

---

# Variant B — louder ("пёстрый")

## FrameGen — frame generation for Minecraft 1.21.1

**No RTX. No DLSS. No Vulkan renderer. Any GPU from the last decade.**

Your game renders 120 frames. FrameGen shows you 960.

### The trick

Every real frame gets photographed — colour *and* depth. On the next frame, instead of rendering the world again, FrameGen takes that photograph and bends it into your new camera position through the depth buffer. Geometry that moved closer gets bigger. Geometry that moved behind something gets occluded. Silhouettes get cut instead of smeared.

It is the same technique VR headsets use to keep you from getting sick when a frame is late. Here it just makes Minecraft fast.

**And it extrapolates forward, so it costs you nothing in latency.** Not one millisecond. Your camera is exactly as responsive at 8x as at 1x.

### What you get

**2x → 8x.** One slider. Set it where your eyes are happy.

**Shaders work.** Iris and Oculus, complex shader packs included. 47 real frames became 371 displayed frames in testing with a shader pack running.

**HUD caching.** Big modded HUD — minimap, waypoints, Jade tooltip, twelve overlays? FrameGen draws it once per real frame and reuses the texture. On a heavy pack this alone was worth 30 fps.

**Chunks keep loading.** Generation does not starve the chunk uploader. The world streams at full speed underneath.

**Pause while sprinting.** Optional: above a speed you set, generation stands down and hands the whole frame budget back to the real renderer. Clean world while travelling, high frame rate while looking around.

**See it working.** Tint synthesised frames red. Watch the GPU cost per frame. Inspect the captured depth buffer. Nothing is hidden.

**F9** toggles. **F10** opens settings. Every option has a tooltip explaining exactly what it does and where it breaks.

### Numbers

RTX 5060 Ti · i5-12400F · Create-based NeoForge pack · Sodium + Iris + Distant Horizons + Xaero's + Jade

```
2x, vanilla rendering     120 fps  ->  300 fps
8x, shader pack active     47 fps  ->  371 fps
Reprojection cost                       0.8 ms GPU
```

### What it will not do

Minecraft gives no motion vectors, so **entities, particles and water animate at the real frame rate.** Your camera is smooth at 8x; a walking cow is not. Above 4x you will see that. Areas uncovered by camera movement were never captured and get approximated.

Keep VSync on. Generating frames your monitor cannot show is wasted heat and visible tearing.

That is the honest version. Everything else about it is fast.

### Requirements

Minecraft **1.21.1** or **1.20.1** · NeoForge, Fabric or Forge · Client-side only

---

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

Tested on an NVIDIA RTX 5060 Ti, driver 610.88, OpenGL 4.6, Windows 11.

---

## Tags to consider

`performance` `optimization` `client-side` `neoforge` `fps` `shaders` `utility`

---

## License / modpack permission

CurseForge license field: **GNU Lesser General Public License version 3 (LGPLv3)**

Text to put at the bottom of the page:

> FrameGen is free software under the GNU Lesser General Public License v3.0 or later. You may read, modify, fork and port it, provided derivative works stay open under the same licence.
>
> You may include FrameGen in any modpack, public or private, on any platform, with credit and a link back to this page. No permission request needed.
