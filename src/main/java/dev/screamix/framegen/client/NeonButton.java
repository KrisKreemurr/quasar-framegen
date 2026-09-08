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

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

/**
 * Black body, neon green outline and text, with a soft glow that brightens on
 * hover. Drawn entirely with filled rectangles so it needs no textures and stays
 * crisp at any GUI scale.
 */
public class NeonButton extends Button {

    public NeonButton(int x, int y, int width, int height, Component message, OnPress onPress) {
        super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
    }

    public NeonButton withTooltip(String translationKey) {
        setTooltip(Tooltip.create(Component.translatable(translationKey)));
        return this;
    }

    @Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int x = getX();
        int y = getY();
        int right = x + getWidth();
        int bottom = y + getHeight();
        boolean hovered = isHovered() && active;

        Neon.frame(graphics, x, y, right, bottom,
                hovered ? Neon.BODY_HOVER : Neon.BODY,
                active ? (hovered ? Neon.ACCENT : Neon.ACCENT_DIM) : Neon.ACCENT_FAINT,
                hovered);

        int textColour = active ? (hovered ? Neon.ACCENT : Neon.TEXT) : Neon.TEXT_DIM;
        graphics.drawCenteredString(
                Minecraft.getInstance().font,
                getMessage(),
                x + getWidth() / 2,
                y + (getHeight() - 8) / 2,
                textColour);
    }
}
