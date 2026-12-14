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

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import dev.screamix.framegen.client.FrameGenRuntime;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.GameRenderState;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.state.OptionsRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Where FrameGen sits in Minecraft 26.4's frame (the original hooked LevelRenderer#renderLevel, which no longer
 * exists in that form):
 * <ul>
 * <li><b>extract</b>: the camera is extracted, then the level. On a synthesised frame the level extract (culling,
 * entities, block entities, particles) is skipped: nothing of it would be drawn.</li>
 * <li><b>renderLevel</b>: the level projection (bobbing included) is recorded; on a synthesised frame the level render
 * itself is replaced by the warp of the last real frame. The hand, screen effects, post effects and HUD still run.</li>
 * <li><b>render3dHud</b> (world drawn, hand not yet): on a real frame, the colour and depth are kept as history.</li>
 * </ul>
 * Priority 1500 so the level render is replaced before other mods' wrappers of the same call run.
 */
@Mixin(value = GameRenderer.class, priority = 1500)
public abstract class GameRendererMixin {
    @Shadow @Final private GameRenderState gameRenderState;

    @Unique private final Matrix4f framegen$levelProjection = new Matrix4f();

    @WrapOperation(method = "extract", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;extract(Lnet/minecraft/client/DeltaTracker;Lnet/minecraft/client/Camera;F)V"))
    private void framegen$skipLevelExtract(LevelExtractor extractor, DeltaTracker deltaTracker, Camera camera, float partialTick,
                                          Operation<Void> original) {
        if (FrameGenRuntime.decide(this.gameRenderState.levelRenderState.cameraRenderState)) return;
        original.call(extractor, deltaTracker, camera, partialTick);
    }

    @ModifyArg(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ProjectionMatrixBuffer;getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;"))
    private Matrix4f framegen$levelProjection(Matrix4f projection) {
        this.framegen$levelProjection.set(projection);
        return projection;
    }

    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;render(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;ZLnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;Z)V"))
    private void framegen$replaceLevelRender(LevelRenderer levelRenderer, GraphicsResourceAllocator resources, boolean outline,
                                            CameraRenderState camera, GpuBufferSlice fog, boolean consistentDepth,
                                            Operation<Void> original) {
        if (FrameGenRuntime.isSynthesisedFrame()) {
            FrameGenRuntime.generate(camera, this.framegen$levelProjection);
            return;
        }
        original.call(levelRenderer, resources, outline, camera, fog, consistentDepth);
    }

    @Inject(method = "render3dHud", at = @At("HEAD"))
    private void framegen$capture(CameraRenderState camera, PlayerRenderState player, OptionsRenderState options,
                                  boolean consistentDepth, CallbackInfo ci) {
        FrameGenRuntime.captureFrame(camera, this.framegen$levelProjection);
    }
}
