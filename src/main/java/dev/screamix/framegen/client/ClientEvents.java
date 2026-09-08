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

import com.mojang.blaze3d.platform.InputConstants;
import dev.screamix.framegen.FrameGen;
import dev.screamix.framegen.FrameGenConfig;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.lwjgl.glfw.GLFW;

public final class ClientEvents {

    /**
     * Matched by simple class name rather than {@code instanceof}: the options
     * screens moved package between 1.20 and 1.21, and a wrong import would be a
     * build failure rather than a missing button. The keybind below is the
     * guaranteed way in regardless.
     */
    private static final String VIDEO_SETTINGS_CLASS = "VideoSettingsScreen";

    public static final KeyMapping TOGGLE_KEY = new KeyMapping(
            "key.framegen.toggle",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_F9,
            "key.categories.framegen");

    public static final KeyMapping SETTINGS_KEY = new KeyMapping(
            "key.framegen.settings",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_F10,
            "key.categories.framegen");

    private static boolean loggedButton;

    private ClientEvents() {}

    public static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(TOGGLE_KEY);
        event.register(SETTINGS_KEY);
    }

    public static void onClientTickPost(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();

        boolean toggled = false;
        while (TOGGLE_KEY.consumeClick()) {
            FrameGenRuntime.toggle();
            toggled = true;
        }
        if (toggled && mc.gui != null) {
            mc.gui.setOverlayMessage(
                    Component.translatable(FrameGenRuntime.isRuntimeEnabled()
                            ? "framegen.message.on"
                            : "framegen.message.off"),
                    false);
        }

        while (SETTINGS_KEY.consumeClick()) {
            if (mc.screen == null) {
                mc.setScreen(new FrameGenScreen(null));
            }
        }
    }

    public static void onScreenInitPost(ScreenEvent.Init.Post event) {
        Screen screen = event.getScreen();
        if (!VIDEO_SETTINGS_CLASS.equals(screen.getClass().getSimpleName())) return;

        // Bottom-left: the only corner both the vanilla screen and Sodium's
        // replacement leave empty. The top-left is where Sodium puts its search
        // field, which is what our button used to sit on top of.
        event.addListener(new NeonButton(6, screen.height - 26, 100, 20,
                Component.translatable("framegen.button.open"),
                button -> Minecraft.getInstance().setScreen(new FrameGenScreen(screen)))
                .withTooltip("framegen.tip.open"));

        if (!loggedButton) {
            loggedButton = true;
            FrameGen.LOGGER.info("FrameGen: settings button attached to {}", screen.getClass().getName());
        }
    }

    public static void onRenderGuiPost(RenderGuiEvent.Post event) {
        if (!FrameGenConfig.showOverlay()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.font == null || mc.gui == null) return;
        // Options#renderDebug is gone in 1.21; the F3 state lives on the overlay itself.
        if (mc.gui.getDebugOverlay().showDebugScreen()) return;

        int real = FrameGenRuntime.getRealFps();
        int generated = FrameGenRuntime.getGeneratedFps();

        String line;
        int colour;
        if (FrameGenRuntime.isSuppressedByShaders()) {
            line = "FrameGen  off (shader pack active)";
            colour = Neon.TEXT_DIM;
        } else if (FrameGenRuntime.isEnabled()) {
            double warpMs = FrameGenRuntime.getWarpMillis();
            line = "FrameGen " + FrameGenConfig.multiplier() + "x  "
                    + real + " real + " + generated + " gen = " + (real + generated) + " fps"
                    + (warpMs >= 0.0 ? String.format("   warp %.2f ms", warpMs) : "");
            colour = Neon.ACCENT;
        } else {
            line = "FrameGen  off";
            colour = Neon.TEXT_DIM;
        }

        event.getGuiGraphics().drawString(mc.font, line, 4, 4, colour);
    }

    /**
     * Keeps the full-screen camera effects out of the cached layer. They blend
     * against the frame itself, so they only make sense drawn straight onto it --
     * GuiMixin renders them separately on every frame.
     */
    public static void onRenderGuiLayerPre(RenderGuiLayerEvent.Pre event) {
        if (HudCache.isCapturing() && VanillaGuiLayers.CAMERA_OVERLAYS.equals(event.getName())) {
            event.setCanceled(true);
        }
    }

    public static void onLevelUnload(LevelEvent.Unload event) {
        FrameGenRuntime.invalidate();
    }
}
