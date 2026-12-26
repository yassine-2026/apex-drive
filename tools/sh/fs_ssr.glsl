in vec2 vUV;
uniform sampler2D uColor;
uniform sampler2D uDepth;
uniform sampler2D uGBuf;
uniform mat4 uProj;
uniform mat4 uInvProj;
uniform vec2 uTexel;
uniform float uMaxDist;
out vec4 oc;

vec3 viewPos(vec2 uv, float d) {
  vec4 p = vec4(uv * 2.0 - 1.0, d * 2.0 - 1.0, 1.0);
  vec4 v = uInvProj * p;
  return v.xyz / v.w;
}
void main() {
  float d = texture(uDepth, vUV).r;
  if (d >= 0.9999) { oc = vec4(0.0); return; }
  vec4 g = texture(uGBuf, vUV);
  vec3 N = normalize(g.xyz * 2.0 - 1.0);
  float packv = g.a * 5.0;
  float matID = floor(packv);
  float rgh = fract(packv);
  // فقط المواد العاكسة: ماء (4)، أسفلت (1)، طلاء (0)
  if (!(matID > 3.5 || matID < 1.5)) { oc = vec4(0.0); return; }
  vec3 P = viewPos(vUV, d);
  vec3 V = normalize(P);
  vec3 R = refract(-V, N, 0.75);
  if (length(R) < 0.001) R = reflect(-V, N);
  R = normalize(mix(R, reflect(-V, N), 0.65));
  float stepLen = uMaxDist / 18.0;
  vec3 pos = P + N * 0.05;
  float hit = 0.0;
  vec2 hitUV = vec2(0.0);
  for (int i = 0; i < 18; i++) {
    pos += R * stepLen;
    vec4 cp = uProj * vec4(pos, 1.0);
    if (cp.w <= 0.0) break;
    vec2 suv = (cp.xy / cp.w) * 0.5 + 0.5;
    if (suv.x < 0.0 || suv.x > 1.0 || suv.y < 0.0 || suv.y > 1.0) break;
    float sd = texture(uDepth, suv).r;
    vec3 spv = viewPos(suv, sd);
    if (spv.z > pos.z + 0.02 && spv.z < pos.z + 1.4) { hit = 1.0; hitUV = suv; break; }
  }
  if (hit < 0.5) { oc = vec4(0.0); return; }
  vec3 refl = texture(uColor, hitUV).rgb;
  vec2 edge = smoothstep(0.0, 0.12, hitUV) * smoothstep(1.0, 0.88, hitUV);
  float fade = clamp(1.0 - length(P) / 260.0, 0.0, 1.0);
  float conf = edge.x * edge.y * fade * (1.0 - rgh) * (matID > 3.5 ? 1.0 : 0.55);
  oc = vec4(refl, clamp(conf, 0.0, 1.0));
}
