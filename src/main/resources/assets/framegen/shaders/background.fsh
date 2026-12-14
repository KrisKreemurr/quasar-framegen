#version 330
#extension GL_ARB_separate_shader_objects : require
// FrameGen background layer (ported from Screamix's FrameGen, LGPL-3.0-or-later).
// Reprojects the history image assuming the camera only rotated: depth independent, so it covers every pixel with no
// holes. Drawn first without depth, so the grid pass can overwrite it; disoccluded regions show this instead of black.
//
// Minecraft 26.4: reverse Z with a [0, 1] clip range (depth 0 = far, NDC z = depth), positions camera-relative.

uniform sampler2D HistColor;
uniform sampler2D HistDepth;

layout(std140) uniform WarpUniforms {
    mat4 uPrevInvVP;   // previous clip -> previous camera-relative world
    mat4 uNewVP;       // current camera-relative world -> current clip
    mat4 uNewInvVP;    // current clip -> current camera-relative world
    mat4 uPrevVP;      // previous camera-relative world -> previous clip
    vec4 uDelta;       // xyz: previous camera position - current camera position; w: silhouette threshold
    vec4 uParams;      // x: sharpen, y: passthrough, z: tint, w: debug depth
    vec4 uTexel;       // xy: 1 / size; zw: one grid cell in texture space
    vec4 uBoxMin;      // your own player's box at the captured frame (camera-relative, padded); w: 1 = use it
    vec4 uBoxMax;      // xyz: box max; w unused
    vec4 uSelfMove;    // xyz: how far your player moved since the captured frame
};

layout(location = 0) in vec2 vUv;

layout(location = 0) out vec4 fragColor;

const float SKY = 1.0e-6;

// Turning exposes a strip the captured frame never covered. Mirror once, then clamp: clamping alone streaks the
// border row across it, and a periodic wrap pulls in unrelated content as repeating bands.
vec2 edgeSample(vec2 uv) {
    vec2 m = abs(uv);
    m = mix(m, 2.0 - m, step(1.0, m));
    return clamp(m, 0.0, 1.0);
}

vec3 unprojectPrev(vec2 uv, float d) {
    vec4 p = uPrevInvVP * vec4(uv * 2.0 - 1.0, d, 1.0);
    return p.xyz / p.w;
}

// Where a captured (previous camera-relative) point is now, in current camera-relative space. The world stays where
// it was; points on your own player (inside its padded box) moved with you since the captured frame.
vec3 movedNow(vec3 prevRel) {
    vec3 p = prevRel + uDelta.xyz;
    if (uBoxMin.w > 0.5 && all(greaterThanEqual(prevRel, uBoxMin.xyz)) && all(lessThanEqual(prevRel, uBoxMax.xyz))) {
        p += uSelfMove.xyz;
    }
    return p;
}

void main() {
    if (uParams.w > 0.5) {
        // diagnostic: captured depth; red = nothing written there (still at the far clear)
        float d = textureLod(HistDepth, vUv, 0.0).r;
        fragColor = d <= SKY ? vec4(1.0, 0.0, 0.0, 1.0) : vec4(vec3(pow(d, 0.15)), 1.0);
        return;
    }
    if (uParams.y > 0.5) {
        // camera didn't move at all: the previous frame is already right, hand it back untouched (no resampling blur)
        fragColor = vec4(texture(HistColor, vUv).rgb, 1.0);
        return;
    }

    // this pixel's view direction now (camera-relative, so any depth gives a point along the ray)
    vec4 p = uNewInvVP * vec4(vUv * 2.0 - 1.0, 0.5, 1.0);
    vec3 dir = normalize(p.xyz / p.w);
    vec4 clip = uPrevVP * vec4(dir * 1024.0, 1.0);
    vec2 uv = clip.w > 0.0001 ? (clip.xy / clip.w) * 0.5 + 0.5 : vUv;
    uv = edgeSample(uv);

    // Refine for parallax (things close by, e.g. a player in third person): un-project where we landed, shift by the
    // camera translation, see where that point belongs now. Two steps converge on any continuous surface.
    for (int i = 0; i < 2; i++) {
        float d = textureLod(HistDepth, uv, 0.0).r;
        if (d <= SKY) break; // sky has no parallax
        vec4 landedClip = uNewVP * vec4(movedNow(unprojectPrev(uv, d)), 1.0);
        if (landedClip.w <= 0.0001) break;
        vec2 landed = (landedClip.xy / landedClip.w) * 0.5 + 0.5;
        uv = edgeSample(uv + (vUv - landed));
    }

    fragColor = vec4(texture(HistColor, uv).rgb, 1.0);
}
