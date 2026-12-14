#version 330
#extension GL_ARB_separate_shader_objects : require
// FrameGen depth-aware forward warp (ported from Screamix's FrameGen, LGPL-3.0-or-later).
// A grid of vertices covers the screen; each reads the history depth, un-projects to a camera-relative position, is
// shifted by the camera translation since the captured frame and re-projected with the current view-projection.
// Depth testing between the triangles resolves occlusion. Vertices on a depth discontinuity are flagged and their
// triangles dropped (the background layer shows through) instead of smearing across silhouettes.

uniform sampler2D HistDepth;

layout(std140) uniform WarpUniforms {
    mat4 uPrevInvVP;
    mat4 uNewVP;
    mat4 uNewInvVP;
    mat4 uPrevVP;
    vec4 uDelta;
    vec4 uParams;
    vec4 uTexel;
    vec4 uBoxMin;
    vec4 uBoxMax;
    vec4 uSelfMove;
};

// grid point in texture space (0..1); one vertex buffer per resolution and grid step
layout(location = 0) in vec2 GridUv;

layout(location = 0) out vec2 vUv;
layout(location = 1) out float vEdge;

const float SKY = 1.0e-6;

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
    vec2 uv = GridUv;
    vec2 GridStep = uTexel.zw; // one grid cell in texture space (neighbours for the silhouette test)
    vUv = uv;
    // keep the far plane finite (infinite reverse-Z projection: depth 0 is at infinity)
    float d = max(textureLod(HistDepth, uv, 0.0).r, SKY);
    vec3 pos = unprojectPrev(uv, d);
    float z = length(pos);

    float dR = max(textureLod(HistDepth, min(uv + vec2(GridStep.x, 0.0), vec2(1.0)), 0.0).r, SKY);
    float dU = max(textureLod(HistDepth, min(uv + vec2(0.0, GridStep.y), vec2(1.0)), 0.0).r, SKY);
    float zR = length(unprojectPrev(min(uv + vec2(GridStep.x, 0.0), vec2(1.0)), dR));
    float zU = length(unprojectPrev(min(uv + vec2(0.0, GridStep.y), vec2(1.0)), dU));
    float rel = max(abs(z - zR), abs(z - zU)) / max(z, 0.001);
    vEdge = rel > uDelta.w ? 1.0 : 0.0;

    // sky has no meaningful parallax; translating it only amplifies float error far out
    vec3 world = d > SKY ? movedNow(pos) : pos;
    gl_Position = uNewVP * vec4(world, 1.0);
}
