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

import dev.screamix.framegen.FrameGenConfig;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/**
 * FrameGen's settings window.
 *
 * Three controls, and nothing else. Frame generation has a dozen knobs behind
 * it, but only these are decisions a player actually makes: whether it runs, how
 * many frames it shows, and whether its own readout is in the way. The rest -- reprojection
 * grid, silhouette threshold, sharpening, diagnostics -- is tuning for a
 * rendering problem rather than for play, and lives in the config file.
 */
public class FrameGenScreen extends Screen {

    /**
     * The multiplier stops. 5x and 7x are left out deliberately: past 4x the
     * world already updates far slower than the camera, and the difference
     * between neighbouring odd values there is not something anyone can see.
     */
    private static final int[] MULTIPLIER_STEPS = {2, 3, 4, 6, 8};

    private static final int WINDOW_WIDTH = 292;
    private static final int TITLE_HEIGHT = 20;
    private static final int PADDING = 10;
    private static final int WIDGET_HEIGHT = 20;
    private static final int GAP = 8;
    private static final int LINE_HEIGHT = 10;
    private static final int CLOSE_SIZE = 14;
    private static final int CHECK_SIZE = 10;

    private final Screen parent;

    /**
     * Our own copy of what was added. This screen paints its window frame between
     * the background and the widgets, so it cannot simply call {@code super.render},
     * and Screen#renderables is private in vanilla.
     */
    private final List<Renderable> ownRenderables = new ArrayList<>();

    private List<FormattedCharSequence> hintLines = List.of();

    private int windowLeft;
    private int windowTop;
    private int windowRight;
    private int windowBottom;
    private int hintTop;

    public FrameGenScreen(Screen parent) {
        super(Component.translatable("framegen.screen.title"));
        this.parent = parent;
    }

    @Override
    protected <T extends GuiEventListener & Renderable & NarratableEntry> T addRenderableWidget(T widget) {
        ownRenderables.add(widget);
        return super.addRenderableWidget(widget);
    }

    @Override
    protected void init() {
        ownRenderables.clear();

        hintLines = this.font.split(Component.translatable("framegen.hint.baseline"),
                WINDOW_WIDTH - PADDING * 2);

        int windowHeight = TITLE_HEIGHT + PADDING + WIDGET_HEIGHT + GAP
                + hintLines.size() * LINE_HEIGHT + PADDING;

        windowLeft = (this.width - WINDOW_WIDTH) / 2;
        windowTop = Math.max(20, (this.height - windowHeight) / 2);
        windowRight = windowLeft + WINDOW_WIDTH;
        windowBottom = windowTop + windowHeight;

        // The master switch rides with the title, not with the settings: it is not
        // one option among them, it decides whether any of them apply.
        int checkX = windowLeft + PADDING + this.font.width(this.title) + 6;
        addRenderableWidget(new NeonCheckbox(checkX, windowTop + 5, CHECK_SIZE, this.title,
                FrameGenConfig::enabled,
                value -> {
                    FrameGenConfig.setEnabled(value);
                    FrameGenRuntime.invalidate();
                }));

        addRenderableWidget(new NeonButton(windowRight - PADDING - CLOSE_SIZE, windowTop + 3,
                CLOSE_SIZE, CLOSE_SIZE, Component.literal("x"), button -> onClose()));

        int row = windowTop + TITLE_HEIGHT + PADDING;
        int half = (WINDOW_WIDTH - PADDING * 2 - GAP) / 2;

        addRenderableWidget(new NeonSlider(windowLeft + PADDING, row, half, WIDGET_HEIGHT,
                MULTIPLIER_STEPS, FrameGenConfig.multiplier(),
                value -> Component.translatable("framegen.option.multiplier", "x" + value),
                value -> {
                    FrameGenConfig.setGeneratedPerReal(value - 1);
                    FrameGenRuntime.invalidate();
                }).withTooltip("framegen.tip.multiplier"));

        addRenderableWidget(new NeonButton(windowLeft + PADDING + half + GAP, row,
                half, WIDGET_HEIGHT, hudLabel(), button -> {
            FrameGenConfig.setShowOverlay(!FrameGenConfig.showOverlay());
            button.setMessage(hudLabel());
        }));

        hintTop = row + WIDGET_HEIGHT + GAP;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics, mouseX, mouseY, partialTick);

        // Window body and border.
        graphics.fill(windowLeft, windowTop, windowRight, windowBottom, Neon.PANEL);
        Neon.outline(graphics, windowLeft, windowTop, windowRight, windowBottom, Neon.ACCENT);

        // Title bar: its own darker strip, closed off by a rule.
        graphics.fill(windowLeft + 1, windowTop + 1, windowRight - 1, windowTop + TITLE_HEIGHT, Neon.BODY);
        graphics.fill(windowLeft + 1, windowTop + TITLE_HEIGHT, windowRight - 1,
                windowTop + TITLE_HEIGHT + 1, Neon.ACCENT_DIM);
        graphics.drawString(this.font, this.title, windowLeft + PADDING, windowTop + 6, Neon.ACCENT, false);

        int y = hintTop;
        for (FormattedCharSequence line : hintLines) {
            graphics.drawString(this.font, line, windowLeft + PADDING, y, Neon.HINT, false);
            y += LINE_HEIGHT;
        }

        for (Renderable widget : ownRenderables) {
            widget.render(graphics, mouseX, mouseY, partialTick);
        }
    }

    @Override
    public void onClose() {
        FrameGenConfig.flush();
        if (this.minecraft != null) {
            this.minecraft.setScreen(parent);
        }
    }

    /**
     * Hides FrameGen's own corner readout -- the multiplier, frame counts and
     * warp cost. Worded as "hide", so the label reads the same way round as the
     * thing it does; the stored setting is the opposite, "show".
     */
    private static Component hudLabel() {
        return Component.translatable("framegen.option.hidehud",
                Component.translatable(FrameGenConfig.showOverlay() ? "options.off" : "options.on"));
    }
}
