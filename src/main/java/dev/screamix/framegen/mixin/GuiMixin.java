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

import dev.screamix.framegen.client.FrameGenRuntime;
import dev.screamix.framegen.client.HudCache;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * HUD caching.
 *
 * Gui#render is the outermost point that contains everything: NeoForge fires
 * RenderGuiEvent.Pre/Post and every registered GUI layer from inside it, so
 * minimaps, tooltips and other mod overlays are all captured or skipped along
 * with the vanilla HUD.
 *
 * The camera overlays (vignette, spyglass, pumpkin, freeze) are the exception.
 * They are full-screen effects that blend against the frame itself -- the
 * vignette multiplies it -- which cannot be expressed in a separate layer at
 * all. So they are excluded from the capture and drawn fresh on every frame,
 * directly onto the finished image, exactly where vanilla puts them: under the
 * rest of the HUD.
 */
@Mixin(Gui.class)
public abstract class GuiMixin {

    @Invoker("renderCameraOverlays")
    abstract void framegen$renderCameraOverlays(GuiGraphics guiGraphics, DeltaTracker deltaTracker);

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void framegen$hudCacheBegin(GuiGraphics guiGraphics, DeltaTracker deltaTracker, CallbackInfo ci) {
        if (FrameGenRuntime.isSynthesisedFrame() && HudCache.canReuse()) {
            framegen$drawCameraOverlays(guiGraphics, deltaTracker);
            HudCache.composite();
            ci.cancel();
            return;
        }
        HudCache.beginCapture();
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void framegen$hudCacheEnd(GuiGraphics guiGraphics, DeltaTracker deltaTracker, CallbackInfo ci) {
        if (!HudCache.isCapturing()) return;

        // Gui#render leaves geometry in the shared buffer source; it is normally
        // flushed later, by which point our layer would no longer be attached and
        // the batch would land on the main image instead.
        guiGraphics.flush();
        HudCache.endCapture();

        framegen$drawCameraOverlays(guiGraphics, deltaTracker);
        HudCache.composite();
    }

    private void framegen$drawCameraOverlays(GuiGraphics guiGraphics, DeltaTracker deltaTracker) {
        try {
            framegen$renderCameraOverlays(guiGraphics, deltaTracker);
            guiGraphics.flush();
        } catch (Throwable ignored) {
            // A missing overlay is cosmetic; never let it break the frame.
        }
    }
}
