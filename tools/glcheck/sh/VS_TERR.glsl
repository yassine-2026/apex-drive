#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNrm;
layout(location = 2) in float aShade;
layout(location = 3) in vec2 aUV;
uniform mat4 uProj, uView;
out vec3 vN; out vec3 vW; out vec2 vUV; out float vSh;
void main() {
  vec4 w = vec4(aPos, 1.0);
  vW = w.xyz; vN = aNrm; vUV = aUV; vSh = aShade;
  gl_Position = uProj * uView * w;
}
