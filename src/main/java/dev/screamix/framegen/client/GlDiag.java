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

import dev.screamix.framegen.FrameGen;
import dev.screamix.framegen.FrameGenConfig;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryStack;

import java.nio.IntBuffer;

/**
 * Optional GPU state dump, written to the game log.
 *
 * Rendering bugs in a mod like this one are almost never reproducible on the
 * author's machine -- they belong to a particular driver, loader and pile of
 * other rendering mods. Guessing at them one build at a time is expensive for
 * whoever is doing the testing, so this records what the driver actually sees:
 * which framebuffer is bound and whether it is complete, the viewport and
 * scissor box, the history textures, and glGetError after every single draw.
 *
 * Switched on in the settings screen. It records a handful of frames and then
 * stops by itself, so a forgotten switch cannot fill anyone's log file.
 */
public final class GlDiag {

    private static final int FRAMES_TO_LOG = 5;

    private static int remaining;
    private static boolean printedStatic;

    private GlDiag() {}

    /** Starts a fresh recording. Called when the setting is switched on. */
    public static void rearm() {
        remaining = FRAMES_TO_LOG;
        printedStatic = false;
    }

    private static boolean active() {
        return remaining > 0 && FrameGenConfig.diagnostics();
    }

    /** Ends the current frame's dump. */
    public static void endFrame() {
        if (!active()) return;
        remaining--;
        if (remaining == 0) {
            FrameGen.LOGGER.info("[FrameGen diag] recording finished -- toggle the setting off and on to record again");
        }
    }

    public static void staticInfo(int width, int height, int colorTex, int depthTex, int historyFbo) {
        if (!active() || printedStatic) return;
        printedStatic = true;
        FrameGen.LOGGER.info("[FrameGen diag] GL_VENDOR={} GL_RENDERER={} GL_VERSION={}",
                GL11.glGetString(GL11.GL_VENDOR),
                GL11.glGetString(GL11.GL_RENDERER),
                GL11.glGetString(GL11.GL_VERSION));
        FrameGen.LOGGER.info("[FrameGen diag] history {}x{} colorTex={} depthTex={} fbo={}",
                width, height, colorTex, depthTex, historyFbo);
    }

    /** Dumps the pipeline state at a named point in the frame. */
    public static void state(String stage) {
        if (!active()) return;

        int fbo = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
        int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int vao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);

        int[] viewport = new int[4];
        int[] scissorBox = new int[4];
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer buffer = stack.mallocInt(4);
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, buffer);
            for (int i = 0; i < 4; i++) viewport[i] = buffer.get(i);
            GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, buffer);
            for (int i = 0; i < 4; i++) scissorBox[i] = buffer.get(i);
        }

        FrameGen.LOGGER.info("[FrameGen diag] {}: fbo={} status={} program={} vao={} viewport=[{},{},{},{}] "
                        + "scissor={} box=[{},{},{},{}] depthTest={} blend={} cull={}",
                stage, fbo, statusName(status), program, vao,
                viewport[0], viewport[1], viewport[2], viewport[3],
                GL11.glIsEnabled(GL11.GL_SCISSOR_TEST),
                scissorBox[0], scissorBox[1], scissorBox[2], scissorBox[3],
                GL11.glIsEnabled(GL11.GL_DEPTH_TEST),
                GL11.glIsEnabled(GL11.GL_BLEND),
                GL11.glIsEnabled(GL11.GL_CULL_FACE));
    }

    /** Drains and reports the GL error queue. */
    public static void errors(String stage) {
        if (!active()) return;
        int error;
        int guard = 0;
        while ((error = GL11.glGetError()) != GL11.GL_NO_ERROR && guard++ < 8) {
            FrameGen.LOGGER.error("[FrameGen diag] {}: glGetError = {}", stage, errorName(error));
        }
    }

    public static void frameInfo(int gridX, int gridY, float near, float far,
                                 float dx, float dy, float dz,
                                 boolean passthrough, boolean debugDepth) {
        if (!active()) return;
        Minecraft mc = Minecraft.getInstance();
        FrameGen.LOGGER.info("[FrameGen diag] grid={}x{} near={} far={} delta=({},{},{}) "
                        + "passthrough={} depthView={} hudCache={} mainTarget={}x{}",
                gridX, gridY, near, far, dx, dy, dz, passthrough, debugDepth,
                FrameGenConfig.cacheHud(),
                mc.getMainRenderTarget().width, mc.getMainRenderTarget().height);
    }

    private static String statusName(int status) {
        return switch (status) {
            case GL30.GL_FRAMEBUFFER_COMPLETE -> "COMPLETE";
            case GL30.GL_FRAMEBUFFER_INCOMPLETE_ATTACHMENT -> "INCOMPLETE_ATTACHMENT";
            case GL30.GL_FRAMEBUFFER_INCOMPLETE_MISSING_ATTACHMENT -> "INCOMPLETE_MISSING_ATTACHMENT";
            case GL30.GL_FRAMEBUFFER_INCOMPLETE_DRAW_BUFFER -> "INCOMPLETE_DRAW_BUFFER";
            case GL30.GL_FRAMEBUFFER_INCOMPLETE_READ_BUFFER -> "INCOMPLETE_READ_BUFFER";
            case GL30.GL_FRAMEBUFFER_UNSUPPORTED -> "UNSUPPORTED";
            case GL30.GL_FRAMEBUFFER_INCOMPLETE_MULTISAMPLE -> "INCOMPLETE_MULTISAMPLE";
            default -> "0x" + Integer.toHexString(status);
        };
    }

    private static String errorName(int error) {
        return switch (error) {
            case GL11.GL_INVALID_ENUM -> "GL_INVALID_ENUM";
            case GL11.GL_INVALID_VALUE -> "GL_INVALID_VALUE";
            case GL11.GL_INVALID_OPERATION -> "GL_INVALID_OPERATION";
            case GL11.GL_OUT_OF_MEMORY -> "GL_OUT_OF_MEMORY";
            case GL30.GL_INVALID_FRAMEBUFFER_OPERATION -> "GL_INVALID_FRAMEBUFFER_OPERATION";
            default -> "0x" + Integer.toHexString(error);
        };
    }
}
