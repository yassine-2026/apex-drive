in vec2 vUV; in float vTint; in vec3 vW; in vec3 vN;
uniform sampler2D uTex;
layout(location = 0) out vec4 oc;
layout(location = 1) out vec4 og;
void main() {
  vec4 t = texture(uTex, vUV);
  if (t.a < 0.42) discard;
  vec3 V = normalize(uCam - vW);
  vec3 N = normalize(vN); if (dot(N, V) < 0.0) N = -N;
  N = normalize(mix(N, vec3(0.0, 1.0, 0.0), 0.55));
  vec3 L = normalize(uSun);
  float ndl = max(dot(N, L), 0.0);
  float sh = sunShadow(vW, N);
  float sway = sin(uTime * 1.7 + vW.x * 0.35 + vW.z * 0.21) * 0.5 + 0.5;
  vec3 alb = srgb(t.rgb) * vTint * (0.92 + 0.16 * sway);
  vec3 col = alb * (uSunC * (0.35 + 0.65 * ndl) * sh + uSkyC * 1.05 * mix(0.5, 1.0, sh));
  col += alb * iblDiff(N) * 0.25;
  // ضوء خلفي يخترق أوراق النبات عند الشمس المنخفضة (translucency)
  float back = pow(max(dot(-V, L), 0.0), 2.5);
  col += alb * uSunC * back * 0.55 * sh;
  col = applyHaze(col, vW);
  og = vec4(N * 0.5 + 0.5, 4.9 / 5.0);
  oc = vec4(col, 1.0);
}
