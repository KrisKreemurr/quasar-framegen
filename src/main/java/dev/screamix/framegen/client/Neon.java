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

/**
 * The mod's single visual identity: neon green on near-black.
 *
 * Every widget draws from these constants and helpers so the settings screen and
 * the button that opens it read as one thing.
 */
public final class Neon {

    /** #7fff84 */
    public static final int ACCENT = 0xFF7FFF84;
    public static final int ACCENT_DIM = 0xFF468C49;
    public static final int ACCENT_FAINT = 0xFF2A542C;
    public static final int TEXT = 0xFFA8FFAC;
    public static final int TEXT_DIM = 0xFF669969;

    /** Deliberately outside the green family: secondary, not another control. */
    public static final int HINT = 0xFF8A8A8A;

    public static final int GLOW_SOFT = 0x227FFF84;
    public static final int GLOW_STRONG = 0x447FFF84;

    public static final int BODY = 0xFF060B07;
    public static final int BODY_HOVER = 0xFF0E1D10;
    public static final int PANEL = 0xE6050A06;

    private Neon() {}

    /** Black body, neon outline, and two translucent rings that read as a glow. */
    public static void frame(GuiGraphics graphics, int x, int y, int right, int bottom,
                             int body, int edge, boolean strongGlow) {
        graphics.fill(x - 2, y - 2, right + 2, bottom + 2, GLOW_SOFT);
        graphics.fill(x - 1, y - 1, right + 1, bottom + 1, strongGlow ? GLOW_STRONG : GLOW_SOFT);
        graphics.fill(x, y, right, bottom, body);
        outline(graphics, x, y, right, bottom, edge);
    }

    public static void outline(GuiGraphics graphics, int x, int y, int right, int bottom, int colour) {
        graphics.fill(x, y, right, y + 1, colour);
        graphics.fill(x, bottom - 1, right, bottom, colour);
        graphics.fill(x, y, x + 1, bottom, colour);
        graphics.fill(right - 1, y, right, bottom, colour);
    }
}
