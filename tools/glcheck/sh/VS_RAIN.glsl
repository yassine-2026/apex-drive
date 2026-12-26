#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec2 aUV;
layout(location = 2) in vec4 aCol;
uniform mat4 uProj, uView;
uniform vec3 uWind;
out vec2 vUV; out vec4 vCol; out vec3 vW;
void main() {
  vUV = aUV; vCol = aCol; vW = aPos;
  gl_Position = uProj * uView * vec4(aPos + uWind * aUV.y * 0.04, 1.0);
}
