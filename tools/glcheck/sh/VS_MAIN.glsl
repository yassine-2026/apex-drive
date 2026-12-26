#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNrm;
layout(location = 2) in vec3 aCol;
uniform mat4 uProj, uView, uModel;
uniform mat3 uNrmM;
out vec3 vN; out vec3 vW; out vec3 vCol;
void main() {
  vec4 w = uModel * vec4(aPos, 1.0);
  vW = w.xyz; vN = uNrmM * aNrm; vCol = aCol;
  gl_Position = uProj * uView * w;
}
