in vec2 vUV;
uniform sampler2D uColor;
uniform sampler2D uAO;
uniform sampler2D uSSR;
uniform float uAOStrength;
uniform float uSSRStrength;
out vec4 oc;
void main() {
  vec3 c = texture(uColor, vUV).rgb;
  float ao = texture(uAO, vUV).r;
  ao = mix(1.0, ao, uAOStrength);
  vec4 s = texture(uSSR, vUV);
  // ‏SSR يضاف فوق الانعكاس البيئي بنسبة الثقة
  c = c * ao + s.rgb * s.a * uSSRStrength;
  oc = vec4(c, 1.0);
}
