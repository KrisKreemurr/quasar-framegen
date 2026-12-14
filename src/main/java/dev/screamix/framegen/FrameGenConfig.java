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
package dev.screamix.framegen;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Config values are mirrored into plain static fields.
 *
 * The screen mutates the fields directly so changes take effect on the very
 * next frame, and writes them back to disk once, when the screen closes. That
 * keeps us independent of whatever caching {@link ModConfigSpec.ConfigValue}
 * does internally, and avoids a file write on every slider pixel.
 */
public final class FrameGenConfig {

    /** Highest allowed value of {@link #generatedPerReal()} -- 7 synthesised frames = 8x. */
    // Quasar MC: up to 20x (19 generated per real frame), to see what is possible; was 7 (8x)
    public static final int MAX_GENERATED_PER_REAL = 19;

    public enum ShaderMode {
        /** Stand down whenever a shader pack is active. The safe default. */
        DISABLE,
        /** Run anyway. Experimental: Iris owns the same render path we cancel. */
        EXPERIMENTAL;

        public ShaderMode next() {
            return this == DISABLE ? EXPERIMENTAL : DISABLE;
        }

        public String translationKey() {
            return this == DISABLE ? "framegen.shaders.disable" : "framegen.shaders.experimental";
        }
    }

    public static final ModConfigSpec SPEC;

    private static final ModConfigSpec.BooleanValue ENABLED;
    private static final ModConfigSpec.IntValue GENERATED_PER_REAL;
    private static final ModConfigSpec.BooleanValue PAUSE_WITH_SCREEN;
    private static final ModConfigSpec.DoubleValue MAX_CAMERA_JUMP;
    private static final ModConfigSpec.EnumValue<ShaderMode> SHADER_MODE;
    private static final ModConfigSpec.BooleanValue KEEP_CHUNK_STREAMING;
    private static final ModConfigSpec.BooleanValue CACHE_HUD;
    private static final ModConfigSpec.DoubleValue PAUSE_ABOVE_SPEED;
    private static final ModConfigSpec.DoubleValue MAX_CAMERA_TURN;
    private static final ModConfigSpec.IntValue GRID_STEP;
    private static final ModConfigSpec.DoubleValue EDGE_THRESHOLD;
    private static final ModConfigSpec.DoubleValue SCREEN_LOCK;
    private static final ModConfigSpec.DoubleValue SHARPNESS;
    private static final ModConfigSpec.BooleanValue SHOW_OVERLAY;
    private static final ModConfigSpec.BooleanValue DEBUG_TINT;
    private static final ModConfigSpec.BooleanValue DEBUG_DEPTH;
    private static final ModConfigSpec.BooleanValue DIAGNOSTICS;

    // Live values.
    private static boolean mirrored;
    private static boolean enabled = true;
    private static int generatedPerReal = 1;
    private static boolean pauseWithScreen = true;
    private static double maxCameraJump = 4.0D;
    private static ShaderMode shaderMode = ShaderMode.EXPERIMENTAL;
    private static boolean keepChunkStreaming = true;
    private static boolean cacheHud = true;
    private static double pauseAboveSpeed = 0.0D;
    private static double maxCameraTurn = 4.0D;
    private static int gridStep = 3;
    private static double edgeThreshold = 0.15D;
    private static double screenLockDistance = 0.8D;
    private static double sharpness = 0.30D;
    private static boolean showOverlay = true;
    private static boolean debugTint = false;
    private static boolean debugDepth = false;
    private static boolean diagnostics = false;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();

        builder.comment("Frame generation behaviour").push("general");
        ENABLED = builder
                .comment("Master switch. Also toggled in game with the FrameGen key (F9 by default).")
                .define("enabled", false);
        GENERATED_PER_REAL = builder
                .comment("Synthesised frames allowed after each real frame.",
                        "1 = ~2x presented frames, 3 = ~4x, 7 = ~8x.",
                        "Above 3 the world updates so much slower than the camera that motion starts",
                        "to read as stutter, and chunks load proportionally slower.")
                .defineInRange("generatedFramesPerRealFrame", 1, 1, MAX_GENERATED_PER_REAL);
        PAUSE_WITH_SCREEN = builder
                .comment("Render every frame for real while a screen (inventory, menu) is open.")
                .define("disableWhileScreenOpen", true);
        MAX_CAMERA_JUMP = builder
                .comment("Blocks of camera movement in one frame above which the history is thrown away.",
                        "Catches teleports, dimension changes and camera snaps.")
                .defineInRange("maxCameraJumpBlocks", 4.0D, 0.5D, 64.0D);
        SHADER_MODE = builder
                .comment("What to do while an Iris/Oculus shader pack is active.",
                        "DISABLE      - stand down, render every frame normally. Safe.",
                        "EXPERIMENTAL - keep generating. Iris drives the same render path we cancel,",
                        "               so expect anything from mild artefacts to a black world.")
                .defineEnum("shaderMode", ShaderMode.EXPERIMENTAL);
        KEEP_CHUNK_STREAMING = builder
                .comment("Keep uploading and scheduling chunk meshes on synthesised frames.",
                        "Vanilla does this from inside the world render we cancel, so without it",
                        "chunk streaming only advances on real frames. Synthesised frames are cheap,",
                        "so with this on the world actually loads slightly FASTER than with frame",
                        "generation off -- there are simply more frames per second doing the work.")
                .define("keepChunkStreamingOnGeneratedFrames", true);
        CACHE_HUD = builder
                .comment("Render the HUD once per real frame into an off-screen layer and blit that",
                        "layer on synthesised frames. On a heavy modpack the HUD costs several",
                        "milliseconds -- far more than the reprojection itself -- so this is usually",
                        "the single biggest win available.",
                        "Caveat: the layer is composited with straight alpha, so partially",
                        "transparent HUD elements (chat background, vignette, damage flash) can look",
                        "slightly different from a direct render. Turn it off if that bothers you.")
                .define("cacheHud", true);
        PAUSE_ABOVE_SPEED = builder
                .comment("Stop generating while the camera moves faster than this, in blocks/second.",
                        "Translation is where reprojection artefacts live and where chunk loading",
                        "matters most, so this hands the whole frame budget back to the real renderer",
                        "exactly while you are travelling. 0 disables it; 6 is roughly a sprint.")
                .defineInRange("pauseAboveSpeedBlocksPerSecond", 0.0D, 0.0D, 40.0D);
        MAX_CAMERA_TURN = builder
                .comment("Stop generating once the camera has turned more than this many degrees",
                        "since the captured frame. Rotation exposes a strip of screen the capture",
                        "never contained and nothing can fill it correctly, so this bounds how much",
                        "of the border gets invented. 0 disables it entirely; 4 is the shipped default,",
                        "and the single most effective control over smearing during fast turns.")
                .defineInRange("maxCameraTurnDegrees", 4.0D, 0.0D, 45.0D);
        builder.pop();

        builder.comment("Reprojection quality vs cost").push("quality");
        GRID_STEP = builder
                .comment("Spacing in pixels between warp grid vertices.",
                        "Lower = sharper parallax at depth edges and more vertex work. 2-4 is the useful range.")
                .defineInRange("warpGridStepPixels", 3, 1, 16);
        EDGE_THRESHOLD = builder
                .comment("Relative depth jump between neighbouring grid vertices that counts as a silhouette.",
                        "Triangles touching a silhouette are dropped instead of being smeared across it.",
                        "Lower = fewer smears but more holes filled by the background layer.")
                .defineInRange("silhouetteThreshold", 0.15D, 0.01D, 1.0D);
        SCREEN_LOCK = builder
                .comment("Distance in blocks below which geometry is treated as camera-locked and",
                        "left exactly where it is on screen instead of being reprojected.",
                        "This exists for shader packs: Iris renders the held item inside renderLevel,",
                        "so it ends up baked into the captured image and would otherwise slide around.",
                        "Only applied while a shader pack is active. Keep this BELOW the distance to",
                        "nearby world geometry -- above roughly 1.0 it starts pinning the ground",
                        "under your feet when you look down. 0 disables it.")
                .defineInRange("screenLockedDistanceBlocks", 0.8D, 0.0D, 8.0D);
        SHARPNESS = builder
                .comment("Unsharp mask applied to synthesised frames.",
                        "Reprojection samples between texels, so every generated frame comes out",
                        "slightly softer than a real one. 0 disables it; 0.3 roughly matches the",
                        "crispness of a real frame; above 0.6 edges start to ring.")
                .defineInRange("sharpness", 0.30D, 0.0D, 1.0D);
        builder.pop();

        builder.comment("Diagnostics").push("debug");
        SHOW_OVERLAY = builder
                .comment("Show the real / generated frame counter in the corner.")
                .define("showOverlay", true);
        DEBUG_TINT = builder
                .comment("Tint synthesised frames red so you can see exactly which frames are generated.")
                .define("tintGeneratedFrames", false);
        DEBUG_DEPTH = builder
                .comment("Replace generated frames with a view of the captured depth buffer.",
                        "Red means nothing was ever written to that pixel's depth. A fully red",
                        "screen means depth capture is not working and only rotation can be",
                        "reprojected correctly.")
                .define("showDepthBuffer", false);
        DIAGNOSTICS = builder
                .comment("Log the GPU state of the next few synthesised frames, then stop.",
                        "For chasing rendering bugs: framebuffer completeness, viewport, scissor box",
                        "and the GL error queue after every draw. Also switchable in game.")
                .define("logGlDiagnostics", false);
        builder.pop();

        SPEC = builder.build();
    }

    private FrameGenConfig() {}

    /** Puts every live value back to the shipped default. */
    public static void resetDefaults() {
        mirror();
        enabled = true;
        generatedPerReal = 1;
        pauseWithScreen = true;
        maxCameraJump = 4.0D;
        shaderMode = ShaderMode.EXPERIMENTAL;
        keepChunkStreaming = true;
        cacheHud = true;
        pauseAboveSpeed = 0.0D;
        maxCameraTurn = 4.0D;
        gridStep = 3;
        edgeThreshold = 0.15D;
        screenLockDistance = 0.8D;
        sharpness = 0.30D;
        showOverlay = true;
        debugTint = false;
        debugDepth = false;
        diagnostics = false;
    }

    private static void mirror() {
        if (mirrored || !SPEC.isLoaded()) return;
        enabled = ENABLED.get();
        generatedPerReal = GENERATED_PER_REAL.get();
        pauseWithScreen = PAUSE_WITH_SCREEN.get();
        maxCameraJump = MAX_CAMERA_JUMP.get();
        shaderMode = SHADER_MODE.get();
        keepChunkStreaming = KEEP_CHUNK_STREAMING.get();
        cacheHud = CACHE_HUD.get();
        pauseAboveSpeed = PAUSE_ABOVE_SPEED.get();
        maxCameraTurn = MAX_CAMERA_TURN.get();
        gridStep = GRID_STEP.get();
        edgeThreshold = EDGE_THRESHOLD.get();
        screenLockDistance = SCREEN_LOCK.get();
        sharpness = SHARPNESS.get();
        showOverlay = SHOW_OVERLAY.get();
        debugTint = DEBUG_TINT.get();
        debugDepth = DEBUG_DEPTH.get();
        diagnostics = DIAGNOSTICS.get();
        mirrored = true;
    }

    /** Writes the live values back to the config file. Called when the settings screen closes. */
    public static void flush() {
        if (!SPEC.isLoaded()) return;
        ENABLED.set(enabled);
        GENERATED_PER_REAL.set(generatedPerReal);
        PAUSE_WITH_SCREEN.set(pauseWithScreen);
        MAX_CAMERA_JUMP.set(maxCameraJump);
        SHADER_MODE.set(shaderMode);
        KEEP_CHUNK_STREAMING.set(keepChunkStreaming);
        CACHE_HUD.set(cacheHud);
        PAUSE_ABOVE_SPEED.set(pauseAboveSpeed);
        MAX_CAMERA_TURN.set(maxCameraTurn);
        GRID_STEP.set(gridStep);
        EDGE_THRESHOLD.set(edgeThreshold);
        SCREEN_LOCK.set(screenLockDistance);
        SHARPNESS.set(sharpness);
        SHOW_OVERLAY.set(showOverlay);
        DEBUG_TINT.set(debugTint);
        DEBUG_DEPTH.set(debugDepth);
        DIAGNOSTICS.set(diagnostics);
        SPEC.save();
    }

    public static boolean enabled() {
        mirror();
        return enabled;
    }

    public static void setEnabled(boolean value) {
        mirror();
        enabled = value;
    }

    public static int generatedPerReal() {
        mirror();
        return generatedPerReal;
    }

    public static void setGeneratedPerReal(int value) {
        mirror();
        generatedPerReal = Math.max(1, Math.min(MAX_GENERATED_PER_REAL, value));
    }

    /** Presented-frame multiplier, i.e. generatedPerReal + 1. */
    public static int multiplier() {
        return generatedPerReal() + 1;
    }

    public static boolean pauseWithScreen() {
        mirror();
        return pauseWithScreen;
    }

    public static double maxCameraJump() {
        mirror();
        return maxCameraJump;
    }

    public static ShaderMode shaderMode() {
        mirror();
        return shaderMode;
    }

    public static void setShaderMode(ShaderMode value) {
        mirror();
        shaderMode = value;
    }

    public static boolean keepChunkStreaming() {
        mirror();
        return keepChunkStreaming;
    }

    public static void setKeepChunkStreaming(boolean value) {
        mirror();
        keepChunkStreaming = value;
    }

    public static boolean cacheHud() {
        mirror();
        return cacheHud;
    }

    public static void setCacheHud(boolean value) {
        mirror();
        cacheHud = value;
    }

    public static double pauseAboveSpeed() {
        mirror();
        return pauseAboveSpeed;
    }

    public static void setPauseAboveSpeed(double value) {
        mirror();
        pauseAboveSpeed = Math.max(0.0D, Math.min(40.0D, value));
    }

    public static double maxCameraTurn() {
        mirror();
        return maxCameraTurn;
    }

    public static void setMaxCameraTurn(double value) {
        mirror();
        maxCameraTurn = Math.max(0.0D, Math.min(45.0D, value));
    }



    public static int gridStep() {
        mirror();
        return gridStep;
    }

    public static void setGridStep(int value) {
        mirror();
        gridStep = Math.max(1, Math.min(16, value));
    }

    public static double edgeThreshold() {
        mirror();
        return edgeThreshold;
    }

    public static void setEdgeThreshold(double value) {
        mirror();
        edgeThreshold = Math.max(0.01D, Math.min(1.0D, value));
    }

    public static double screenLockDistance() {
        mirror();
        return screenLockDistance;
    }

    public static void setScreenLockDistance(double value) {
        mirror();
        screenLockDistance = Math.max(0.0D, Math.min(8.0D, value));
    }

    public static double sharpness() {
        mirror();
        return sharpness;
    }

    public static void setSharpness(double value) {
        mirror();
        sharpness = Math.max(0.0D, Math.min(1.0D, value));
    }

    public static boolean debugDepth() {
        mirror();
        return debugDepth;
    }

    public static void setDebugDepth(boolean value) {
        mirror();
        debugDepth = value;
    }

    public static boolean showOverlay() {
        mirror();
        return showOverlay;
    }

    public static void setShowOverlay(boolean value) {
        mirror();
        showOverlay = value;
    }

    public static boolean debugTint() {
        mirror();
        return debugTint;
    }

    public static void setDebugTint(boolean value) {
        mirror();
        debugTint = value;
    }

    /**
     * Writes the GPU pipeline state of the next few synthesised frames to the
     * game log: bound framebuffer and whether it is complete, viewport, scissor
     * box, history textures, and the GL error queue after every draw. Off unless
     * someone is chasing a rendering bug, and it stops on its own after a few
     * frames so a forgotten switch cannot fill a log file.
     */
    public static boolean diagnostics() {
        mirror();
        return diagnostics;
    }

    public static void setDiagnostics(boolean value) {
        mirror();
        diagnostics = value;
    }
}
