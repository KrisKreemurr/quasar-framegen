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
package dev.screamix.framegen;

import com.mojang.logging.LogUtils;
import dev.screamix.framegen.client.ClientEvents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

@Mod(value = FrameGen.MODID, dist = Dist.CLIENT)
public final class FrameGen {

    public static final String MODID = "framegen";
    public static final Logger LOGGER = LogUtils.getLogger();

    public FrameGen(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, FrameGenConfig.SPEC);
        // settings screen from the config (Mods list -> FrameGen (Quasar MC) -> Config), until our own screen is back
        container.registerExtensionPoint(net.neoforged.neoforge.client.gui.IConfigScreenFactory.class,
                net.neoforged.neoforge.client.gui.ConfigurationScreen::new);

        modBus.addListener(ClientEvents::onRegisterKeyMappings);
        // 26.4: F3 entries are a client registry, filled through the normal RegisterEvent
        modBus.addListener(net.neoforged.neoforge.registries.RegisterEvent.class, e -> e.register(
                net.minecraft.client.core.registries.ClientRegistries.DEBUG_SCREEN_ENTRY,
                net.minecraft.resources.Identifier.fromNamespaceAndPath(MODID, "framegen"),
                ClientEvents.DebugEntry::new));

        NeoForge.EVENT_BUS.addListener(ClientEvents::onClientTickPost);
        NeoForge.EVENT_BUS.addListener(ClientEvents::onLevelUnload);

        LOGGER.info("FrameGen (Quasar MC, Vulkan / 26.4) loaded");
    }
}
