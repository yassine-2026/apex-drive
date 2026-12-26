in vec2 vUV;
uniform sampler2D uCur;
uniform sampler2D uHist;
uniform sampler2D uDepth;
uniform mat4 uInvVP;
uniform mat4 uPrevVP;
uniform vec2 uJitter;
uniform float uBlend;
uniform float uReset;
out vec4 oc;

vec3 reproject(vec2 uv) {
  float d = texture(uDepth, uv).r;
  vec4 p = vec4(uv * 2.0 - 1.0, d * 2.0 - 1.0, 1.0);
  vec4 w = uInvVP * p;
  w /= w.w;
  vec4 pc = uPrevVP * w;
  return vec3((pc.xy / max(pc.w, 0.0001)) * 0.5 + 0.5, clamp(pc.w, 0.0, 1.0));
}
void main() {
  vec3 cur = texture(uCur, vUV).rgb;
  if (uReset > 0.5) { oc = vec4(cur, 1.0); return; }
  vec3 pr = reproject(vUV);
  if (pr.x < 0.0 || pr.x > 1.0 || pr.y < 0.0 || pr.y > 1.0) { oc = vec4(cur, 1.0); return; }
  vec3 hist = texture(uHist, pr.xy).rgb;
  // حدّ الجوار لمنع الظلال الشبحية
  vec3 mn = cur, mx = cur;
  for (int y = -1; y <= 1; y++) {
    for (int x = -1; x <= 1; x++) {
      vec3 s = texture(uCur, vUV + vec2(x, y) * 0.0012).rgb;
      mn = min(mn, s); mx = max(mx, s);
    }
  }
  hist = clamp(hist, mn - 0.02, mx + 0.02);
  // وزن أقل عند الحركة السريعة
  float vel = length((pr.xy - vUV) * vec2(1280.0, 720.0));
  float w = clamp(uBlend / (1.0 + vel * 0.06), 0.05, 0.92);
  oc = vec4(mix(cur, hist, w), 1.0);
}
