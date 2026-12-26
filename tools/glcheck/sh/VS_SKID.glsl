#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec2 aUV;
layout(location = 2) in float aA;
uniform mat4 uProj, uView;
out vec2 vUV; out float vA;
void main() {
  vUV = aUV; vA = aA;
  gl_Position = uProj * uView * vec4(aPos, 1.0);
}
