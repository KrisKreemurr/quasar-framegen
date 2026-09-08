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
package dev.screamix.framegen.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.Lighting;
import dev.screamix.framegen.FrameGenConfig;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * Decides, once per frame, whether the world gets rendered for real or
 * synthesised from the previous frame -- and owns the history matrices.
 *
 * The whole design is extrapolation, never interpolation: a synthesised frame
 * is built from the *past* frame warped into the *current* camera. Nothing is
 * ever held back, so this adds no input latency. Camera motion is fully
 * responsive on synthesised frames; only world animation (entities, particles,
 * water) runs at the real frame rate.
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

    private static double prevCamX;
    private static double prevCamY;
    private static double prevCamZ;
    private static long prevCaptureNanos;
    private static float prevYaw;
    private static float prevPitch;
    private static Object historyLevel;
    private static boolean chunkStreamingBroken;

    private static long statWindowStart;
    private static int realFramesInWindow;
    private static int generatedFramesInWindow;
    private static int realFps;
    private static int generatedFps;

    private FrameGenRuntime() {}

    // ------------------------------------------------------------------- hooks

    /**
     * Called at the head of LevelRenderer#renderLevel.
     *
     * @return true when this frame was synthesised and the vanilla world render
     *         must be skipped entirely.
     */
    public static boolean tryGenerateFrame(Camera camera, Matrix4f modelView, Matrix4f projection) {
        currentFrameGenerated = false;

        if (!isEnabled() || isSuppressedByShaders()) {
            historyValid = false;
            return false;
        }

        Minecraft mc = Minecraft.getInstance();

        if (!historyValid) return false;
        if (historyLevel != mc.level) {
            historyValid = false;
            return false;
        }
        if (FrameGenConfig.pauseWithScreen() && mc.screen != null) return false;
        if (consecutiveGenerated >= FrameGenConfig.generatedPerReal()) return false;

        RenderTarget target = mc.getMainRenderTarget();
        if (target.width != RENDERER.getWidth() || target.height != RENDERER.getHeight()) {
            // Resolution changed: the history no longer matches the screen.
            historyValid = false;
            RENDERER.ensureReady(target.width, target.height);
            return false;
        }
        if (!RENDERER.ensureReady(target.width, target.height)) return false;

        Vec3 camPos = camera.getPosition();
        double dx = prevCamX - camPos.x;
        double dy = prevCamY - camPos.y;
        double dz = prevCamZ - camPos.z;
        double jump = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (jump > FrameGenConfig.maxCameraJump()) {
            // Teleport, dimension change, spectator snap -- nothing sane to warp.
            historyValid = false;
            return false;
        }

        // Optional: hand the whole frame budget back to the real renderer while
        // actually travelling. Translation is both where reprojection artefacts
        // live and where chunk streaming matters most, so this trades frame rate
        // for a clean, fast-loading world exactly when it is worth it.
        double pauseSpeed = FrameGenConfig.pauseAboveSpeed();
        if (pauseSpeed > 0.0D && prevCaptureNanos != 0L) {
            double seconds = (System.nanoTime() - prevCaptureNanos) / 1_000_000_000.0D;
            if (seconds > 1.0E-6D && jump / seconds > pauseSpeed) {
                return false;
            }
        }

        // Rotation opens a strip of screen the captured frame never contained.
        // Nothing can fill it correctly, so bound how much of it we are willing to
        // invent before handing the frame back to the real renderer.
        double maxTurn = FrameGenConfig.maxCameraTurn();
        if (maxTurn > 0.0D) {
            float yawDelta = Math.abs(Mth.wrapDegrees(camera.getYRot() - prevYaw));
            float pitchDelta = Math.abs(camera.getXRot() - prevPitch);
            if (Math.max(yawDelta, pitchDelta) > maxTurn) {
                return false;
            }
        }

        scratchViewProjection.set(projection).mul(modelView);
        scratchInvViewProjection.set(scratchViewProjection).invert();

        RENDERER.warp(
                prevViewProjection,
                prevInvViewProjection,
                scratchViewProjection,
                scratchInvViewProjection,
                (float) dx, (float) dy, (float) dz,
                FrameGenConfig.gridStep(),
                (float) FrameGenConfig.edgeThreshold(),
                // Only shader pipelines bake the held item into the world image;
                // vanilla draws it after our capture, so nothing needs pinning.
                IrisCompat.isShaderPackActive() ? (float) FrameGenConfig.screenLockDistance() : 0.0f,
                nearPlane(projection), farPlane(projection),
                (float) FrameGenConfig.sharpness(),
                jump == 0.0D && sameTransform(prevViewProjection, scratchViewProjection),
                FrameGenConfig.debugTint(),
                FrameGenConfig.debugDepth());

        // LevelRenderer#renderLevel normally sets up the directional lighting used
        // for item rendering, and the GUI phase later replaces it with the flat
        // 3D-item setup. Skipping the world render leaves the held item lit by the
        // GUI setup, so it visibly flickers every other frame. Restore it here.
        // Only vanilla draws anything with level lighting after this point (the
        // held item). Under a shader pack the item is already baked into the frame
        // we just warped, so touching lighting there would only add asymmetry.
        if (!IrisCompat.isShaderPackActive()) {
            restoreLevelLighting(mc);
        }

        currentFrameGenerated = true;
        consecutiveGenerated++;
        generatedFramesInWindow++;
        tickStats();
        return true;
    }

    /** Called at the tail of LevelRenderer#renderLevel -- real frames only. */
    public static void captureFrame(Camera camera, Matrix4f modelView, Matrix4f projection) {
        if (currentFrameGenerated) {
            // Defensive: the head hook cancelled, so this should be unreachable.
            currentFrameGenerated = false;
            return;
        }

        realFramesInWindow++;
        tickStats();

        if (!isEnabled() || isSuppressedByShaders()) {
            historyValid = false;
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        RenderTarget target = mc.getMainRenderTarget();
        if (!RENDERER.ensureReady(target.width, target.height)) {
            historyValid = false;
            return;
        }

        RENDERER.capture(target);

        prevViewProjection.set(projection).mul(modelView);
        prevInvViewProjection.set(prevViewProjection).invert();

        Vec3 camPos = camera.getPosition();
        prevCamX = camPos.x;
        prevCamY = camPos.y;
        prevCamZ = camPos.z;
        prevCaptureNanos = System.nanoTime();
        prevYaw = camera.getYRot();
        prevPitch = camera.getXRot();

        historyLevel = mc.level;
        historyValid = true;
        consecutiveGenerated = 0;
    }

    /**
     * Recovers the near/far planes from a standard OpenGL perspective matrix:
     * m22 = -(f+n)/(f-n) and m32 = -2fn/(f-n), so m32/(m22-1) = n and
     * m32/(m22+1) = f. Used only to linearise depth for silhouette detection, so
     * a nonsensical matrix degrades that heuristic rather than the warp itself.
     */
    /**
     * True when the two view-projections are identical to within float noise. If
     * they are, and the camera has not moved, the previous frame is exactly the
     * frame we would render, so it can be handed back untouched.
     */
    private static boolean sameTransform(Matrix4f a, Matrix4f b) {
        a.get(matrixA);
        b.get(matrixB);
        for (int i = 0; i < 16; i++) {
            if (Math.abs(matrixA[i] - matrixB[i]) > 1.0E-6f) return false;
        }
        return true;
    }

    private static float nearPlane(Matrix4f projection) {
        float denominator = projection.m22() - 1.0f;
        if (Math.abs(denominator) < 1.0E-6f) return 0.05f;
        float near = projection.m32() / denominator;
        return near > 0.0f && Float.isFinite(near) ? near : 0.05f;
    }

    private static float farPlane(Matrix4f projection) {
        float denominator = projection.m22() + 1.0f;
        if (Math.abs(denominator) < 1.0E-6f) return 1000.0f;
        float far = projection.m32() / denominator;
        return far > 0.0f && Float.isFinite(far) ? far : 1000.0f;
    }

    private static void restoreLevelLighting(Minecraft mc) {
        ClientLevel level = mc.level;
        if (level != null && level.effects().constantAmbientLight()) {
            Lighting.setupNetherLevel();
        } else {
            Lighting.setupLevel();
        }
    }

    // ------------------------------------------------------------------- state

    public static boolean isEnabled() {
        return runtimeEnabled && FrameGenConfig.enabled();
    }

    /**
     * True when a shader pack is driving the world render and the configured
     * policy is to stand down. Iris owns the very render path we cancel, so by
     * default we let it have the frame.
     */
    public static boolean isSuppressedByShaders() {
        return FrameGenConfig.shaderMode() == FrameGenConfig.ShaderMode.DISABLE
                && IrisCompat.isShaderPackActive();
    }

    public static void toggle() {
        runtimeEnabled = !runtimeEnabled;
        historyValid = false;
    }

    public static boolean isRuntimeEnabled() {
        return runtimeEnabled;
    }

    public static void invalidate() {
        HudCache.invalidate();
        historyValid = false;
        consecutiveGenerated = 0;
        historyLevel = null;
        prevCaptureNanos = 0L;
    }

    public static boolean isChunkStreamingBroken() {
        return chunkStreamingBroken;
    }

    public static void markChunkStreamingBroken() {
        chunkStreamingBroken = true;
    }

    public static void shutdown() {
        historyValid = false;
        RENDERER.dispose();
        HudCache.dispose();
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
            realFramesInWindow = 0;
            generatedFramesInWindow = 0;
            statWindowStart = now;
        }
    }

    /** True while the frame currently being drawn was synthesised, not rendered. */
    public static boolean isSynthesisedFrame() {
        return currentFrameGenerated && isEnabled();
    }

    public static double getWarpMillis() {
        return RENDERER.getLastWarpMillis();
    }

    public static int getRealFps() {
        return realFps;
    }

    public static int getGeneratedFps() {
        return generatedFps;
    }
}
