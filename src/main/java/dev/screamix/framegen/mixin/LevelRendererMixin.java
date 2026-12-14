/*
 * FrameGen -- frame generation for Minecraft via depth reprojection.
 * Copyright (C) 2026 Screamix
 * Vulkan / Minecraft 26.4 port for Quasar MC (2026).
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

import com.mojang.blaze3d.vertex.PoseStack;
import dev.screamix.framegen.client.SelfDraw;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Own avatar drawn live (SelfDraw): only the main view's entity pass leaves your player out. */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {
    @Inject(method = "submitEntities", at = @At("HEAD"))
    private void framegen$mainEntitiesBegin(PoseStack poseStack, LevelRenderState state, SubmitNodeCollector output, CallbackInfo ci) {
        SelfDraw.beginMainPass();
    }

    @Inject(method = "submitEntities", at = @At("RETURN"))
    private void framegen$mainEntitiesEnd(PoseStack poseStack, LevelRenderState state, SubmitNodeCollector output, CallbackInfo ci) {
        SelfDraw.endMainPass();
    }
}
