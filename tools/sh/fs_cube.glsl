in vec2 vUV;
uniform sampler2D uSkyTex;
uniform int uFace;
uniform float uRough;
uniform float uGain;
out vec4 oc;
vec3 dirForFace(int f, vec2 uv) {
  if (f == 0) return vec3(1.0, -uv.y, -uv.x);
  if (f == 1) return vec3(-1.0, -uv.y, uv.x);
  if (f == 2) return vec3(uv.x, 1.0, uv.y);
  if (f == 3) return vec3(uv.x, -1.0, -uv.y);
  if (f == 4) return vec3(uv.x, -uv.y, 1.0);
  return vec3(-uv.x, -uv.y, -1.0);
}
void main() {
  vec2 uv = vUV * 2.0 - 1.0;
  vec3 d = normalize(dirForFace(uFace, uv));
  if (uRough < 0.001) {
    oc = vec4(srgb(texture(uSkyTex, skyUV(d)).rgb) * uGain, 1.0);
  } else {
    // تنعيم مسبق تقريبي: متوسط مخروطي حول الاتجاه (استيراد GGX مبسّط)
    vec3 sum = vec3(0.0);
    float wsum = 0.0;
    float spread = 0.06 + uRough * 0.85;
    vec3 t = normalize(abs(d.y) < 0.9 ? cross(vec3(0.0, 1.0, 0.0), d) : cross(vec3(1.0, 0.0, 0.0), d));
    vec3 b = cross(d, t);
    for (int i = 0; i < 24; i++) {
      float fi = float(i);
      float a = fi * 2.39996;
      float r = sqrt((fi + 0.5) / 24.0) * spread;
      vec3 dd = normalize(d + t * cos(a) * r + b * sin(a) * r);
      sum += srgb(texture(uSkyTex, skyUV(dd)).rgb);
      wsum += 1.0;
    }
    oc = vec4(sum / wsum * uGain, 1.0);
  }
}
