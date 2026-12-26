in vec2 vUV;
uniform sampler2D uDepth;
uniform sampler2D uColor;
uniform vec3 uSunScreen;   // xy = موضع الشمس (0..1)، z = الشدة
uniform vec2 uTexel;
out vec4 oc;
void main() {
  vec2 dir = (uSunScreen.xy - vUV) / 26.0;
  vec2 uv = vUV;
  vec3 sum = vec3(0.0);
  float wsum = 0.0;
  for (int i = 0; i < 26; i++) {
    uv += dir;
    if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) break;
    float d = texture(uDepth, uv).r;
    // السماء فقط تُنتج أشعة
    float isSky = smoothstep(0.9993, 1.0, d);
    vec3 c = texture(uColor, uv).rgb;
    float w = isSky * (0.35 + 0.65 * pow(1.0 - float(i) / 26.0, 1.6));
    sum += min(c, vec3(6.0)) * w;
    wsum += w;
  }
  vec3 shafts = wsum > 0.001 ? sum / wsum : vec3(0.0);
  oc = vec4(shafts * uSunScreen.z, 1.0);
}
