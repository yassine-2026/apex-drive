in vec3 vW;
uniform mat4 uProj, uView;
uniform sampler2D uShore, uSkyT;
uniform float uShoreHalf;
uniform vec3 uDeepC, uShallowC;
layout(location = 0) out vec4 oc;
layout(location = 1) out vec4 og;

float wave(vec2 p, vec2 dir, float amp, float freq, float spd) {
  return amp * sin(dot(p, normalize(dir)) * freq + uTime * spd);
}
void main() {
  vec3 V = normalize(uCam - vW);
  vec2 p = vW.xz;
  float wind = 1.0 + uSand * 1.6;
  // ثلاث موجات تحليلية + ضجيج
  float e = 0.45;
  float h0 = wave(p, vec2(1.0, 0.25), 0.075 * wind, 0.42, 1.15)
           + wave(p, vec2(-0.6, 1.0), 0.048 * wind, 0.78, 1.6)
           + wave(p, vec2(0.3, -0.9), 0.026 * wind, 1.7, 2.3)
           + (fbm5(p * 0.20 + vec2(uTime * 0.25, uTime * 0.12)) - 0.5) * 0.10;
  float hx = wave(p + vec2(e, 0.0), vec2(1.0, 0.25), 0.075 * wind, 0.42, 1.15)
           + wave(p + vec2(e, 0.0), vec2(-0.6, 1.0), 0.048 * wind, 0.78, 1.6)
           + wave(p + vec2(e, 0.0), vec2(0.3, -0.9), 0.026 * wind, 1.7, 2.3)
           + (fbm5((p + vec2(e, 0.0)) * 0.20 + vec2(uTime * 0.25, uTime * 0.12)) - 0.5) * 0.10;
  float hz = wave(p + vec2(0.0, e), vec2(1.0, 0.25), 0.075 * wind, 0.42, 1.15)
           + wave(p + vec2(0.0, e), vec2(-0.6, 1.0), 0.048 * wind, 0.78, 1.6)
           + wave(p + vec2(0.0, e), vec2(0.3, -0.9), 0.026 * wind, 1.7, 2.3)
           + (fbm5((p + vec2(0.0, e)) * 0.20 + vec2(uTime * 0.25, uTime * 0.12)) - 0.5) * 0.10;
  vec3 N = normalize(vec3(-(hx - h0) / e, 1.0, -(hz - h0) / e));
  // تفاصيل عالية التردد
  float rip = fbm5(p * 1.7 + vec2(uTime * 0.9, -uTime * 0.5));
  N = normalize(N + vec3((rip - 0.5) * 0.24, 0.0, (fbm5(p * 1.9 - uTime * 0.3) - 0.5) * 0.24));

  // عمق الماء من خريطة الشاطئ
  vec2 suv = (vW.xz / (2.0 * uShoreHalf)) + 0.5;
  float gh = texture(uShore, clamp(suv, 0.0, 1.0)).r * 70.0 - 24.0;
  float depthW = clamp(-gh, 0.0, 30.0);

  vec3 L = normalize(uSun);
  float ndv = max(dot(N, V), 0.0);
  float fres = 0.02 + 0.98 * pow(1.0 - ndv, 5.0);
  vec3 R = reflect(-V, N);
  R.y = abs(R.y) + 0.02;
  vec3 refl = iblSpec(R, 0.06 + uWet * 0.0);
  vec3 deep = srgb(uDeepC), shallow = srgb(uShallowC);
  vec3 body = mix(deep, shallow, smoothstep(9.0, 0.4, depthW));
  body *= (uSunC * max(dot(N, L), 0.0) * 0.35 + uSkyC * 0.8);
  vec3 col = mix(body, refl * 1.25, clamp(fres * 1.15, 0.0, 0.92));
  // لمعان الشمس (glitter)
  vec3 H = normalize(L + V);
  float spec = pow(max(dot(N, H), 0.0), 820.0) * 7.0;
  spec += pow(max(dot(N, H), 0.0), 60.0) * 0.20;
  col += uSunC * spec * max(dot(N, L), 0.0);
  // زبد الشاطئ
  float foamBand = smoothstep(1.2, -0.25, gh) * smoothstep(-2.8, -0.15, gh);
  float foamN = fbm5(p * 2.6 + vec2(uTime * 0.6, -uTime * 0.4));
  col = mix(col, vec3(0.92, 0.95, 0.96) * (uSunC * 0.45 + uSkyC * 1.2), clamp(foamBand * (0.45 + 0.9 * foamN), 0.0, 1.0));
  col = mix(col, hazeCol(vW) + col * 0.35, clamp(length(hazeCol(vW)) / max(length(uHazeC), 1e-4), 0.0, 0.95));
  og = vec4(N * 0.5 + 0.5, (4.0 + clamp(0.10 + uWet * 0.05, 0.0, 0.999)) / 5.0);
  oc = vec4(col, 1.0);
}
