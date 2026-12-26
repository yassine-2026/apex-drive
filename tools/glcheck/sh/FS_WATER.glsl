#version 300 es
precision highp float;
precision highp sampler2DArray;
precision highp sampler3D;
precision highp samplerCube;
// ===== Ø§ÙÙØ¸Ø§Ù Ø§ÙÙØ´ØªØ±Ù: Ø³ÙØ§Ø¡/Ø¶Ø¨Ø§Ø¨ + Ø¸ÙØ§Ù ÙØªØ¹Ø¯Ø¯Ø© Ø§ÙØ·Ø¨ÙØ§Øª + IBL =====
uniform vec3 uSun;        // Ø§ØªØ¬Ø§Ù Ø§ÙØ´ÙØ³ (ÙØ­Ø¯Ø©)
uniform vec3 uSunC;       // ÙÙÙ Ø§ÙØ´ÙØ³ Ã Ø§ÙØ´Ø¯Ø©
uniform vec3 uSkyC;       // Ø¥Ø¶Ø§Ø¡Ø© Ø§ÙØ³ÙØ§Ø¡ Ø§ÙÙØ­ÙØ·Ø©
uniform vec3 uHazeC;      // ÙÙÙ Ø§ÙØ¶Ø¨Ø§Ø¨ Ø§ÙØ¯Ø§ÙØ¦
uniform vec3 uCam;
uniform float uFogD;
uniform float uTime;
uniform float uNight;     // 0 = ÙÙØ§Ø±Ø 1 = ÙÙÙ
uniform float uWet;       // 0 = Ø¬Ø§ÙØ 1 = ÙØ·Ø±
uniform float uSand;      // Ø´Ø¯Ø© Ø§ÙØ¹Ø§ØµÙØ© Ø§ÙØ±ÙÙÙØ© 0..1
uniform float uBakeK;     // ÙØ²Ù Ø§ÙØ¥Ø¶Ø§Ø¡Ø© Ø§ÙÙØ®Ø¨ÙØ²Ø© (ÙÙÙÙ ÙÙÙØ§Ù)
uniform mat4 uLightVP[3];
uniform vec4 uCascadeSplit;      // x,y,z = ÙÙØ§ÙØ© ÙÙ Ø·Ø¨ÙØ© (Ù)Ø w = Ø§ÙØ¹Ø¯Ø¯
uniform sampler2DArray uShadow;
uniform samplerCube uIBL;

const float PI = 3.14159265359;

float hash21(vec2 p) { p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }
float vn(vec2 p) {
  vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);
  float a = hash21(i), b = hash21(i + vec2(1, 0)), c = hash21(i + vec2(0, 1)), d = hash21(i + vec2(1, 1));
  return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}
float fbm5(vec2 p) { float s = 0.0, a = 0.5; for (int i = 0; i < 5; i++) { s += a * vn(p); p *= 2.03; a *= 0.5; } return s; }
vec3 srgb(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }
vec3 aces(vec3 x) { return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }
vec2 skyUV(vec3 d) { return vec2(atan(d.z, d.x) / 6.2831853 + 0.5, acos(clamp(d.y, -1.0, 1.0)) / 3.1415926); }

vec3 hazeCol(vec3 wp) {
  vec3 vr = normalize(wp - uCam);
  float d = length(uCam - wp);
  float f = 1.0 - exp(-pow(d * uFogD, 1.9));
  float fwd = max(dot(vr, normalize(uSun)), 0.0);
  vec3 base = uHazeC * mix(0.32, 1.0, 1.0 - uNight) * (1.0 + 1.15 * uSand);
  return mix(vec3(0.0), base * (1.0 + 1.9 * pow(fwd, 5.0)), clamp(f, 0.0, 0.97));
}
vec3 applyHaze(vec3 col, vec3 wp) {
  vec3 h = hazeCol(wp);
  float k = clamp(length(h) / max(length(uHazeC) * mix(0.32, 1.0, 1.0 - uNight), 1e-4), 0.0, 1.0);
  return col * (1.0 - k) + h;
}

// ===== Ø¸ÙØ§Ù ÙØªØ¹Ø¯Ø¯Ø© Ø§ÙØ·Ø¨ÙØ§Øª (3 cascades) =====
float pcfShadow(vec3 wp, vec3 N, float layer) {
  vec4 sp = uLightVP[int(layer)] * vec4(wp, 1.0);
  vec3 sc = sp.xyz / sp.w;
  sc = sc * 0.5 + 0.5;
  if (sc.z > 1.0 || sc.x < 0.0 || sc.x > 1.0 || sc.y < 0.0 || sc.y > 1.0) return 1.0;
  float ndl = max(dot(N, normalize(uSun)), 0.0);
  float bias = mix(0.0035, 0.0008, ndl) / (1.0 + layer * 0.9);
  float sum = 0.0;
  float texel = 1.0 / 1024.0;
  for (int y = -1; y <= 1; y++) {
    for (int x = -1; x <= 1; x++) {
      float d = texture(uShadow, vec3(sc.xy + vec2(x, y) * texel, layer)).r;
      sum += (sc.z - bias > d) ? 0.0 : 1.0;
    }
  }
  return sum / 9.0;
}
/** 1 = ÙØ¶Ø§Ø¡ Ø¨Ø§ÙÙØ§ÙÙØ 0 = ÙÙ Ø§ÙØ¸Ù. ÙØ®ØªØ§Ø± Ø§ÙØ·Ø¨ÙØ© Ø­Ø³Ø¨ Ø§ÙÙØ³Ø§ÙØ©. */
float sunShadow(vec3 wp, vec3 N) {
  if (uCascadeSplit.w < 0.5) return 1.0;   // Ø§ÙØ¸ÙØ§Ù ÙØ¹Ø·ÙÙØ© Ø¹ÙÙ ÙØ°Ø§ Ø§ÙØ¬ÙØ§Ø²
  float d = length(wp - uCam);
  float layer = 0.0;
  if (uCascadeSplit.w > 2.5 && d > uCascadeSplit.z) layer = 2.0;
  else if (uCascadeSplit.w > 1.5 && d > uCascadeSplit.y) layer = 1.0;
  float s = pcfShadow(wp, N, layer);
  // ØªÙØ¹ÙÙ Ø§ÙØ§ÙØªÙØ§Ù Ø¨ÙÙ Ø§ÙØ·Ø¨ÙØ§Øª
  float bandD = layer < 0.5 ? uCascadeSplit.x : (layer < 1.5 ? uCascadeSplit.y : 0.0);
  if (layer < 1.5 && bandD > 1.0) {
    float f = smoothstep(bandD * 0.82, bandD, d);
    if (f > 0.001 && layer + 1.0 < uCascadeSplit.w) {
      s = mix(s, pcfShadow(wp, N, layer + 1.0), f);
    }
  }
  return mix(1.0, s, 0.94);
}

// ===== Ø¥Ø¶Ø§Ø¡Ø© Ø¨ÙØ¦ÙØ© ÙÙØµÙÙØ§Ø© ÙØ³Ø¨ÙØ§Ù ÙÙ Ø§ÙÙHDRI =====
vec3 iblSpec(vec3 R, float rough) {
  return textureLod(uIBL, R, clamp(rough * 6.0, 0.0, 6.0)).rgb;
}
vec3 iblDiff(vec3 N) {
  // Ø£Ø¹ÙÙ ÙØ³ØªÙÙØ§Øª Ø§ÙØ®Ø±ÙØ·Ø© = Ø¥Ø´Ø¹Ø§Ø¹ ÙÙØªØ´Ø± ØªÙØ±ÙØ¨Ù
  return textureLod(uIBL, N, 7.0).rgb;
}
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
  // Ø«ÙØ§Ø« ÙÙØ¬Ø§Øª ØªØ­ÙÙÙÙØ© + Ø¶Ø¬ÙØ¬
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
  // ØªÙØ§ØµÙÙ Ø¹Ø§ÙÙØ© Ø§ÙØªØ±Ø¯Ø¯
  float rip = fbm5(p * 1.7 + vec2(uTime * 0.9, -uTime * 0.5));
  N = normalize(N + vec3((rip - 0.5) * 0.24, 0.0, (fbm5(p * 1.9 - uTime * 0.3) - 0.5) * 0.24));

  // Ø¹ÙÙ Ø§ÙÙØ§Ø¡ ÙÙ Ø®Ø±ÙØ·Ø© Ø§ÙØ´Ø§Ø·Ø¦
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
  // ÙÙØ¹Ø§Ù Ø§ÙØ´ÙØ³ (glitter)
  vec3 H = normalize(L + V);
  float spec = pow(max(dot(N, H), 0.0), 820.0) * 7.0;
  spec += pow(max(dot(N, H), 0.0), 60.0) * 0.20;
  col += uSunC * spec * max(dot(N, L), 0.0);
  // Ø²Ø¨Ø¯ Ø§ÙØ´Ø§Ø·Ø¦
  float foamBand = smoothstep(1.2, -0.25, gh) * smoothstep(-2.8, -0.15, gh);
  float foamN = fbm5(p * 2.6 + vec2(uTime * 0.6, -uTime * 0.4));
  col = mix(col, vec3(0.92, 0.95, 0.96) * (uSunC * 0.45 + uSkyC * 1.2), clamp(foamBand * (0.45 + 0.9 * foamN), 0.0, 1.0));
  col = mix(col, hazeCol(vW) + col * 0.35, clamp(length(hazeCol(vW)) / max(length(uHazeC), 1e-4), 0.0, 0.95));
  og = vec4(N * 0.5 + 0.5, (4.0 + clamp(0.10 + uWet * 0.05, 0.0, 0.999)) / 5.0);
  oc = vec4(col, 1.0);
}
