#version 330
// needed for "layout(location = 0)" in Minecraft 26.x shaders
#extension GL_ARB_separate_shader_objects : require
// FrameGen (Quasar MC port): a quad over the whole screen. vUv = texture coordinate of this pixel in a target of the
// same size (Minecraft 26.4 Vulkan: no viewport flip, so uv = ndc * 0.5 + 0.5 in both axes).

layout(location = 0) in vec3 Position;

layout(location = 0) out vec2 vUv;

void main() {
    vUv = Position.xy * 0.5 + 0.5;
    gl_Position = vec4(Position.xy, 0.0, 1.0);
}
