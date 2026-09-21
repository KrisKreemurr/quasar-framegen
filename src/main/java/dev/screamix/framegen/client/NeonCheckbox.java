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

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * A tick box in the same neon language as the rest of the screen.
 *
 * Used for the master switch, which sits next to the window title rather than
 * among the settings: it is not one option of several, it is whether any of them
 * apply at all.
 */
public class NeonCheckbox extends AbstractButton {

    private final BooleanSupplier state;
    private final Consumer<Boolean> onChange;

    public NeonCheckbox(int x, int y, int size, Component narration,
                        BooleanSupplier state, Consumer<Boolean> onChange) {
        super(x, y, size, size, narration);
        this.state = state;
        this.onChange = onChange;
    }

    @Override
    public void onPress() {
        onChange.accept(!state.getAsBoolean());
    }

    @Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int x = getX();
        int y = getY();
        int right = x + getWidth();
        int bottom = y + getHeight();
        boolean hovered = isHovered();
        boolean checked = state.getAsBoolean();

        graphics.fill(x, y, right, bottom, hovered ? Neon.BODY_HOVER : Neon.BODY);
        Neon.outline(graphics, x, y, right, bottom, hovered ? Neon.ACCENT : Neon.ACCENT_DIM);

        if (!checked) return;

        // A tick drawn as two runs of pixels: down-right, then up-right. Filled
        // rectangles keep it crisp at every GUI scale, where a glyph would not be.
        int colour = Neon.ACCENT;
        int size = getWidth();
        int originX = x + size / 4;
        int originY = y + size / 2;
        for (int i = 0; i < size / 4; i++) {
            graphics.fill(originX + i, originY + i, originX + i + 1, originY + i + 2, colour);
        }
        int turnX = originX + size / 4;
        int turnY = originY + size / 4;
        for (int i = 0; i < size / 2 - 1; i++) {
            graphics.fill(turnX + i, turnY - i, turnX + i + 1, turnY - i + 2, colour);
        }
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
