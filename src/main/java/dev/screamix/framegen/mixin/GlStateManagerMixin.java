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

import com.mojang.blaze3d.platform.GlStateManager;
import dev.screamix.framegen.client.HudCache;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Forces sane alpha accumulation while the HUD is being captured into a layer.
 *
 * Minecraft's GUI uses a zoo of blend modes, and most of them say nothing useful
 * about the alpha channel because when you draw straight onto an opaque frame
 * alpha simply does not matter. It matters enormously when the same draws land
 * on a transparent layer that has to be composited later: elements drawn with,
 * say, an additive or multiplicative blend end up with zero alpha and vanish.
 *
 * Overriding only the alpha factors leaves the colour maths exactly as Minecraft
 * intended while making coverage come out right.
 */
@Mixin(GlStateManager.class)
public class GlStateManagerMixin {

    @ModifyVariable(method = "_blendFuncSeparate", at = @At("HEAD"), argsOnly = true, index = 2)
    private static int framegen$forceSrcAlpha(int value) {
        return HudCache.isCapturing() ? GL11.GL_ONE : value;
    }

    @ModifyVariable(method = "_blendFuncSeparate", at = @At("HEAD"), argsOnly = true, index = 3)
    private static int framegen$forceDstAlpha(int value) {
        return HudCache.isCapturing() ? GL11.GL_ONE_MINUS_SRC_ALPHA : value;
    }

    /**
     * Keeps the alpha channel writable for the duration of the capture.
     *
     * Vanilla and rendering mods alike switch alpha writes off for passes where
     * they cannot matter -- drawing onto an opaque frame, alpha is dead weight.
     * Anything drawn while it is off lands in the layer with alpha zero, which
     * composites as an invisible or ghost-transparent HUD.
     */
    @ModifyVariable(method = "_colorMask", at = @At("HEAD"), argsOnly = true, index = 3)
    private static boolean framegen$forceAlphaWrite(boolean alpha) {
        return HudCache.isCapturing() || alpha;
    }

    @Inject(method = "_blendFunc", at = @At("HEAD"), cancellable = true)
    private static void framegen$splitBlendFunc(int srcFactor, int dstFactor, CallbackInfo ci) {
        if (!HudCache.isCapturing()) return;
        // _blendFunc would apply the colour factors to alpha as well; route it
        // through the separate form so the override above can do its job.
        GlStateManager._blendFuncSeparate(srcFactor, dstFactor, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        ci.cancel();
    }
}
