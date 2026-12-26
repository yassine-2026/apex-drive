in vec2 vUV; in vec4 vCol; in vec3 vW;
uniform float uSoft;
out vec4 oc;
void main() {
  vec2 d = vUV * 2.0 - 1.0;
  float r2 = dot(d, d);
  if (r2 > 1.0) discard;
  float mask = pow(1.0 - r2, mix(2.2, 3.4, uSoft));
  // تفتيت الحواف بضجيج لتبدو سحابة لا قرصاً
  mask *= 0.72 + 0.55 * fbm5(vUV * 4.0 + vW.xz * 0.6 - uTime * 0.15);
  float a = clamp(vCol.a * mask, 0.0, 1.0);
  if (a < 0.004) discard;
  vec3 c = vCol.rgb * (uSunC * 0.22 + uSkyC * 0.9 + iblDiff(vec3(0.0, 1.0, 0.0)) * 0.35);
  c = applyHaze(c, vW);
  oc = vec4(c, a);
}
