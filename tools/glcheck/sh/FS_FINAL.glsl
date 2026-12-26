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
uniform sampler2D uColor;
uniform sampler2D uBloom;
uniform sampler2D uGod;
uniform sampler2D uExposure;    // 1Ã1
uniform sampler2D uDepth;
uniform sampler3D uLUT;         // 3D 16Â³
uniform vec2 uTexel;
uniform mat4 uProj;
uniform vec3 uSunScreen;       // xy ÙÙØ¶Ø¹Ø z Ø´Ø¯Ø©
uniform vec4 uParams;          // x=bloom, y=god, z=defocus dist, w=CA
uniform vec4 uParams2;         // x=vignette, y=grain, z=sat, w=speedBlur
uniform vec4 uParams3;         // x=ÙØ³Ø§ÙØ© Ø§ÙØªØ±ÙÙØ²Ø y=ÙØ¯Ù Ø§ÙØ¹ÙÙØ z=Ø£ÙØµÙ CoC
uniform mat4 uInvProj;
out vec4 oc;

// Ø¹ÙÙ ÙÙØ¯Ø§ÙÙ Ø³ÙÙÙØ§Ø¦Ù: 8 ÙÙØ§Ø· Ø¹ÙÙ ÙØ±Øµ
vec3 depthOfField(vec2 uv, float coc) {
  if (coc < 0.0015) return texture(uColor, uv).rgb;
  vec3 sum = texture(uColor, uv).rgb;
  float wsum = 1.0;
  float radius = coc * 14.0;
  for (int i = 0; i < 8; i++) {
    float a = float(i) * 0.7853982 + 0.4;
    vec2 o = vec2(cos(a), sin(a)) * radius * uTexel;
    sum += texture(uColor, uv + o).rgb;
    wsum += 1.0;
  }
  return sum / wsum;
}
void main() {
  // Ø­ÙØ§ÙØ© Ø§ÙØªØ¹Ø±ÙØ¶: ÙÙÙØ© ØµÙØ± Ø£Ù ØºÙØ± ÙÙØªÙÙØ© ØªØ¹ÙÙ Ø§ÙÙÙØ§Ø± Ø³ÙØ³ÙØ© Ø§ÙÙÙØ§Ø³ (Ø´Ø§Ø´Ø© Ø³ÙØ¯Ø§Ø¡/ÙØ­Ø±ÙÙØ©)
  float expoRaw = texture(uExposure, vec2(0.5)).r;
  float expo = (expoRaw > 0.001 && expoRaw < 1000.0) ? expoRaw : 1.0;
  expo = clamp(expo, 0.06, 14.0);
  float depth = texture(uDepth, vUV).r;
  // âCoC ÙÙ Ø¹ÙÙ Ø§ÙÙØ´ÙØ¯ Ø§ÙØ­ÙÙÙÙ
  vec4 vp = uInvProj * vec4(vUV * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
  float viewZ = vp.z / max(vp.w, 0.0001);
  float coc = clamp(abs(-viewZ - uParams3.x) / max(uParams3.y, 0.01), 0.0, 1.0) * uParams3.z;

  // Ø¶Ø¨Ø§Ø¨ Ø­Ø±ÙØ© Ø´Ø¹Ø§Ø¹Ù (Ø³Ø±Ø¹Ø©)
  vec2 fromC = vUV - 0.5;
  vec3 col = vec3(0.0);
  float blurAmt = uParams2.w;
  if (blurAmt > 0.0005) {
    float wsum = 0.0;
    for (int i = 0; i < 6; i++) {
      float t = float(i) / 5.0;
      vec2 uv = vUV - fromC * blurAmt * t * (0.35 + 0.65 * depth);
      float w = 1.0 - t * 0.55;
      col += texture(uColor, uv).rgb * w;
      wsum += w;
    }
    col /= wsum;
  } else {
    col = depthOfField(vUV, coc);
  }

  // Ø§ÙØ­Ø±Ø§Ù ÙÙÙÙ (chromatic aberration) Ø­Ø³Ø¨ Ø§ÙØ¨Ø¹Ø¯ Ø¹Ù Ø§ÙÙØ±ÙØ²
  float ca = uParams.w * dot(fromC, fromC);
  if (ca > 0.0002) {
    col.r = mix(col.r, texture(uColor, vUV + fromC * ca).r, 0.65);
    col.b = mix(col.b, texture(uColor, vUV - fromC * ca).b, 0.65);
  }

  // Ø¨ÙÙÙ + Ø£Ø´Ø¹Ø© Ø§ÙØ´ÙØ³ Ø§ÙØ­Ø¬ÙÙØ© + ÙØ§ÙØ© Ø¹Ø¯Ø³Ø©
  vec3 bloom = texture(uBloom, vUV).rgb;
  col += bloom * uParams.x;
  vec3 god = texture(uGod, vUV * 0.5).rgb;
  col += god * uParams.y;
  if (uSunScreen.z > 0.001) {
    vec2 sp = uSunScreen.xy;
    float d = length((vUV - sp) * vec2(1.0, 1.6));
    // Ø£Ø´Ø¨Ø§Ø­ Ø§ÙØ¹Ø¯Ø³Ø©
    for (int i = 0; i < 3; i++) {
      float k = 0.55 + float(i) * 0.55;
      vec2 gp = sp + (vec2(0.5) - sp) * (1.0 + k * 2.2) * 1.0;
      float gd = length((vUV - gp) * vec2(1.0, 1.7));
      float ring = smoothstep(0.048, 0.030, gd) * smoothstep(0.006, 0.020, gd);
      float ghost = (smoothstep(0.026, 0.0, gd) * 0.55 + ring * 0.45) * 0.020 * (1.0 - float(i) * 0.26);
      col += vec3(1.0, 0.72, 0.38) * ghost * uSunScreen.z * 2.4;
    }
    float halo = exp(-d * 6.5) * 0.16 + exp(-d * 22.0) * 0.35;
    col += vec3(1.0, 0.74, 0.42) * halo * uSunScreen.z;
  }

  col *= expo;
  // Ø³ÙÙ HDR ÙØ¨Ù ACES: ÙÙÙØ¹ Ø£Ù ÙØµØ¯Ø± ÙØ§Ø¦Ù Ø§ÙØ³Ø·ÙØ¹ ÙÙ Ø­Ø±Ù ÙØµÙ Ø§ÙØ´Ø§Ø´Ø©
  col = min(col, vec3(24.0));

  // ===== ØªØ¯Ø±ÙØ¬ ÙÙÙÙ Ø¹Ø¨Ø± LUT Ø«ÙØ§Ø«Ù Ø§ÙØ£Ø¨Ø¹Ø§Ø¯ (16Â³) =====
  vec3 c01 = clamp(aces(col), 0.0, 1.0);
  vec3 lut = texture(uLUT, c01).rgb;
  col = mix(c01, lut, 0.85);

  // ØªØ´Ø¨ÙØ¹
  float l = dot(col, vec3(0.2126, 0.7152, 0.0722));
  col = mix(vec3(l), col, uParams2.z);
  // ÙÙÙÙÙØª
  float vig = 1.0 - uParams2.x * dot(fromC, fromC) * 1.35;
  col *= clamp(vig, 0.0, 1.0);
  // Ø­Ø¨ÙØ¨Ø§Øª ÙÙÙÙ
  float g = hash21(vUV * vec2(1920.0, 1080.0) + uTime * 60.0) - 0.5;
  col += g * uParams2.y;
  // ØªØµØ­ÙØ­ ØºØ§ÙØ§
  col = pow(max(col, vec3(0.0)), vec3(1.0 / 2.2));
  oc = vec4(col, 1.0);
}
