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

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PolygonMode;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.screamix.framegen.FrameGen;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * All GPU work owned by the mod (Minecraft 26.4, Mojang's Vulkan backend): the history copies of the last real frame,
 * and the two reprojection passes that draw a synthesised frame into the main target.
 *
 * <p>The original drew with raw OpenGL 3.2; here the same passes are render pipelines. The capture is a texture copy
 * for colour and a small shader pass for depth (into R32), the background layer is a full-screen draw without depth,
 * and the grid warp draws a static grid vertex buffer against the main depth (reverse Z: nearer = larger, so GREATER).
 * Render thread only.</p>
 */
public final class FrameGenRenderer {

    private boolean broken;

    private RenderPipeline backgroundPipeline;
    private RenderPipeline warpPipeline;
    private RenderPipeline captureDepthPipeline;
    private RenderPassLayout warpLayout, depthLayout;
    private GpuSampler linear;
    private GpuSampler nearest;

    private GpuTexture historyColor, historyDepth;
    private GpuTextureView historyColorView, historyDepthView;
    private int width, height;

    private GpuBuffer grid;
    private int gridW, gridH, gridStepPx, gridVertices;

    private double lastWarpMillis = -1.0;

    // ---------------------------------------------------------------- lifecycle

    /** @return false if the GPU side is unusable and frame generation must stay off. */
    public boolean ensureReady(RenderTarget target) {
        if (broken) return false;
        int w = target.width, h = target.height;
        if (w <= 0 || h <= 0 || target.getColorTexture() == null || target.getDepthTexture() == null) return false;
        try {
            GpuDevice device = RenderSystem.getDevice();
            if (backgroundPipeline == null) createPipelines(device);
            if (historyColor == null || w != width || h != height
                    || historyColor.getFormat() != target.getColorTexture().getFormat()) {
                allocateHistory(device, target, w, h);
            }
            return true;
        } catch (Throwable t) {
            FrameGen.LOGGER.error("FrameGen: GPU setup failed, frame generation disabled", t);
            dispose();
            broken = true;
            return false;
        }
    }

    private void createPipelines(GpuDevice device) {
        BindGroupLayout layout = BindGroupLayout.builder()
                .withUniform("HistColor", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("HistDepth", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("WarpUniforms", UniformType.UNIFORM_BUFFER)
                .build();
        backgroundPipeline = RenderPipeline.builder()
                .withLocation(Identifier.parse("framegen:pipeline/background"))
                .withVertexShader(Identifier.parse("framegen:fullscreen"))
                .withFragmentShader(Identifier.parse("framegen:background"))
                .withBindGroupLayout(layout)
                .withCull(false)
                .withPolygonMode(PolygonMode.FILL)
                .withColorTargetState(new ColorTargetState(Optional.empty(), ColorTargetState.WRITE_ALL))
                .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, false))
                .withVertexBinding(0, VertexFormat.builder(0).addAttribute("Position", GpuFormat.RGB32_FLOAT).build())
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .build();
        warpPipeline = RenderPipeline.builder()
                .withLocation(Identifier.parse("framegen:pipeline/warp"))
                .withVertexShader(Identifier.parse("framegen:warp"))
                .withFragmentShader(Identifier.parse("framegen:warp"))
                .withBindGroupLayout(layout)
                .withCull(false)
                .withPolygonMode(PolygonMode.FILL)
                .withColorTargetState(new ColorTargetState(Optional.empty(), ColorTargetState.WRITE_ALL))
                // reverse Z: the nearer triangle has the larger depth
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN, true))
                .withVertexBinding(0, VertexFormat.builder(0).addAttribute("GridUv", GpuFormat.RG32_FLOAT).build())
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .build();
        captureDepthPipeline = RenderPipeline.builder()
                .withLocation(Identifier.parse("framegen:pipeline/capture_depth"))
                .withVertexShader(Identifier.parse("framegen:fullscreen"))
                .withFragmentShader(Identifier.parse("framegen:capture_depth"))
                .withBindGroupLayout(BindGroupLayout.builder()
                        .withUniform("MainDepth", UniformType.COMBINED_IMAGE_SAMPLER)
                        .build())
                .withCull(false)
                .withPolygonMode(PolygonMode.FILL)
                .withColorTargetState(new ColorTargetState(Optional.empty(), ColorTargetState.WRITE_ALL))
                .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, false))
                .withVertexBinding(0, VertexFormat.builder(0).addAttribute("Position", GpuFormat.RGB32_FLOAT).build())
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .build();
        linear = device.createSampler(AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE,
                FilterMode.LINEAR, FilterMode.LINEAR, 1, OptionalDouble.empty());
        nearest = device.createSampler(AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE,
                FilterMode.NEAREST, FilterMode.NEAREST, 1, OptionalDouble.empty());
    }

    private void allocateHistory(GpuDevice device, RenderTarget target, int w, int h) {
        releaseHistory();
        int usage = GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_RENDER_ATTACHMENT;
        historyColor = device.createTexture("framegen_history_color", usage, target.getColorTexture().getFormat(), w, h, 1, 1);
        // depth is kept as an R32 colour image, written by a shader pass (a depth-to-depth copy isn't guaranteed)
        historyDepth = device.createTexture("framegen_history_depth", usage, GpuFormat.R32_FLOAT, w, h, 1, 1);
        historyColorView = device.createTextureView(historyColor);
        historyDepthView = device.createTextureView(historyDepth);
        width = w;
        height = h;
        warpLayout = RenderPassLayout.simple("FrameGen warp", target.getColorTexture().getFormat(), target.getDepthTexture().getFormat());
        depthLayout = RenderPassLayout.simple("FrameGen history depth", GpuFormat.R32_FLOAT);
    }

    private void releaseHistory() {
        if (historyColorView != null) historyColorView.close();
        if (historyDepthView != null) historyDepthView.close();
        if (historyColor != null) historyColor.close();
        if (historyDepth != null) historyDepth.close();
        historyColorView = historyDepthView = null;
        historyColor = historyDepth = null;
    }

    /** The grid: two triangles per cell, as texture coordinates; rebuilt when the size or step changes. */
    private void ensureGrid(int step) {
        if (grid != null && gridW == width && gridH == height && gridStepPx == step) return;
        if (grid != null) {
            GpuBuffer old = grid;
            RenderSystem.queueFencedTask(old::close);
            grid = null;
        }
        int gx = Math.max(1, (width + step - 1) / step);
        int gy = Math.max(1, (height + step - 1) / step);
        int vertices = gx * gy * 6;
        ByteBuffer data = MemoryUtil.memAlloc(vertices * 8);
        try {
            float[][] corner = {{0, 0}, {1, 0}, {0, 1}, {1, 0}, {1, 1}, {0, 1}};
            for (int y = 0; y < gy; y++) {
                for (int x = 0; x < gx; x++) {
                    for (float[] c : corner) {
                        data.putFloat(Math.min(1f, (x + c[0]) / gx)).putFloat(Math.min(1f, (y + c[1]) / gy));
                    }
                }
            }
            data.flip();
            grid = RenderSystem.getDevice().createBuffer(() -> "FrameGen warp grid", GpuBuffer.USAGE_VERTEX, data);
        } finally {
            MemoryUtil.memFree(data);
        }
        gridW = width;
        gridH = height;
        gridStepPx = step;
        gridVertices = vertices;
    }

    public void dispose() {
        releaseHistory();
        if (grid != null) {
            GpuBuffer old = grid;
            RenderSystem.queueFencedTask(old::close);
            grid = null;
        }
        broken = false;
    }

    // ------------------------------------------------------------------ passes

    /** Copies the main target's colour and depth (world drawn, hand not yet) into the history. */
    public void capture(RenderTarget source) {
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        encoder.copyTextureToTexture(source.getColorTexture(), historyColor, 0, 0, 0, 0, 0, width, height);
        GpuBufferSlice quad;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            quad = encoder.transientMemory().uploadGpu(quad(stack), 16, GpuBuffer.USAGE_VERTEX);
        }
        try (RenderPass pass = encoder.createRenderPass(() -> "FrameGen history depth", depthLayout, historyDepthView, Optional.empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(captureDepthPipeline, pass.activeSubpass()));
            pass.setUniform("MainDepth", source.getDepthTextureView(), nearest);
            pass.setVertexBuffer(0, quad);
            pass.draw(6, 1, 0, 0);
        }
    }

    private static ByteBuffer quad(MemoryStack stack) {
        ByteBuffer vb = stack.malloc(6 * 3 * 4);
        float[][] q = {{-1, -1}, {1, -1}, {1, 1}, {-1, -1}, {1, 1}, {-1, 1}};
        for (float[] v : q) vb.putFloat(v[0]).putFloat(v[1]).putFloat(0f);
        vb.flip();
        return vb;
    }

    /**
     * Draws a synthesised frame into the main target (colour and depth).
     *
     * @param deltaX capturedCameraPos - currentCameraPos, world space
     */
    public void warp(RenderTarget target,
                     Matrix4f prevViewProjection, Matrix4f prevInvViewProjection,
                     Matrix4f viewProjection, Matrix4f invViewProjection,
                     float deltaX, float deltaY, float deltaZ,
                     int gridStep, float edgeThreshold, float sharpen,
                     boolean passthrough, boolean tint, boolean debugDepth,
                     float[] selfBox, float selfMoveX, float selfMoveY, float selfMoveZ) {
        long t0 = System.nanoTime();
        GpuDevice device = RenderSystem.getDevice();
        CommandEncoder encoder = device.createCommandEncoder();
        GpuTextureView color = target.getColorTextureView();
        GpuTextureView depth = target.getDepthTextureView();
        boolean gridPass = !(passthrough && !debugDepth);
        if (gridPass) ensureGrid(Math.max(1, gridStep));

        GpuBufferSlice uniforms, quad;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer ub = stack.calloc(352);
            prevInvViewProjection.get(0, ub);
            viewProjection.get(64, ub);
            invViewProjection.get(128, ub);
            prevViewProjection.get(192, ub);
            ub.putFloat(256, deltaX).putFloat(260, deltaY).putFloat(264, deltaZ).putFloat(268, edgeThreshold);
            ub.putFloat(272, sharpen).putFloat(276, passthrough && !debugDepth ? 1f : 0f)
                    .putFloat(280, tint ? 0.35f : 0f).putFloat(284, debugDepth ? 1f : 0f);
            float gx = Math.max(1, (width + gridStep - 1) / Math.max(1, gridStep));
            float gy = Math.max(1, (height + gridStep - 1) / Math.max(1, gridStep));
            ub.putFloat(288, 1f / width).putFloat(292, 1f / height).putFloat(296, 1f / gx).putFloat(300, 1f / gy);
            // your own player's box at the captured frame, and how far it moved since (its pixels move with it)
            if (selfBox != null) {
                ub.putFloat(304, selfBox[0]).putFloat(308, selfBox[1]).putFloat(312, selfBox[2]).putFloat(316, 1f);
                ub.putFloat(320, selfBox[3]).putFloat(324, selfBox[4]).putFloat(328, selfBox[5]);
                ub.putFloat(336, selfMoveX).putFloat(340, selfMoveY).putFloat(344, selfMoveZ);
            }
            uniforms = encoder.transientMemory().uploadGpu(ub, 256, GpuBuffer.USAGE_UNIFORM);
            quad = encoder.transientMemory().uploadGpu(quad(stack), 16, GpuBuffer.USAGE_VERTEX);
        }

        // Pass 1 -- rotation-only background: fills every pixel, no depth. Also clears the main depth to far (reverse
        // Z: 0) for the grid pass, and leaves it valid for what follows (hand, post effects).
        try (RenderPass pass = encoder.createRenderPass(() -> "FrameGen background", warpLayout, color, Optional.empty(),
                depth, OptionalDouble.of(0.0))) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(backgroundPipeline, pass.activeSubpass()));
            pass.setUniform("HistColor", historyColorView, linear);
            pass.setUniform("HistDepth", historyDepthView, nearest);
            pass.setUniform("WarpUniforms", uniforms);
            pass.setVertexBuffer(0, quad);
            pass.draw(6, 1, 0, 0);
            // Pass 2 -- parallax-correct grid warp, depth tested against itself. A pixel-exact passthrough (camera
            // didn't move) needs none of it.
            if (gridPass) {
                pass.setPipeline(RenderSystem.getCompiledPipeline(warpPipeline, pass.activeSubpass()));
                pass.setUniform("HistColor", historyColorView, linear);
                pass.setUniform("HistDepth", historyDepthView, nearest);
                pass.setUniform("WarpUniforms", uniforms);
                pass.setVertexBuffer(0, grid.slice());
                pass.draw(gridVertices, 1, 0, 0);
            }
        }
        lastWarpMillis = (System.nanoTime() - t0) / 1_000_000.0; // CPU submit time (GPU time not measured yet)
    }

    /** @return milliseconds spent submitting the last warp, or -1 if unknown. */
    public double getLastWarpMillis() {
        return lastWarpMillis;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }
}
