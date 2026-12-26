in vec2 vUV;
uniform sampler2D uDepth;
uniform sampler2D uGBuf;
uniform mat4 uInvProj;
uniform mat4 uProj;
uniform vec2 uTexel;
uniform float uRadius;
out vec4 oc;

vec3 viewPos(vec2 uv, float d) {
  vec4 p = vec4(uv * 2.0 - 1.0, d * 2.0 - 1.0, 1.0);
  vec4 v = uInvProj * p;
  return v.xyz / v.w;
}
void main() {
  float d = texture(uDepth, vUV).r;
  if (d >= 0.9999) { oc = vec4(1.0); return; }
  vec3 P = viewPos(vUV, d);
  vec4 g = texture(uGBuf, vUV);
  vec3 N = normalize(g.xyz * 2.0 - 1.0);
  float ang = hash21(vUV * 412.0 + uTime) * 6.2831853;
  vec3 rnd = vec3(cos(ang), sin(ang), 0.55);
  float radius = uRadius;
  float occ = 0.0;
  for (int i = 0; i < 12; i++) {
    float fi = float(i);
    float a = fi * 2.39996 + ang;
    float rad = radius * (0.15 + 0.85 * sqrt((fi + 0.5) / 12.0));
    float z = 0.25 + 0.75 * (fi / 12.0);
    vec3 dir = normalize(vec3(cos(a), sin(a), z));
    vec3 sp = P + dir * rad;
    vec4 cp = uProj * vec4(sp, 1.0);
    vec2 suv = (cp.xy / cp.w) * 0.5 + 0.5;
    if (suv.x < 0.0 || suv.x > 1.0 || suv.y < 0.0 || suv.y > 1.0) continue;
    float sd = texture(uDepth, suv).r;
    vec3 spv = viewPos(suv, sd);
    float rangeOK = smoothstep(0.0, 1.0, radius / max(abs(spv.z - P.z), 0.0001));
    occ += (spv.z > sp.z + 0.03) ? rangeOK : 0.0;
    occ += 0.0;
  }
  float ao = clamp(1.0 - occ / 12.0 * 1.55, 0.0, 1.0);
  oc = vec4(ao, ao, ao, 1.0);
}
