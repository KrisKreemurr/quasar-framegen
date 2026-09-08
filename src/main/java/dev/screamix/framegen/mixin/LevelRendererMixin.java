/*
 * FrameGen -- frame generation for Minecraft via depth reprojection.
 * Copyright (C) 2026 Screamix
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package dev.screamix.framegen.mixin;

import dev.screamix.framegen.FrameGen;
import dev.screamix.framegen.FrameGenConfig;
import dev.screamix.framegen.client.FrameGenRuntime;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The whole mod hangs off these two injections.
 *
 * On a synthesised frame the vanilla world render is cancelled outright and
 * replaced by a reprojection of the previous frame -- which is where the speedup
 * comes from, since terrain and entity rendering dominate frame cost. Everything
 * drawn *after* renderLevel (the held item, the HUD, open screens) is still
 * rendered by vanilla at native resolution, so the UI never ghosts or smears.
 */
/*
 * Priority 1500 (above the default 1000) is deliberate and matters for shader
 * mods. Mixins are applied in ascending priority order, and for an @At("HEAD")
 * injection the last one applied ends up running first -- so a higher priority
 * means our cancel happens *before* Iris' beginLevelRendering, leaving its
 * pipeline untouched rather than half-started. By the same rule our @At("TAIL")
 * capture runs last, after Iris' endLevelRendering has composited into the main
 * target, so the history holds the shaded image rather than a raw gbuffer.
 */
@Mixin(value = LevelRenderer.class, priority = 1500)
public abstract class LevelRendererMixin {

    /**
     * Uploads finished chunk meshes to the GPU and schedules new rebuilds.
     * Vanilla calls this from inside renderLevel, so cancelling the world render
     * would otherwise stall chunk streaming for that frame.
     */
    @Invoker("compileSections")
    abstract void framegen$compileSections(Camera camera);

    @Inject(method = "renderLevel", at = @At("HEAD"), cancellable = true)
    private void framegen$maybeSynthesise(DeltaTracker deltaTracker,
                                          boolean renderBlockOutline,
                                          Camera camera,
                                          GameRenderer gameRenderer,
                                          LightTexture lightTexture,
                                          Matrix4f modelView,
                                          Matrix4f projection,
                                          CallbackInfo ci) {
        if (!FrameGenRuntime.tryGenerateFrame(camera, modelView, projection)) return;

        // Keep the chunk pipeline running even though the world render is gone.
        // These frames are cheap, so streaming actually ends up *ahead* of where
        // it would be without frame generation -- there are simply more frames.
        if (FrameGenConfig.keepChunkStreaming() && !FrameGenRuntime.isChunkStreamingBroken()) {
            try {
                framegen$compileSections(camera);
            } catch (Throwable t) {
                FrameGenRuntime.markChunkStreamingBroken();
                FrameGen.LOGGER.error("FrameGen: chunk streaming on generated frames failed, disabling it", t);
            }
        }

        ci.cancel();
    }

    @Inject(method = "renderLevel", at = @At("TAIL"))
    private void framegen$captureHistory(DeltaTracker deltaTracker,
                                         boolean renderBlockOutline,
                                         Camera camera,
                                         GameRenderer gameRenderer,
                                         LightTexture lightTexture,
                                         Matrix4f modelView,
                                         Matrix4f projection,
                                         CallbackInfo ci) {
        FrameGenRuntime.captureFrame(camera, modelView, projection);
    }
}
