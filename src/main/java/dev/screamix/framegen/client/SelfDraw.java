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
package dev.screamix.framegen.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import dev.screamix.framegen.FrameGen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.Entity;
import org.joml.Matrix4fStack;

import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Quasar MC: your own avatar is drawn live on every frame instead of being warped.
 *
 * <p>Warping it as part of the picture made it trail you and doubled its outline while moving (at the silhouette the
 * warp drops triangles and the fallback layer showed an old copy). So, while frame generation runs, the main view's
 * entity pass skips your player; on a real frame it is drawn right after the history is captured (so the history
 * never contains you), and on a generated frame right after the warp, from a fresh extract. Either way it is drawn
 * once per shown frame as the main view, so Figura treats it as a normal frame (its own update rate and jiggle
 * physics are unaffected). Not yet: Quasium's shadow shading on your body (it is applied during the world pass).</p>
 */
public final class SelfDraw {
    private SelfDraw() {}

    /** set while the main view submits its entities (LevelRenderer.submitEntities) */
    public static boolean mainPass;

    private static EntityRenderState deferred;
    private static boolean visibleLastReal;
    private static FeatureRenderDispatcher dispatcher;
    private static RenderBuffers buffers;
    private static RenderPassLayout layout;
    private static Object layoutKey;
    private static boolean failed;

    public static boolean active() {
        return !failed && FrameGenRuntime.isEnabled();
    }

    /**
     * EntityRenderDispatcher.submit in the main view: keeps your own player out of the world pass (drawn later).
     * @return true = skip it here
     */
    public static boolean defer(EntityRenderState state, CameraRenderState camera) {
        if (!mainPass || !active() || !(state instanceof AvatarRenderState avatar)) return false;
        // only the main view (portal and mirror views draw their own entity passes with their own cameras)
        if (camera != Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState) return false;
        Entity self = Minecraft.getInstance().getCameraEntity();
        if (self == null || avatar.id != self.getId()) return false;
        deferred = state;
        return true;
    }

    /** Start of every frame (level extract): nothing deferred yet. */
    public static void newFrame() {
        deferred = null;
    }

    /** An entity pass starts (the main view's, or a portal view's: defer() checks the camera). */
    public static void beginMainPass() {
        mainPass = true;
    }

    public static void endMainPass() {
        mainPass = false;
    }

    /** Real frame, right after the history capture: draws the player the world pass skipped. */
    public static void drawDeferred(CameraRenderState camera) {
        EntityRenderState state = deferred;
        deferred = null;
        visibleLastReal = state != null;
        if (state != null) draw(state, camera);
    }

    /** Generated frame, right after the warp: your player, freshly extracted (if it was drawn on the last real frame). */
    public static void drawFresh(CameraRenderState camera) {
        if (!visibleLastReal || !active()) return;
        Minecraft mc = Minecraft.getInstance();
        Entity self = mc.getCameraEntity();
        if (self == null) return;
        EntityRenderState state;
        try {
            state = mc.getEntityRenderDispatcher().extractEntity(self, mc.getDeltaTracker().getGameTimeDeltaPartialTick(false));
        } catch (Throwable t) {
            fail(t);
            return;
        }
        if (state != null) draw(state, camera);
    }

    private static void draw(EntityRenderState state, CameraRenderState camera) {
        if (failed || camera == null || camera.pos == null) return;
        Minecraft mc = Minecraft.getInstance();
        RenderTarget target = mc.gameRenderer.mainRenderTarget();
        if (target.getColorTextureView() == null || target.getDepthTextureView() == null) return;
        Matrix4fStack modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix();
        try {
            if (dispatcher == null) {
                buffers = new RenderBuffers(1);
                dispatcher = new FeatureRenderDispatcher(buffers, mc.getModelManager(), mc.getAtlasManager(), mc.font,
                        mc.gameRenderer.gameRenderState());
            }
            Object key = target.getColorTexture().getFormat() + "/" + target.getDepthTexture().getFormat();
            if (layout == null || !key.equals(layoutKey)) {
                layout = RenderPassLayout.simple("FrameGen own avatar", target.getColorTexture().getFormat(),
                        target.getDepthTexture().getFormat());
                layoutKey = key;
            }
            EntityRenderDispatcher erd = mc.getEntityRenderDispatcher();
            SubmitNodeStorage storage = new SubmitNodeStorage();
            erd.submit(state, camera, state.x - camera.pos.x, state.y - camera.pos.y, state.z - camera.pos.z,
                    new PoseStack(), storage);
            modelView.set(camera.viewRotationMatrix);
            FeatureRenderDispatcher.PreparedFrame frame = dispatcher.prepareFrame(storage);
            try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                    () -> "FrameGen own avatar", layout, target.getColorTextureView(), Optional.empty(),
                    target.getDepthTextureView(), OptionalDouble.empty())) {
                RenderSystem.bindDefaultUniforms(pass);
                FeatureRenderDispatcher.renderAllFeatures(pass, frame);
            } finally {
                frame.close();
            }
        } catch (Throwable t) {
            fail(t);
        } finally {
            modelView.popMatrix();
            // the private dispatcher's vertex buffers are pooled per frame: recycle them (else they leak)
            if (buffers != null) buffers.endFrame();
        }
    }

    private static void fail(Throwable t) {
        if (!failed) FrameGen.LOGGER.error("FrameGen: drawing your own avatar live failed; it is warped with the world again", t);
        failed = true;
        deferred = null;
    }
}
