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
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/**
 * Integer slider in the same neon language as {@link NeonButton}: the filled
 * portion of the track is the value, so the setting reads at a glance.
 */
public class NeonSlider extends AbstractSliderButton {

    private final int min;
    private final int max;
    /** Non-null for a slider that snaps to a fixed set of values instead of a range. */
    private final int[] steps;
    private final IntFunction<Component> label;
    private final IntConsumer onChange;

    public NeonSlider(int x, int y, int width, int height,
                      int min, int max, int initial,
                      IntFunction<Component> label, IntConsumer onChange) {
        super(x, y, width, height, CommonComponents.EMPTY,
                max > min ? (double) (clamp(initial, min, max) - min) / (double) (max - min) : 0.0D);
        this.min = min;
        this.max = max;
        this.steps = null;
        this.label = label;
        this.onChange = onChange;
        updateMessage();
    }

    /**
     * A slider with fixed stops rather than a continuous range.
     *
     * The handle snaps to the nearest stop as it is dragged, so the setting
     * cannot be left between two meaningful values -- useful where only certain
     * numbers are worth having, as with the frame multiplier.
     */
    public NeonSlider(int x, int y, int width, int height,
                      int[] steps, int initial,
                      IntFunction<Component> label, IntConsumer onChange) {
        super(x, y, width, height, CommonComponents.EMPTY, indexOf(steps, initial));
        this.min = steps[0];
        this.max = steps[steps.length - 1];
        this.steps = steps;
        this.label = label;
        this.onChange = onChange;
        updateMessage();
    }

    /** Position of the stop closest to {@code initial}, as a 0..1 slider value. */
    private static double indexOf(int[] steps, int initial) {
        if (steps.length < 2) return 0.0D;
        int best = 0;
        for (int i = 1; i < steps.length; i++) {
            if (Math.abs(steps[i] - initial) < Math.abs(steps[best] - initial)) best = i;
        }
        return (double) best / (double) (steps.length - 1);
    }

    public NeonSlider withTooltip(String translationKey) {
        setTooltip(Tooltip.create(Component.translatable(translationKey)));
        return this;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private int intValue() {
        if (steps != null) return steps[stepIndex()];
        return min + (int) Math.round(this.value * (max - min));
    }

    private int stepIndex() {
        int index = (int) Math.round(this.value * (steps.length - 1));
        return Math.max(0, Math.min(steps.length - 1, index));
    }

    @Override
    protected void updateMessage() {
        if (label == null) return;
        setMessage(label.apply(intValue()));
    }

    @Override
    protected void applyValue() {
        // Snap the handle itself, not just the reported value: the filled part of
        // the track is what the player reads, and a handle resting between two
        // stops would claim a setting that does not exist.
        if (steps != null && steps.length > 1) {
            this.value = (double) stepIndex() / (double) (steps.length - 1);
        }
        if (onChange == null) return;
        onChange.accept(intValue());
    }

    @Override
    // AbstractSliderButton widens this to public, so we cannot narrow it back.
    public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int x = getX();
        int y = getY();
        int right = x + getWidth();
        int bottom = y + getHeight();
        boolean hovered = isHovered() && active;

        Neon.frame(graphics, x, y, right, bottom,
                hovered ? Neon.BODY_HOVER : Neon.BODY,
                hovered ? Neon.ACCENT : Neon.ACCENT_DIM,
                hovered);

        int fill = x + 1 + (int) Math.round(this.value * (getWidth() - 2));
        if (fill > x + 1) {
            graphics.fill(x + 1, bottom - 3, fill, bottom - 1, hovered ? Neon.ACCENT : Neon.ACCENT_DIM);
        }

        graphics.drawCenteredString(
                Minecraft.getInstance().font,
                getMessage(),
                x + getWidth() / 2,
                y + (getHeight() - 8) / 2 - 1,
                hovered ? Neon.ACCENT : Neon.TEXT);
    }
}
