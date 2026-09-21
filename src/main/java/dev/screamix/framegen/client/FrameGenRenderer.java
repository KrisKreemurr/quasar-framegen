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
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.screamix.framegen.FrameGen;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL33;
import org.lwjgl.system.MemoryStack;

import java.nio.IntBuffer;

/**
 * All OpenGL owned by the mod: the history buffers, the capture pass and the
 * two reprojection passes.
 *
 * Every call here must happen on the render thread while Minecraft's context is
 * current -- which is guaranteed, since the only entry points are inside
 * LevelRenderer#renderLevel.
 */
public final class FrameGenRenderer {

    private static final int UNIT_COLOR = 0;
    private static final int UNIT_DEPTH = 1;

    private boolean initialised;
    private boolean broken;

    private GlProgram captureProgram;
    private GlProgram backgroundProgram;
    private GlProgram warpProgram;

    private int emptyVao;
    private int savedVao;
    private int historyFbo;
    private int historyColorTex;
    private int historyDepthTex;

    private int width;
    private int height;

    // GPU timing. Two queries alternate so a result is read a frame after it was
    // issued and the render thread never blocks waiting for the GPU.
    private final int[] timerQueries = new int[2];
    private final boolean[] timerPending = new boolean[2];
    private boolean timerSupported;
    private boolean timerRunning;
    private int timerIndex;
    private double lastWarpMillis = -1.0;

    // ---------------------------------------------------------------- lifecycle

    /** @return false if the GL side is unusable and frame generation must stay off. */
    public boolean ensureReady(int targetWidth, int targetHeight) {
        if (broken) return false;

        if (!initialised) {
            try {
                captureProgram = GlProgram.compile("framegen:capture",
                        Shaders.FULLSCREEN_VS, Shaders.CAPTURE_FS, "outColor", "outDepth");
                backgroundProgram = GlProgram.compile("framegen:background",
                        Shaders.FULLSCREEN_VS, Shaders.BACKGROUND_FS, "outColor");
                warpProgram = GlProgram.compile("framegen:warp",
                        Shaders.WARP_VS, Shaders.WARP_FS, "outColor");
                emptyVao = GL30.glGenVertexArrays();
                timerSupported = GL.getCapabilities().OpenGL33;
                if (timerSupported) {
                    timerQueries[0] = GL15.glGenQueries();
                    timerQueries[1] = GL15.glGenQueries();
                }
                initialised = true;
            } catch (RuntimeException e) {
                FrameGen.LOGGER.error("FrameGen: shader setup failed, frame generation disabled", e);
                disposeInternal();
                broken = true;
                return false;
            }
        }

        if (targetWidth <= 0 || targetHeight <= 0) return false;

        if (historyFbo == 0 || targetWidth != width || targetHeight != height) {
            try {
                allocateHistory(targetWidth, targetHeight);
            } catch (RuntimeException e) {
                FrameGen.LOGGER.error("FrameGen: history framebuffer setup failed, frame generation disabled", e);
                disposeInternal();
                broken = true;
                return false;
            }
        }
        return true;
    }

    private void allocateHistory(int newWidth, int newHeight) {
        releaseHistory();

        width = newWidth;
        height = newHeight;

        historyColorTex = createTexture(GL11.GL_RGBA8, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, GL11.GL_LINEAR);
        historyDepthTex = createTexture(GL30.GL_R32F, GL11.GL_RED, GL11.GL_FLOAT, GL11.GL_NEAREST);

        int previousFbo = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);

        historyFbo = GL30.glGenFramebuffers();
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, historyFbo);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0,
                GL11.GL_TEXTURE_2D, historyColorTex, 0);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT1,
                GL11.GL_TEXTURE_2D, historyDepthTex, 0);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer targets = stack.ints(GL30.GL_COLOR_ATTACHMENT0, GL30.GL_COLOR_ATTACHMENT1);
            GL20.glDrawBuffers(targets);
        }

        int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, previousFbo);

        if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("history framebuffer incomplete: 0x" + Integer.toHexString(status));
        }
    }

    private int createTexture(int internalFormat, int format, int type, int filter) {
        int tex = GL11.glGenTextures();
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        GlStateManager._bindTexture(tex);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, filter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, filter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_BASE_LEVEL, 0);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 0);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, internalFormat, width, height, 0, format, type, (java.nio.ByteBuffer) null);
        GlStateManager._bindTexture(0);
        return tex;
    }

    private void releaseHistory() {
        if (historyFbo != 0) {
            GL30.glDeleteFramebuffers(historyFbo);
            historyFbo = 0;
        }
        if (historyColorTex != 0) {
            GL11.glDeleteTextures(historyColorTex);
            historyColorTex = 0;
        }
        if (historyDepthTex != 0) {
            GL11.glDeleteTextures(historyDepthTex);
            historyDepthTex = 0;
        }
    }

    private void disposeInternal() {
        releaseHistory();
        if (captureProgram != null) { captureProgram.close(); captureProgram = null; }
        if (backgroundProgram != null) { backgroundProgram.close(); backgroundProgram = null; }
        if (warpProgram != null) { warpProgram.close(); warpProgram = null; }
        if (emptyVao != 0) { GL30.glDeleteVertexArrays(emptyVao); emptyVao = 0; }
        if (timerSupported) {
            for (int i = 0; i < timerQueries.length; i++) {
                if (timerQueries[i] != 0) GL15.glDeleteQueries(timerQueries[i]);
                timerQueries[i] = 0;
                timerPending[i] = false;
            }
            timerSupported = false;
            timerRunning = false;
        }
        initialised = false;
    }

    public void dispose() {
        disposeInternal();
        broken = false;
    }

    // ------------------------------------------------------------------ passes

    /** Copies the current world image and its depth into the history buffers. */
    public void capture(RenderTarget source) {
        int previousFbo = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        int viewportX;
        int viewportY;
        int viewportW;
        int viewportH;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer viewport = stack.mallocInt(4);
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
            viewportX = viewport.get(0);
            viewportY = viewport.get(1);
            viewportW = viewport.get(2);
            viewportH = viewport.get(3);
        }

        beginOffscreenState();

        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, historyFbo);
        GlStateManager._viewport(0, 0, width, height);

        captureProgram.use();
        bindTexture(UNIT_COLOR, source.getColorTextureId());
        bindTexture(UNIT_DEPTH, source.getDepthTextureId());
        captureProgram.setInt("uSrcColor", UNIT_COLOR);
        captureProgram.setInt("uSrcDepth", UNIT_DEPTH);

        GlDiag.staticInfo(width, height, historyColorTex, historyDepthTex, historyFbo);
        GlDiag.state("capture");
        GlDiag.errors("capture/before");

        GL30.glBindVertexArray(emptyVao);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);

        GlDiag.errors("capture/after");

        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, previousFbo);
        GlStateManager._viewport(viewportX, viewportY, viewportW, viewportH);
        restoreVanillaState();
    }

    /**
     * Draws a synthesised frame into the currently bound render target.
     *
     * @param prevViewProjection    view-projection of the captured frame
     * @param prevInvViewProjection its inverse
     * @param viewProjection        view-projection of the frame being synthesised
     * @param invViewProjection     its inverse
     * @param deltaX                capturedCameraPos - currentCameraPos, world space
     */
    public void warp(Matrix4f prevViewProjection,
                     Matrix4f prevInvViewProjection,
                     Matrix4f viewProjection,
                     Matrix4f invViewProjection,
                     float deltaX, float deltaY, float deltaZ,
                     int gridStep, float edgeThreshold, float nearLock,
                     float near, float far, float sharpen,
                     boolean passthrough, boolean tint, boolean debugDepth) {

        beginTimer();
        beginOffscreenState();

        bindTexture(UNIT_COLOR, historyColorTex);
        bindTexture(UNIT_DEPTH, historyDepthTex);
        GL30.glBindVertexArray(emptyVao);

        // Pass 1 -- rotation-only background, fills every pixel, writes no depth.
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        backgroundProgram.use();
        backgroundProgram.setInt("uHistColor", UNIT_COLOR);
        backgroundProgram.setInt("uHistDepth", UNIT_DEPTH);
        backgroundProgram.setMatrix("uNewInvVP", invViewProjection);
        backgroundProgram.setMatrix("uPrevVP", prevViewProjection);
        backgroundProgram.setMatrix("uPrevInvVP", prevInvViewProjection);
        backgroundProgram.setMatrix("uNewVP", viewProjection);
        backgroundProgram.setVec3("uDeltaPos", deltaX, deltaY, deltaZ);
        backgroundProgram.setFloat("uDebugDepth", debugDepth ? 1.0f : 0.0f);
        backgroundProgram.setFloat("uPassthrough", passthrough && !debugDepth ? 1.0f : 0.0f);
        backgroundProgram.setFloat("uNearLock", nearLock);
        backgroundProgram.setVec2("uNearFar", near, far);

        GlDiag.state("warp/background");
        GlDiag.errors("warp/background-before");
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
        GlDiag.errors("warp/background-after");

        // A pixel-exact passthrough needs no parallax pass at all, which also
        // makes a motionless camera the cheapest case rather than the same
        // price as a moving one.
        if (passthrough && !debugDepth) {
            GlDiag.frameInfo(0, 0, near, far, deltaX, deltaY, deltaZ, true, debugDepth);
            restoreVanillaState();
            endTimer();
            GlDiag.endFrame();
            return;
        }

        // Pass 2 -- parallax-correct grid warp, depth tested against itself.
        int gridX = Math.max(1, (width + gridStep - 1) / gridStep);
        int gridY = Math.max(1, (height + gridStep - 1) / gridStep);

        RenderSystem.depthMask(true);
        // Vanilla clears depth before the level render; do it ourselves anyway so
        // the grid pass can rely on a known starting state.
        GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LESS);

        warpProgram.use();
        warpProgram.setInt("uHistColor", UNIT_COLOR);
        warpProgram.setInt("uHistDepth", UNIT_DEPTH);
        warpProgram.setMatrix("uPrevInvVP", prevInvViewProjection);
        warpProgram.setMatrix("uNewVP", viewProjection);
        warpProgram.setVec3("uDeltaPos", deltaX, deltaY, deltaZ);
        warpProgram.setIVec2("uGrid", gridX, gridY);
        warpProgram.setFloat("uEdgeThreshold", edgeThreshold);
        warpProgram.setFloat("uNearLock", nearLock);
        warpProgram.setVec2("uNearFar", near, far);
        warpProgram.setFloat("uTint", tint ? 0.35f : 0.0f);
        warpProgram.setFloat("uSharpen", sharpen);
        warpProgram.setVec2("uTexel", 1.0f / Math.max(1, width), 1.0f / Math.max(1, height));
        warpProgram.setFloat("uDebugDepth", debugDepth ? 1.0f : 0.0f);

        GlDiag.frameInfo(gridX, gridY, near, far, deltaX, deltaY, deltaZ, false, debugDepth);
        GlDiag.state("warp/grid");
        GlDiag.errors("warp/grid-before");
        GL31.glDrawArraysInstanced(GL11.GL_TRIANGLES, 0, gridX * 6, gridY);
        GlDiag.errors("warp/grid-after");

        // Hand the depth buffer back the way vanilla would have left it. We only
        // needed depth to resolve occlusion between warp triangles; leaving world
        // depth behind makes everything drawn afterwards depth-test against stale
        // geometry. Vanilla hides that by clearing depth before the held item --
        // but under Iris the held item is drawn inside the render we cancelled, so
        // that clear never happens and hotbar item faces start popping in and out.
        RenderSystem.depthMask(true);
        GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);

        restoreVanillaState();
        endTimer();
        GlDiag.endFrame();
    }

    // ------------------------------------------------------------------- timing

    private void beginTimer() {
        if (!timerSupported) return;
        try {
            if (timerPending[timerIndex]) {
                if (GL15.glGetQueryObjecti(timerQueries[timerIndex], GL15.GL_QUERY_RESULT_AVAILABLE) == GL11.GL_FALSE) {
                    return;
                }
                long nanos = GL33.glGetQueryObjecti64(timerQueries[timerIndex], GL15.GL_QUERY_RESULT);
                lastWarpMillis = nanos / 1_000_000.0;
                timerPending[timerIndex] = false;
            }
            GL15.glBeginQuery(GL33.GL_TIME_ELAPSED, timerQueries[timerIndex]);
            timerRunning = true;
        } catch (Throwable t) {
            timerSupported = false;
            timerRunning = false;
        }
    }

    private void endTimer() {
        if (!timerRunning) return;
        timerRunning = false;
        try {
            GL15.glEndQuery(GL33.GL_TIME_ELAPSED);
            timerPending[timerIndex] = true;
            timerIndex = (timerIndex + 1) % timerQueries.length;
        } catch (Throwable t) {
            timerSupported = false;
        }
    }

    /** @return GPU milliseconds spent in the last timed warp, or -1 if unknown. */
    public double getLastWarpMillis() {
        return lastWarpMillis;
    }

    // ------------------------------------------------------------------- state

    private void beginOffscreenState() {
        // Minecraft runs on a core profile, where vertex array object 0 does not
        // exist. Binding it makes every following draw fail with
        // GL_INVALID_OPERATION "Array object is not active" -- ours and vanilla's
        // alike. Remember what was bound and put it back instead.
        savedVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);

        RenderSystem.disableBlend();
        RenderSystem.disableCull();
        RenderSystem.disableScissor();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.colorMask(true, true, true, true);
    }

    /** Puts state back to the baseline vanilla re-establishes before its own draws. */
    private void restoreVanillaState() {
        GL30.glBindVertexArray(savedVao);
        GL20.glUseProgram(0);
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        RenderSystem.enableCull();
        RenderSystem.colorMask(true, true, true, true);
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
    }

    private void bindTexture(int unit, int texture) {
        GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
        GlStateManager._bindTexture(texture);
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }
}
