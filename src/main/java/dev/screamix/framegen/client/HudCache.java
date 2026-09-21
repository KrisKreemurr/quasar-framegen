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
import dev.screamix.framegen.FrameGenConfig;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/**
 * Renders the whole HUD into an off-screen layer once per real frame and blits
 * that layer on synthesised frames.
 *
 * Measured on a heavy modpack the HUD costs several milliseconds per frame --
 * far more than the reprojection itself -- because every minimap, tooltip and
 * overlay redraws from scratch. Since synthesised frames exist precisely to be
 * cheap, redrawing all of that on them defeats the point.
 *
 * Capture works by swapping the colour attachment of Minecraft's *own* main
 * framebuffer rather than binding a framebuffer of our own. That distinction
 * matters: minimap mods render into their private framebuffer and then restore
 * by binding the main render target, which would silently drop a framebuffer of
 * ours and send the rest of the HUD straight to the screen. Swapping the
 * attachment survives that, because it is still the same framebuffer object.
 */
public final class HudCache {

    private static GlProgram compositeProgram;
    private static int layerTex;
    private static int emptyVao;
    private static int width;
    private static int height;

    private static boolean broken;
    private static boolean valid;
    private static boolean capturing;

    private static int captureFbo;
    private static int originalColorTex;
    private static final float[] savedClearColor = new float[4];

    private HudCache() {}

    /** @return true if the cached layer can stand in for a fresh HUD render. */
    public static boolean canReuse() {
        return FrameGenConfig.cacheHud() && valid && !broken && layerTex != 0
                && Minecraft.getInstance().screen == null;
    }

    public static boolean isCapturing() {
        return capturing;
    }

    public static void invalidate() {
        valid = false;
    }

    public static void dispose() {
        release();
        if (compositeProgram != null) {
            compositeProgram.close();
            compositeProgram = null;
        }
        if (emptyVao != 0) {
            GL30.glDeleteVertexArrays(emptyVao);
            emptyVao = 0;
        }
        broken = false;
    }

    // ----------------------------------------------------------------- capture

    /** Redirects Minecraft's main framebuffer into our layer texture. */
    public static void beginCapture() {
        // A capture left open by an exception inside Gui#render would leave our
        // texture attached to Minecraft's framebuffer forever. Recover first.
        if (capturing) abortCapture();
        if (broken || !FrameGenConfig.cacheHud()) return;

        // Never cache while a screen is open. Nothing to gain -- frame rate does
        // not matter in a menu -- and plenty to lose: a modded screen that rebinds
        // render targets mid-frame ends up drawn into the layer and never seen.
        if (Minecraft.getInstance().screen != null) return;

        RenderTarget target = Minecraft.getInstance().getMainRenderTarget();
        if (!ensureResources(target.width, target.height)) return;

        captureFbo = target.frameBufferId;
        originalColorTex = target.getColorTextureId();
        if (captureFbo == 0 || originalColorTex == 0) return;

        // Only touch the framebuffer Minecraft is actually drawing into. If some
        // other target is bound right now, quietly skip this frame: no cached
        // layer simply means synthesised frames redraw the HUD, which is slower
        // but always correct.
        if (GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING) != captureFbo) return;

        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0,
                GL11.GL_TEXTURE_2D, layerTex, 0);

        int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
        if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
            // Never clear a framebuffer we are not certain we own -- that would
            // wipe the world image instead of our empty layer.
            GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0,
                    GL11.GL_TEXTURE_2D, originalColorTex, 0);
            FrameGen.LOGGER.error("FrameGen: HUD layer attachment incomplete (0x{}), HUD caching disabled",
                    Integer.toHexString(status));
            broken = true;
            valid = false;
            return;
        }

        // Only the colour is ours. The depth attachment stays Minecraft's, so the
        // GUI's depth-tested 3D item models behave exactly as they always did.
        savedClearColor[0] = 0.0F;
        GL11.glGetFloatv(GL11.GL_COLOR_CLEAR_VALUE, savedClearColor);
        GlStateManager._clearColor(0.0F, 0.0F, 0.0F, 0.0F);
        RenderSystem.disableScissor();
        RenderSystem.colorMask(true, true, true, true);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
        // The clear colour is global state vanilla relies on for its own frame
        // clear, so hand it back exactly as we found it.
        GlStateManager._clearColor(savedClearColor[0], savedClearColor[1], savedClearColor[2], savedClearColor[3]);

        capturing = true;
    }

    /** Puts Minecraft's colour buffer back and draws the captured layer onto it. */
    public static void endCapture() {
        if (!capturing) return;
        capturing = false;

        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, captureFbo);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0,
                GL11.GL_TEXTURE_2D, originalColorTex, 0);

        valid = true;
    }

    /** Restores the original attachment without compositing. Used on failure paths. */
    public static void abortCapture() {
        if (!capturing) return;
        capturing = false;
        valid = false;
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, captureFbo);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0,
                GL11.GL_TEXTURE_2D, originalColorTex, 0);
    }

    // --------------------------------------------------------------- composite

    /** Blends the cached layer over whatever is currently bound. */
    public static void composite() {
        if (broken || layerTex == 0 || compositeProgram == null) return;

        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.disableScissor();
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.enableBlend();
        // The layer is built by blending onto transparent black with alpha
        // accumulation forced on, which makes its colour premultiplied. Compositing
        // it with SRC_ALPHA would multiply by alpha a second time and darken every
        // semi-transparent pixel.
        GlStateManager._blendFuncSeparate(
                GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA,
                GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);

        compositeProgram.use();
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        GlStateManager._bindTexture(layerTex);
        compositeProgram.setInt("uHud", 0);

        // Same trap: binding vertex array object 0 on a core profile breaks every
        // draw that follows the composite -- including an open screen, which is
        // how a shader-pack menu ends up never appearing.
        int previousVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        GL30.glBindVertexArray(emptyVao);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
        GL30.glBindVertexArray(previousVao);
        GL20.glUseProgram(0);

        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
    }

    // --------------------------------------------------------------- resources

    private static boolean ensureResources(int targetWidth, int targetHeight) {
        if (broken || targetWidth <= 0 || targetHeight <= 0) return false;

        if (compositeProgram == null) {
            try {
                compositeProgram = GlProgram.compile("framegen:hud",
                        Shaders.FULLSCREEN_VS, Shaders.HUD_COMPOSITE_FS, "outColor");
                emptyVao = GL30.glGenVertexArrays();
            } catch (RuntimeException e) {
                FrameGen.LOGGER.error("FrameGen: HUD cache shader failed, HUD caching disabled", e);
                broken = true;
                return false;
            }
        }

        if (layerTex != 0 && targetWidth == width && targetHeight == height) return true;

        release();
        width = targetWidth;
        height = targetHeight;

        layerTex = GL11.glGenTextures();
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        GlStateManager._bindTexture(layerTex);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_BASE_LEVEL, 0);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 0);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, width, height, 0,
                GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (java.nio.ByteBuffer) null);
        GlStateManager._bindTexture(0);

        valid = false;
        return true;
    }

    private static void release() {
        if (layerTex != 0) {
            GL11.glDeleteTextures(layerTex);
            layerTex = 0;
        }
        valid = false;
    }
}
