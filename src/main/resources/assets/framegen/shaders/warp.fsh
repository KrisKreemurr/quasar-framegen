#version 330
#extension GL_ARB_separate_shader_objects : require
// FrameGen warp fragment (ported from Screamix's FrameGen, LGPL-3.0-or-later).

uniform sampler2D HistColor;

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

layout(location = 0) in vec2 vUv;
layout(location = 1) in float vEdge;

layout(location = 0) out vec4 fragColor;

void main() {
    if (uParams.w > 0.5) discard;
    if (vEdge > 0.02) discard;
    vec3 c = texture(HistColor, vUv).rgb;
    // reprojection lands between texels and bilinear filtering softens the frame; an unsharp mask puts the hard
    // Minecraft texture edges back
    float sharpen = uParams.x;
    if (sharpen > 0.0) {
        vec3 blur = texture(HistColor, vUv + vec2(uTexel.x, 0.0)).rgb
                  + texture(HistColor, vUv - vec2(uTexel.x, 0.0)).rgb
                  + texture(HistColor, vUv + vec2(0.0, uTexel.y)).rgb
                  + texture(HistColor, vUv - vec2(0.0, uTexel.y)).rgb;
        c = clamp(c + (c - blur * 0.25) * sharpen, 0.0, 1.0);
    }
    fragColor = vec4(mix(c, vec3(1.0, 0.35, 0.35), uParams.z), 1.0);
}
