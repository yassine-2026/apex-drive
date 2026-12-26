#version 300 es
layout(location = 0) in vec2 aPos;
uniform mat4 uInvVP;
out vec3 vDir;
void main() {
  vec4 p = uInvVP * vec4(aPos, 1.0, 1.0);
  vDir = p.xyz / p.w;
  gl_Position = vec4(aPos, 0.9999, 1.0);
}
