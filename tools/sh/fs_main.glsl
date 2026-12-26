in vec3 vN; in vec3 vW; in vec3 vCol;
uniform mat4 uModel;
uniform mat3 uNrmM;
uniform float uUnlit, uSpec;
layout(location = 0) out vec4 oc;
layout(location = 1) out vec4 og;
void main() {
  vec3 V = normalize(uCam - vW);
  vec3 N = normalize(vN); if (dot(N, V) < 0.0) N = -N;
  vec3 L = normalize(uSun);
  float ndl = max(dot(N, L), 0.0);
  if (uUnlit > 0.5) {
    oc = vec4(vCol, 1.0);
    og = vec4(N * 0.5 + 0.5, 4.7 / 5.0);
    return;
  }
  float sh = sunShadow(vW, N);
  vec3 alb = srgb(vCol);
  vec3 lit = alb * (uSunC * ndl * sh + uSkyC * (0.45 + 0.55 * N.y) * mix(0.45, 1.0, sh));
  lit += alb * iblDiff(N) * 0.28 * mix(0.3, 1.0, sh);
  vec3 H = normalize(L + V);
  lit += uSunC * pow(max(dot(N, H), 0.0), 42.0) * uSpec * 0.25 * ndl * sh;
  lit += iblSpec(reflect(-V, N), 0.55) * uSpec * 0.25;
  // صدأ/غبار خفيف على الحواجز
  lit = applyHaze(lit, vW);
  oc = vec4(lit, 1.0);
  og = vec4(N * 0.5 + 0.5, 4.6 / 5.0);
}
