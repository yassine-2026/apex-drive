in vec2 vUV; in vec4 vCol; in vec3 vW;
out vec4 oc;
void main() {
  float x = abs(vUV.x * 2.0 - 1.0);
  float taper = 1.0 - abs(vUV.y * 2.0 - 1.0);
  float a = vCol.a * smoothstep(1.0, 0.0, x) * smoothstep(0.0, 0.35, taper);
  if (a < 0.01) discard;
  vec3 c = vec3(0.72, 0.78, 0.86) * (uSunC * 0.10 + uSkyC * 1.5);
  oc = vec4(c, a);
}
