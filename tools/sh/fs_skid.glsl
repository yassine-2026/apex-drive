in vec2 vUV; in float vA;
out vec4 oc;
void main() {
  float across = abs(vUV.y * 2.0 - 1.0);
  float edge = smoothstep(1.0, 0.35, across);
  float grain = 0.82 + 0.18 * vn(vUV * vec2(140.0, 24.0));
  float a = vA * edge * grain;
  if (a < 0.01) discard;
  vec3 c = vec3(0.045, 0.043, 0.040) * (0.9 + 0.2 * grain);
  oc = vec4(c, a);
}
