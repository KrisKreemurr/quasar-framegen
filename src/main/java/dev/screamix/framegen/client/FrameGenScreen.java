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
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * FrameGen's options screen, reached from the button added to Video Settings.
 *
 * Every control writes straight into {@link FrameGenConfig}'s live fields, so
 * changes are visible on the next frame while the screen is still open. The
 * config file is written once, on close.
 */
public class FrameGenScreen extends Screen {

    private static final int ROW_HEIGHT = 24;
    private static final int WIDGET_WIDTH = 168;
    private static final int WIDGET_HEIGHT = 20;
    private static final int COLUMN_GAP = 10;
    private static final int ROWS = 7;

    private final Screen parent;

    private int panelLeft;
    private int panelTop;
    private int panelRight;
    private int panelBottom;

    public FrameGenScreen(Screen parent) {
        super(Component.translatable("framegen.screen.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int left = this.width / 2 - WIDGET_WIDTH - COLUMN_GAP / 2;
        int right = this.width / 2 + COLUMN_GAP / 2;
        int top = Math.max(46, this.height / 2 - 92);

        panelLeft = left - 14;
        panelRight = right + WIDGET_WIDTH + 14;
        panelTop = top - 32;
        panelBottom = top + ROW_HEIGHT * ROWS + 44;

        int l = 0;
        int r = 0;

        // ---- left column: what generation does ----

        addRenderableWidget(new NeonButton(left, top + ROW_HEIGHT * l++, WIDGET_WIDTH, WIDGET_HEIGHT,
                enabledLabel(), button -> {
            FrameGenConfig.setEnabled(!FrameGenConfig.enabled());
            FrameGenRuntime.invalidate();
            button.setMessage(enabledLabel());
        }).withTooltip("framegen.tip.enabled"));

        addRenderableWidget(new NeonSlider(left, top + ROW_HEIGHT * l++, WIDGET_WIDTH, WIDGET_HEIGHT,
                2, FrameGenConfig.MAX_GENERATED_PER_REAL + 1, FrameGenConfig.multiplier(),
                value -> Component.translatable("framegen.option.multiplier", value + "x"),
                value -> {
                    FrameGenConfig.setGeneratedPerReal(value - 1);
                    FrameGenRuntime.invalidate();
                }).withTooltip("framegen.tip.multiplier"));

        addRenderableWidget(new NeonSlider(left, top + ROW_HEIGHT * l++, WIDGET_WIDTH, WIDGET_HEIGHT,
                1, 16, FrameGenConfig.gridStep(),
                value -> Component.translatable("framegen.option.grid", value),
                FrameGenConfig::setGridStep).withTooltip("framegen.tip.grid"));

        addRenderableWidget(new NeonSlider(left, top + ROW_HEIGHT * l++, WIDGET_WIDTH, WIDGET_HEIGHT,
                1, 100, (int) Math.round(FrameGenConfig.edgeThreshold() * 100.0D),
                value -> Component.translatable("framegen.option.threshold", String.format("%.2f", value / 100.0D)),
                value -> FrameGenConfig.setEdgeThreshold(value / 100.0D)).withTooltip("framegen.tip.threshold"));

        addRenderableWidget(new NeonSlider(left, top + ROW_HEIGHT * l++, WIDGET_WIDTH, WIDGET_HEIGHT,
                0, 100, (int) Math.round(FrameGenConfig.sharpness() * 100.0D),
                value -> Component.translatable("framegen.option.sharpness",
                        value == 0 ? offText() : String.format("%.2f", value / 100.0D)),
                value -> FrameGenConfig.setSharpness(value / 100.0D)).withTooltip("framegen.tip.sharpness"));

        addRenderableWidget(new NeonSlider(left, top + ROW_HEIGHT * l++, WIDGET_WIDTH, WIDGET_HEIGHT,
                0, 80, (int) Math.round(FrameGenConfig.screenLockDistance() * 10.0D),
                value -> Component.translatable("framegen.option.screenlock",
                        value == 0 ? offText() : String.format("%.1f", value / 10.0D)),
                value -> FrameGenConfig.setScreenLockDistance(value / 10.0D)).withTooltip("framegen.tip.screenlock"));

        addRenderableWidget(new NeonSlider(left, top + ROW_HEIGHT * l, WIDGET_WIDTH, WIDGET_HEIGHT,
                0, 45, (int) Math.round(FrameGenConfig.maxCameraTurn()),
                value -> Component.translatable("framegen.option.maxturn",
                        value == 0 ? offText() : value + "°"),
                value -> FrameGenConfig.setMaxCameraTurn(value)).withTooltip("framegen.tip.maxturn"));

        // ---- right column: when it steps aside, and diagnostics ----

        NeonButton shaderButton = new NeonButton(right, top + ROW_HEIGHT * r++, WIDGET_WIDTH, WIDGET_HEIGHT,
                shaderLabel(), button -> {
            FrameGenConfig.setShaderMode(FrameGenConfig.shaderMode().next());
            FrameGenRuntime.invalidate();
            button.setMessage(shaderLabel());
        });
        shaderButton.active = IrisCompat.isShaderModPresent();
        addRenderableWidget(shaderButton.withTooltip("framegen.tip.shaders"));

        addRenderableWidget(new NeonSlider(right, top + ROW_HEIGHT * r++, WIDGET_WIDTH, WIDGET_HEIGHT,
                0, 40, (int) Math.round(FrameGenConfig.pauseAboveSpeed()),
                value -> Component.translatable("framegen.option.pausespeed",
                        value == 0 ? offText() : String.valueOf(value)),
                value -> FrameGenConfig.setPauseAboveSpeed(value)).withTooltip("framegen.tip.pausespeed"));

        addRenderableWidget(new NeonButton(right, top + ROW_HEIGHT * r++, WIDGET_WIDTH, WIDGET_HEIGHT,
                hudLabel(), button -> {
            FrameGenConfig.setCacheHud(!FrameGenConfig.cacheHud());
            HudCache.invalidate();
            button.setMessage(hudLabel());
        }).withTooltip("framegen.tip.cachehud"));

        addRenderableWidget(new NeonButton(right, top + ROW_HEIGHT * r++, WIDGET_WIDTH, WIDGET_HEIGHT,
                chunkLabel(), button -> {
            FrameGenConfig.setKeepChunkStreaming(!FrameGenConfig.keepChunkStreaming());
            button.setMessage(chunkLabel());
        }).withTooltip("framegen.tip.chunkstream"));

        addRenderableWidget(new NeonButton(right, top + ROW_HEIGHT * r++, WIDGET_WIDTH, WIDGET_HEIGHT,
                overlayLabel(), button -> {
            FrameGenConfig.setShowOverlay(!FrameGenConfig.showOverlay());
            button.setMessage(overlayLabel());
        }).withTooltip("framegen.tip.overlay"));

        addRenderableWidget(new NeonButton(right, top + ROW_HEIGHT * r++, WIDGET_WIDTH, WIDGET_HEIGHT,
                tintLabel(), button -> {
            FrameGenConfig.setDebugTint(!FrameGenConfig.debugTint());
            button.setMessage(tintLabel());
        }).withTooltip("framegen.tip.tint"));

        addRenderableWidget(new NeonButton(right, top + ROW_HEIGHT * r, WIDGET_WIDTH, WIDGET_HEIGHT,
                depthLabel(), button -> {
            FrameGenConfig.setDebugDepth(!FrameGenConfig.debugDepth());
            button.setMessage(depthLabel());
        }).withTooltip("framegen.tip.depthview"));

        int buttonRow = top + ROW_HEIGHT * ROWS + 14;
        addRenderableWidget(new NeonButton(this.width / 2 - 104, buttonRow, 100, WIDGET_HEIGHT,
                Component.translatable("framegen.button.reset"), button -> {
            FrameGenConfig.resetDefaults();
            FrameGenRuntime.invalidate();
            HudCache.invalidate();
            rebuildWidgets();
        }).withTooltip("framegen.tip.reset"));

        addRenderableWidget(new NeonButton(this.width / 2 + 4, buttonRow, 100, WIDGET_HEIGHT,
                CommonComponents.GUI_DONE, button -> onClose()));
    }

    private static String offText() {
        return Component.translatable("options.off").getString();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics, mouseX, mouseY, partialTick);

        graphics.fill(panelLeft, panelTop, panelRight, panelBottom, Neon.PANEL);
        Neon.outline(graphics, panelLeft, panelTop, panelRight, panelBottom, Neon.ACCENT_DIM);
        graphics.fill(panelLeft, panelTop, panelRight, panelTop + 1, Neon.ACCENT);

        graphics.drawCenteredString(this.font, this.title, this.width / 2, panelTop + 10, Neon.ACCENT);

        for (var widget : this.renderables) {
            widget.render(graphics, mouseX, mouseY, partialTick);
        }

        Component note = statusNote();
        if (note != null) {
            graphics.drawCenteredString(this.font, note, this.width / 2, panelBottom - 12, Neon.TEXT_DIM);
        }
    }

    private Component statusNote() {
        if (FrameGenConfig.debugDepth()) {
            return Component.translatable("framegen.note.depthview");
        }
        if (!IrisCompat.isShaderModPresent()) {
            return Component.translatable("framegen.note.noshaders");
        }
        return null;
    }

    @Override
    public void onClose() {
        FrameGenConfig.flush();
        if (this.minecraft != null) {
            this.minecraft.setScreen(parent);
        }
    }

    // ------------------------------------------------------------------ labels

    private static Component enabledLabel() {
        return option("framegen.option.enabled", FrameGenConfig.enabled());
    }

    private static Component overlayLabel() {
        return option("framegen.option.overlay", FrameGenConfig.showOverlay());
    }

    private static Component tintLabel() {
        return option("framegen.option.tint", FrameGenConfig.debugTint());
    }

    private static Component depthLabel() {
        return option("framegen.option.depthview", FrameGenConfig.debugDepth());
    }

    private static Component hudLabel() {
        return option("framegen.option.cachehud", FrameGenConfig.cacheHud());
    }

    private static Component chunkLabel() {
        return option("framegen.option.chunkstream", FrameGenConfig.keepChunkStreaming());
    }

    private static Component shaderLabel() {
        return Component.translatable("framegen.option.shaders",
                Component.translatable(FrameGenConfig.shaderMode().translationKey()));
    }

    private static Component option(String key, boolean value) {
        return Component.translatable(key, Component.translatable(value ? "options.on" : "options.off"));
    }
}
