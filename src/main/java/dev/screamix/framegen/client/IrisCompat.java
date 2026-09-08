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

import dev.screamix.framegen.FrameGen;

import java.lang.reflect.Method;

/**
 * Reflective bridge to Iris / Oculus.
 *
 * Deliberately reflection-only: the mod must build and run with no shader mod
 * present, and Iris moved its package once already (net.coderbot -> net.irisshaders).
 * Everything here degrades to "no shader pack" if anything is missing.
 */
public final class IrisCompat {

    private static final String[] API_CLASSES = {
            "net.irisshaders.iris.api.v0.IrisApi",
            "net.coderbot.iris.api.v0.IrisApi"
    };

    private static boolean resolved;
    private static Object apiInstance;
    private static Method isShaderPackInUse;
    private static boolean loggedFailure;

    private IrisCompat() {}

    private static void resolve() {
        if (resolved) return;
        resolved = true;
        for (String className : API_CLASSES) {
            try {
                Class<?> api = Class.forName(className);
                Object instance = api.getMethod("getInstance").invoke(null);
                Method method = api.getMethod("isShaderPackInUse");
                if (instance != null) {
                    apiInstance = instance;
                    isShaderPackInUse = method;
                    FrameGen.LOGGER.info("FrameGen: shader mod detected via {}", className);
                    return;
                }
            } catch (ClassNotFoundException ignored) {
                // Expected when no shader mod is installed.
            } catch (Throwable t) {
                FrameGen.LOGGER.warn("FrameGen: found {} but could not use it", className, t);
            }
        }
    }

    /** @return true if a shader mod is installed and exposes its API. */
    public static boolean isShaderModPresent() {
        resolve();
        return isShaderPackInUse != null;
    }

    /** @return true if a shader pack is currently loaded and rendering. */
    public static boolean isShaderPackActive() {
        resolve();
        if (isShaderPackInUse == null) return false;
        try {
            return (Boolean) isShaderPackInUse.invoke(apiInstance);
        } catch (Throwable t) {
            if (!loggedFailure) {
                loggedFailure = true;
                FrameGen.LOGGER.warn("FrameGen: shader API call failed, assuming no shader pack", t);
            }
            return false;
        }
    }
}
