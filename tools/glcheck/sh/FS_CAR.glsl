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
in vec3 vN; in vec3 vW; in vec2 vUV;
uniform vec4 uBase;
uniform sampler2D uTex;
uniform vec4 uPaint;
uniform vec3 uEmis;
uniform float uMetal, uRough, uAlpha, uCutoff, uHasTex, uPaintOn, uClear, uEmisK, uEnvK;
uniform float uDirt;      // 0 = ÙØ¸ÙÙØ 1 = ØºØ¨Ø§Ø± Ø§ÙØµØ­Ø±Ø§Ø¡
uniform sampler2D uNrmMap;   // ØªÙØ§ØµÙÙ Ø³Ø·Ø­ ÙÙØ«ÙÙØ© (ÙÙØ§ÙÙÙ Ø§ÙÙØ«ÙØ«Ø§Øª ÙØ®Ø¨ÙØ²Ø© ÙÙ ÙØ³ÙØ¬)
uniform sampler2D uCavMap;   // ØªØ¬Ø§ÙÙÙ/Ø®Ø·ÙØ· ÙØ­Ø§Ù
uniform mat3 uNrmM;
uniform float uDetail;       // 0 = ÙØ·ÙØ£
uniform float uLightBroken;  // 1 = ÙØµØ¨Ø§Ø­ ÙÙØ³ÙØ±
uniform float uCrack;        // 0..1 ØªØ´ÙÙ Ø§ÙØ²Ø¬Ø§Ø¬
uniform float uBodyDent;     // 0..1 Ø£Ø«Ø± Ø§ÙØ¨Ø¹Ø§Ø¬ Ø¹ÙØ¯ ÙØ°Ù Ø§ÙÙØ·Ø¹Ø©
layout(location = 0) out vec4 oc;
layout(location = 1) out vec4 og;

void main() {
  vec4 texel = uHasTex > 0.5 ? texture(uTex, vUV) : vec4(1.0);
  vec4 base = uBase * texel;
  vec3 alb = srgb(base.rgb);
  float metal = clamp(uMetal, 0.0, 1.0);
  if (uPaintOn > 0.5) { alb = uPaint.rgb; metal = uPaint.a; }
  float rough = clamp(uRough, 0.055, 1.0);
  vec3 N = normalize(vN); vec3 V = normalize(uCam - vW); if (dot(N, V) < 0.0) N = -N;
  float cav = 1.0;
  if (uDetail > 0.001) {
    // ØªÙØ§ØµÙÙ Ø§ÙØ³Ø·Ø­ ÙÙ Ø§ÙØ®ÙØ¨Ø² Ø¹Ø§ÙÙ Ø§ÙÙØ«Ø§ÙØ© (Ø®Ø·ÙØ· ÙØ­Ø§ÙØ Ø­ÙØ§Ù Ø£ÙÙØ§Ø­Ø ØªØ¬Ø§ÙÙÙ)
    vec3 dN = texture(uNrmMap, vUV).rgb * 2.0 - 1.0;
    N = normalize(N + (uNrmM * dN) * uDetail);
    cav = texture(uCavMap, vUV).r;
  }
  vec3 L = normalize(uSun); vec3 H = normalize(L + V);
  float ndl = max(dot(N, L), 0.0), ndv = max(dot(N, V), 0.0), ndh = max(dot(N, H), 0.0);
  float sh = sunShadow(vW, N);
  float a = max(rough * rough, 0.0025), a2 = a * a;
  float D = a2 / (PI * pow(ndh * ndh * (a2 - 1.0) + 1.0, 2.0));
  float G = 0.25 / max(ndv * ndl, 0.02);
  vec3 F0 = mix(vec3(0.042), alb, metal);
  vec3 F = F0 + (vec3(1.0) - F0) * pow(1.0 - max(dot(V, H), 0.0), 5.0);
  vec3 spec = uSunC * D * G * F * ndl * 0.85 * sh;

  float fres = pow(1.0 - ndv, 5.0);
  vec3 R = reflect(-V, N);
  vec3 env = iblSpec(R, rough) * uEnvK;
  // ÙØµØ¨Ø§Ø­ ÙÙØ³ÙØ±: ÙÙØ·ÙØ¦ ÙÙØµÙØ± Ø²Ø¬Ø§Ø¬Ø§Ù ÙØ¹ØªÙØ§Ù
  if (uLightBroken > 0.5) {
    alb *= vec3(0.35, 0.30, 0.28);
    rough = max(rough, 0.55);
  }
  // ØªØ´ÙÙ Ø§ÙØ²Ø¬Ø§Ø¬: Ø®Ø·ÙØ· Ø¹Ø´ÙØ§Ø¦ÙØ© Ø±ÙÙÙØ© ØªÙØ¹ØªÙ Ø§ÙØ²Ø¬Ø§Ø¬
  if (uCrack > 0.01) {
    float ck = fbm5(vUV * 26.0) * fbm5(vUV * 61.0 + 3.7);
    float line = smoothstep(0.72 - uCrack * 0.35, 0.80, ck);
    alb = mix(alb, alb * 0.45 + vec3(0.06), line * uCrack);
    rough = mix(rough, 0.55, line * uCrack * 0.7);
  }
  float ao = mix(0.55, 1.0, cav);
  ao *= mix(1.0, 0.72, uBodyDent);        // Ø§ÙØ¨Ø¹Ø§Ø¬ = Ø¸Ù Ø°Ø§ØªÙ Ø®ÙÙÙ   // Ø§ÙØªØ¬Ø§ÙÙÙ ØªÙØ¸ÙÙ Ø§ÙØ§ÙØªØ´Ø§Ø± ÙÙØ· (Ø§ÙØ·ÙØ§Ø¡ ÙØ¨ÙÙ ÙØ§ÙØ¹Ø§Ù)
  vec3 col = alb * (1.0 - metal) * (uSunC * ndl * sh * 0.92 + uSkyC * (0.42 + 0.58 * N.y) * 0.95) * ao;
  col += alb * (1.0 - metal) * iblDiff(N) * 0.55 * mix(0.35, 1.0, sh) * ao;
  col += env * (F0 + (vec3(1.0) - F0) * fres) * (1.0 - rough * 0.55) * 0.95;
  col += spec;
  if (uClear > 0.5) {                       // ÙØ±ÙÙØ´ (clearcoat)
    float ac = 0.0196;
    float Dc = ac / (PI * pow(ndh * ndh * (ac - 1.0) + 1.0, 2.0));
    vec3 Fc = vec3(0.05) + (vec3(1.0) - vec3(0.05)) * pow(1.0 - ndv, 5.0);
    col += uSunC * Dc * G * Fc * ndl * 1.15 * sh;
    col += iblSpec(R, 0.05) * Fc * (1.0 - ndv * 0.4) * 0.60 * uEnvK;
  }
  // Ø·Ø¨ÙØ© ÙØ¹Ø¯ÙÙØ© Ø¯ÙÙÙØ© (flakes) Ø¹ÙÙ Ø§ÙØ·ÙØ§Ø¡
  if (uPaintOn > 0.5) {
    float flake = hash21(floor(vW.xz * 900.0) + floor(vW.y * 900.0));
    col *= 0.94 + 0.14 * flake;
  }
  // ØºØ¨Ø§Ø± Ø§ÙØµØ­Ø±Ø§Ø¡ Ø¹ÙÙ Ø§ÙØ£Ø³Ø·Ø­ Ø§ÙÙØ§Ø¦ÙØ© ÙÙØ£Ø¹ÙÙ
  if (uDirt > 0.001) {
    float d = uDirt * smoothstep(0.15, 0.85, N.y) * (0.55 + 0.45 * fbm5(vW.xz * 2.4 + vW.y));
    col = mix(col, srgb(vec3(0.62, 0.52, 0.38)) * (uSunC * ndl * 0.6 + uSkyC), d * 0.75);
  }
  // (3) Ø§ÙÙØµØ§Ø¨ÙØ­: ÙØ§Ù Ø§ÙÙØ¹Ø§ÙÙ 2.4/6.0 ÙØ¬Ø¹Ù Ø¶ÙØ¡ Ø§ÙÙØ±Ø§ÙÙ ÙÙÙØ© HDR Ø¹Ø§ÙÙØ© Ø¬Ø¯Ø§Ù
  // ÙØªÙØ±Ù Ø¹Ø¨Ø± Ø§ÙØ¨ÙÙÙ ÙØªÙØ²Ù Ø­ÙØ±Ø§Ø¡ Ø¹ÙÙ Ø§ÙØ£Ø³ÙÙØª ØªØ­Øª Ø§ÙØ³ÙØ§Ø±Ø©. Ø§ÙØ¢Ù Ø°Ø±ÙØ© ~3 ÙÙØ·.
  col += alb * 1.10 * uEmisK + uEmis * 2.20 * uEmisK;
  float rim = pow(1.0 - ndv, 3.2);
  col += uSunC * rim * 0.30 * (0.35 + 0.65 * max(dot(N, normalize(vec3(uSun.x, 0.0, uSun.z))), 0.0)) * mix(0.25, 1.0, sh);
  col = applyHaze(col, vW);
  float aout = base.a * uAlpha;
  if (aout < uCutoff) discard;
  og = vec4(N * 0.5 + 0.5, (0.0 + clamp(rough, 0.0, 0.999)) / 5.0);
  oc = vec4(col, aout);
}
