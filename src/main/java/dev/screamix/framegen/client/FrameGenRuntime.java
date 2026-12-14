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
import dev.screamix.framegen.FrameGenConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.Locale;

/**
 * Decides, once per frame, whether the world gets rendered for real or synthesised from the previous frame, and owns
 * the history matrices.
 *
 * <p>The whole design is extrapolation, never interpolation: a synthesised frame is built from the <i>past</i> frame
 * warped into the <i>current</i> camera. Nothing is ever held back, so this adds no input latency. Camera motion is
 * fully responsive on synthesised frames; world animation (entities, particles, water) runs at the real frame rate.</p>
 *
 * <p>Minecraft 26.4 splits a frame into extract (game state into render states) and render. A synthesised frame skips
 * both halves of the level: {@link #decide} at the level extract (no culling, no entity extraction) and the level
 * render itself, replaced by {@link #generate}. The HUD, the hand and post effects still run.</p>
 */
public final class FrameGenRuntime {

    private static final FrameGenRenderer RENDERER = new FrameGenRenderer();

    private static final Matrix4f prevViewProjection = new Matrix4f();
    private static final Matrix4f prevInvViewProjection = new Matrix4f();
    private static final Matrix4f scratchViewProjection = new Matrix4f();
    private static final Matrix4f scratchInvViewProjection = new Matrix4f();
    private static final float[] matrixA = new float[16];
    private static final float[] matrixB = new float[16];

    private static boolean runtimeEnabled = true;
    private static boolean historyValid = false;
    private static boolean currentFrameGenerated = false;
    private static int consecutiveGenerated = 0;

    private static double prevCamX, prevCamY, prevCamZ;
    private static long prevCaptureNanos;
    private static float prevYaw, prevPitch;
    private static Object historyLevel;
    // your own player at the captured frame: its box relative to the camera then, and its position
    private static final float[] selfBox = new float[6];
    private static boolean selfValid;
    private static double prevSelfX, prevSelfY, prevSelfZ;

    private static long statWindowStart;
    private static int realFramesInWindow, generatedFramesInWindow;
    private static int realFps, generatedFps;
    private static double warpMsSum;
    private static double warpMsShown = -1;

    private FrameGenRuntime() {}

    // ------------------------------------------------------------------- hooks

    /**
     * Level extract (GameRenderer.extract, the camera already extracted for this frame): decides whether this frame
     * is synthesised. @return true = skip the level extract and the level render.
     */
    public static boolean decide(CameraRenderState camera) {
        currentFrameGenerated = false;
        SelfDraw.newFrame();
        tickStats();
        if (!isEnabled()) {
            historyValid = false;
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (!historyValid || camera == null || !camera.initialized || camera.pos == null) return false;
        if (historyLevel != mc.level) {
            historyValid = false;
            return false;
        }
        if (FrameGenConfig.pauseWithScreen() && mc.gui.screen() != null) return false;
        if (consecutiveGenerated >= FrameGenConfig.generatedPerReal()) return false;

        RenderTarget target = mc.gameRenderer.mainRenderTarget();
        if (target.width != RENDERER.getWidth() || target.height != RENDERER.getHeight()) {
            historyValid = false; // resolution changed: the history no longer matches the screen
            return false;
        }

        Vec3 camPos = camera.pos;
        double dx = prevCamX - camPos.x, dy = prevCamY - camPos.y, dz = prevCamZ - camPos.z;
        double jump = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (jump > FrameGenConfig.maxCameraJump()) {
            historyValid = false; // teleport, dimension change, spectator snap: nothing sane to warp
            return false;
        }
        // optionally hand frames back to the real renderer while travelling fast
        double pauseSpeed = FrameGenConfig.pauseAboveSpeed();
        if (pauseSpeed > 0.0D && prevCaptureNanos != 0L) {
            double seconds = (System.nanoTime() - prevCaptureNanos) / 1_000_000_000.0D;
            if (seconds > 1.0E-6D && jump / seconds > pauseSpeed) return false;
        }
        // rotation opens a strip of screen the captured frame never contained: bound how much of it we invent
        double maxTurn = FrameGenConfig.maxCameraTurn();
        if (maxTurn > 0.0D) {
            float yawDelta = Math.abs(Mth.wrapDegrees(camera.yRot - prevYaw));
            float pitchDelta = Math.abs(camera.xRot - prevPitch);
            if (Math.max(yawDelta, pitchDelta) > maxTurn) return false;
        }

        currentFrameGenerated = true;
        return true;
    }

    /**
     * GameRenderer.renderLevel on a synthesised frame, in place of the level render: warps the last real frame into
     * the current camera. @param projection the level projection as renderLevel builds it (bobbing included)
     */
    public static void generate(CameraRenderState camera, Matrix4f projection) {
        Minecraft mc = Minecraft.getInstance();
        RenderTarget target = mc.gameRenderer.mainRenderTarget();
        if (!RENDERER.ensureReady(target)) return;
        Vec3 camPos = camera.pos;
        float dx = (float) (prevCamX - camPos.x), dy = (float) (prevCamY - camPos.y), dz = (float) (prevCamZ - camPos.z);
        scratchViewProjection.set(projection).mul(camera.viewRotationMatrix);
        scratchInvViewProjection.set(scratchViewProjection).invert();
        float mx = 0f, my = 0f, mz = 0f;
        net.minecraft.world.entity.Entity self = mc.getCameraEntity();
        boolean selfOk = selfValid && self != null;
        if (selfOk) {
            Vec3 now = self.getPosition(mc.getDeltaTracker().getGameTimeDeltaPartialTick(false));
            mx = (float) (now.x - prevSelfX);
            my = (float) (now.y - prevSelfY);
            mz = (float) (now.z - prevSelfZ);
        }
        boolean still = dx == 0f && dy == 0f && dz == 0f && mx == 0f && my == 0f && mz == 0f
                && sameTransform(prevViewProjection, scratchViewProjection);
        RENDERER.warp(target, prevViewProjection, prevInvViewProjection, scratchViewProjection, scratchInvViewProjection,
                dx, dy, dz, FrameGenConfig.gridStep(), (float) FrameGenConfig.edgeThreshold(),
                (float) FrameGenConfig.sharpness(), still, FrameGenConfig.debugTint(), FrameGenConfig.debugDepth(),
                selfOk && !SelfDraw.active() ? selfBox : null, mx, my, mz);
        warpMsSum += RENDERER.getLastWarpMillis();
        SelfDraw.drawFresh(camera);
        consecutiveGenerated++;
        generatedFramesInWindow++;
    }

    /** GameRenderer.render3dHud HEAD on a real frame: world drawn, hand not yet. */
    public static void captureFrame(CameraRenderState camera, Matrix4f projection) {
        if (currentFrameGenerated) return; // the hand of a synthesised frame
        try {
            captureInner(camera, projection);
        } finally {
            // your own player, kept out of the world pass: drawn now, after the history (which must not contain it)
            SelfDraw.drawDeferred(camera);
        }
    }

    private static void captureInner(CameraRenderState camera, Matrix4f projection) {
        realFramesInWindow++;
        if (!isEnabled()) {
            historyValid = false;
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        RenderTarget target = mc.gameRenderer.mainRenderTarget();
        if (!RENDERER.ensureReady(target)) {
            historyValid = false;
            return;
        }
        RENDERER.capture(target);
        prevViewProjection.set(projection).mul(camera.viewRotationMatrix);
        prevInvViewProjection.set(prevViewProjection).invert();
        prevCamX = camera.pos.x;
        prevCamY = camera.pos.y;
        prevCamZ = camera.pos.z;
        prevCaptureNanos = System.nanoTime();
        prevYaw = camera.yRot;
        prevPitch = camera.xRot;
        historyLevel = mc.level;
        historyValid = true;
        consecutiveGenerated = 0;
        // Your own avatar (third person, or a first-person body) moves with you, not with the world: remember its box
        // so the warp moves its pixels along (else it slides back on every generated frame and jitters). Padded for
        // hair, wings and other avatar parts; not below the feet, so the ground under you stays world.
        net.minecraft.world.entity.Entity self = mc.getCameraEntity();
        selfValid = false;
        if (self != null) {
            Vec3 p = self.getPosition(mc.getDeltaTracker().getGameTimeDeltaPartialTick(false));
            double w = self.getBbWidth() * 0.5 + 0.6, h = self.getBbHeight() + 0.5;
            selfBox[0] = (float) (p.x - w - prevCamX);
            selfBox[1] = (float) (p.y + 0.02 - prevCamY);
            selfBox[2] = (float) (p.z - w - prevCamZ);
            selfBox[3] = (float) (p.x + w - prevCamX);
            selfBox[4] = (float) (p.y + h - prevCamY);
            selfBox[5] = (float) (p.z + w - prevCamZ);
            prevSelfX = p.x;
            prevSelfY = p.y;
            prevSelfZ = p.z;
            selfValid = true;
        }
    }

    /** True when the two view-projections are identical to within float noise. */
    private static boolean sameTransform(Matrix4f a, Matrix4f b) {
        a.get(matrixA);
        b.get(matrixB);
        for (int i = 0; i < 16; i++) {
            if (Math.abs(matrixA[i] - matrixB[i]) > 1.0E-6f) return false;
        }
        return true;
    }

    // ------------------------------------------------------------------- state

    public static boolean isEnabled() {
        return runtimeEnabled && FrameGenConfig.enabled();
    }

    public static void toggle() {
        runtimeEnabled = !runtimeEnabled;
        historyValid = false;
    }

    public static boolean isRuntimeEnabled() {
        return runtimeEnabled;
    }

    public static void invalidate() {
        historyValid = false;
        consecutiveGenerated = 0;
        historyLevel = null;
        prevCaptureNanos = 0L;
    }

    /** True while the frame currently being drawn was synthesised, not rendered. */
    public static boolean isSynthesisedFrame() {
        return currentFrameGenerated && isEnabled();
    }

    private static void tickStats() {
        long now = System.currentTimeMillis();
        if (statWindowStart == 0) {
            statWindowStart = now;
            return;
        }
        if (now - statWindowStart >= 1000L) {
            realFps = realFramesInWindow;
            generatedFps = generatedFramesInWindow;
            warpMsShown = generatedFramesInWindow > 0 ? warpMsSum / generatedFramesInWindow : -1;
            realFramesInWindow = 0;
            generatedFramesInWindow = 0;
            warpMsSum = 0;
            statWindowStart = now;
        }
    }

    /**
     * One line for the F3 screen. The total is vanilla's own frame counter (each shown frame once); our counts only
     * give the real/generated split (they ran high in the pack, likely parts of a frame re-run for portal views).
     */
    public static String f3Line() {
        if (!isEnabled()) return "FrameGen: off (" + (FrameGenConfig.enabled() ? "toggled off" : "disabled in config") + ")";
        int total = Minecraft.getInstance().getFps();
        int counted = realFps + generatedFps;
        int gen = counted > 0 ? Math.round(total * (generatedFps / (float) counted)) : 0;
        return String.format(Locale.ROOT, "FrameGen %dx: %d real + %d generated = %d fps%s",
                FrameGenConfig.multiplier(), total - gen, gen, total,
                warpMsShown >= 0 ? String.format(Locale.ROOT, ", warp %.3f ms CPU", warpMsShown) : "");
    }
}
