#version 330
#extension GL_ARB_separate_shader_objects : require
// FrameGen: copies the main depth (reverse Z, 0 = far) into an R32 colour texture, pixel for pixel.

uniform sampler2D MainDepth;

layout(location = 0) in vec2 vUv;

layout(location = 0) out vec4 fragColor;

void main() {
    fragColor = vec4(texelFetch(MainDepth, ivec2(gl_FragCoord.xy), 0).r, 0.0, 0.0, 1.0);
}
