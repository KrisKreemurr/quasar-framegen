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

import com.mojang.blaze3d.platform.InputConstants;
import dev.screamix.framegen.FrameGen;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.debug.DebugGroup;
import net.minecraft.client.gui.components.debug.DebugScreenDisplayer;
import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Key binding (F9: toggle) and the F3 line. The original's settings screen (F10, neon widgets) is not ported yet:
 * settings live in config/framegen-client.toml.
 */
public final class ClientEvents {

    public static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath(FrameGen.MODID, "framegen"));

    public static final KeyMapping TOGGLE_KEY = new KeyMapping("key.framegen.toggle",
            InputConstants.Type.KEYBOARD, InputConstants.KEY_F9, CATEGORY);

    private ClientEvents() {}

    public static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(TOGGLE_KEY);
    }

    public static void onClientTickPost(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        boolean toggled = false;
        while (TOGGLE_KEY.consumeClick()) {
            FrameGenRuntime.toggle();
            toggled = true;
        }
        if (toggled && mc.player != null) {
            mc.player.sendOverlayMessage(Component.translatable(FrameGenRuntime.isRuntimeEnabled()
                    ? "framegen.message.on" : "framegen.message.off"));
        }
    }

    public static void onLevelUnload(LevelEvent.Unload event) {
        FrameGenRuntime.invalidate();
    }

    /** F3 line (26.4: F3 text is grouped; FrameGen gets its own titled group). */
    public static final class DebugEntry implements DebugScreenEntry {
        private static final DebugGroup GROUP = DebugGroup.Builder.titled("FrameGen").withAccentColor(0x55FFFF).build();

        @Override
        public void display(DebugScreenDisplayer displayer, @Nullable Level level, @Nullable LevelChunk a, @Nullable LevelChunk b) {
            displayer.addToGroup(GROUP, FrameGenRuntime.f3Line());
        }
    }
}
