#version 300 es
layout(location = 0) in vec2 aXZ;
uniform mat4 uProj, uView;
out vec3 vW;
void main() {
  vec3 w = vec3(aXZ.x, 0.0, aXZ.y);
  vW = w;
  gl_Position = uProj * uView * vec4(w, 1.0);
}
