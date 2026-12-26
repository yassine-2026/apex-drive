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
in vec2 vUV;
uniform sampler2D uLum;     // 64Ã64
uniform sampler2D uPrev;    // 1Ã1 Ø§ÙØ¥Ø¶Ø§Ø¡Ø© Ø§ÙØ³Ø§Ø¨ÙØ©
uniform float uDt;
uniform float uKey;
out vec4 oc;
void main() {
  float sum = 0.0;
  for (int y = 0; y < 8; y++) {
    for (int x = 0; x < 8; x++) {
      vec2 uv = (vec2(float(x), float(y)) + 0.5) / 8.0;
      sum += log(max(texture(uLum, uv).r, 0.0008));
    }
  }
  float avgL = exp(sum / 64.0);
  // ÙÙØªØ§Ø­ ACE: Ø§ÙÙØ¯Ù Ø±ÙØ§Ø¯Ù ÙØªÙØ³Ø· â 0.18 ÙÙ Ø§ÙÙØ¶Ø§Ø¡ Ø§ÙØ®Ø·Ù.
  // ÙØ¨Ù Ø§ÙØ¥ØµÙØ§Ø­ ÙØ§Ù uKey=1.05 Ù avgLâ0.2 â targetâ5.2 â Ø§ÙØµÙØ±Ø© ÙØ¶Ø±ÙØ¨Ø© 5Ã (Ø¨ÙØ§Ø¶ ÙØ§ÙÙ).
  float target = uKey / max(avgL, 0.0008);
  float prev = texture(uPrev, vec2(0.5)).r;
  if (prev < 0.0001) prev = target;
  float k = 1.0 - exp(-uDt * (target < prev ? 2.2 : 1.1));
  float e = mix(prev, target, k);
  oc = vec4(clamp(e, 0.35, 3.0));   // ÙØ·Ø§Ù ÙØºÙÙ: ÙØ§ Ø£Ø¨ÙØ¶ ÙØ­Ø±ÙÙ ÙÙØ§ Ø¸ÙØ§Ù Ø¯Ø§ÙØ³
}
