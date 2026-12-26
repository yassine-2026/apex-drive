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
in vec3 vN; in vec3 vW; in vec2 vUV; in float vSh;
uniform float uMode;
uniform sampler2D uTA, uTB, uTC, uTD, uTE, uTF, uTG, uTH;
layout(location = 0) out vec4 oc;
layout(location = 1) out vec4 og;

mat3 cotFrame(vec3 N, vec3 p, vec2 uv) {
  vec3 dp1 = dFdx(p), dp2 = dFdy(p); vec2 du1 = dFdx(uv), du2 = dFdy(uv);
  vec3 dp2p = cross(dp2, N), dp1p = cross(N, dp1);
  vec3 T = dp2p * du1.x + dp1p * du2.x, B = dp2p * du1.y + dp1p * du2.y;
  float inv = inversesqrt(max(max(dot(T, T), dot(B, B)), 1e-8));
  return mat3(T * inv, B * inv, N);
}

void main() {
  vec3 V = normalize(uCam - vW);
  vec3 N = normalize(vN); if (dot(N, V) < 0.0) N = -N;
  vec3 L = normalize(uSun);
  float dist = length(uCam - vW);
  vec3 alb; vec3 nmp; float gloss; float nstr; vec2 tuv; float matID;
  float wetK = uWet;

  if (uMode > 0.5) {                              // ===== Ø§ÙØ£Ø³ÙÙØª
    tuv = vUV;
    alb = srgb(texture(uTE, tuv).rgb);
    nmp = texture(uTF, tuv * vec2(2.0, 2.0)).rgb * 2.0 - 1.0;
    gloss = mix(0.42, 0.78, wetK); nstr = mix(0.50, 0.30, wetK);
    matID = 1.0;
    alb *= mix(1.0, 0.62, wetK);
  } else {                                        // ===== ØµØ­Ø±Ø§Ø¡ / Ø´Ø§Ø·Ø¦
    tuv = vUV * 0.040;
    float slope = 1.0 - clamp(N.y, 0.0, 1.0);
    float hgt = vW.y;
    vec3 sandA = srgb(texture(uTG, tuv * 0.85).rgb);
    vec3 sandB = srgb(texture(uTG, tuv * 2.70 + vec2(0.37, 0.19)).rgb);
    vec3 sandC = mix(sandA, sandB, 0.42) * vec3(1.34, 1.20, 0.99);
    vec3 gnd = srgb(texture(uTA, tuv * 1.45).rgb) * vec3(1.04, 0.95, 0.80);
    vec3 bw = pow(abs(N), vec3(4.0)); bw /= max(bw.x + bw.y + bw.z, 1e-4);
    vec2 ux = vW.zy * 0.085, uy = vW.xz * 0.085, uz = vW.xy * 0.085;
    vec3 rA = srgb(texture(uTC, ux).rgb) * bw.x + srgb(texture(uTC, uy).rgb) * bw.y + srgb(texture(uTC, uz).rgb) * bw.z;
    vec3 rN1 = texture(uTD, ux).rgb * 2.0 - 1.0, rN2 = texture(uTD, uy).rgb * 2.0 - 1.0, rN3 = texture(uTD, uz).rgb * 2.0 - 1.0;
    float band = fbm5(vec2(hgt * 0.26, (vW.x + vW.z) * 0.0030));
    float band2 = fbm5(vec2(hgt * 1.15, (vW.z - vW.x) * 0.010));
    vec3 rockTint = mix(vec3(1.14, 0.83, 0.63), vec3(0.99, 0.88, 0.78), smoothstep(0.18, 0.82, band));
    rockTint = mix(rockTint, vec3(1.16, 0.72, 0.48), smoothstep(0.55, 0.95, band) * 0.35);
    vec3 rockW2 = rockTint * (0.80 + 0.34 * smoothstep(0.25, 0.75, band2)) * (0.90 + 0.20 * band);
    vec3 rock = rA * rockW2 * vec3(0.98, 0.94, 0.92);
    float rockW = smoothstep(0.26, 0.62, slope);
    rockW = clamp(rockW + smoothstep(60.0, 150.0, hgt) * 0.35, 0.0, 1.0);
    alb = mix(mix(sandC, gnd, smoothstep(7.0, 34.0, hgt) * 0.45), rock, rockW);
    float beach = smoothstep(1.6, 0.05, hgt);
    float wet = smoothstep(1.6, 0.05, hgt) * 0.75 + wetK * 0.55 * (1.0 - rockW);
    wet = clamp(wet, 0.0, 1.0);
    alb *= mix(1.0, 0.58, wet);
    alb = mix(alb, sandC * vec3(0.80, 0.78, 0.76), beach * 0.70);
    nmp = mix(mix(texture(uTH, tuv).rgb, texture(uTB, tuv).rgb, 0.35) * 2.0 - 1.0,
              (rN1 * bw.x + rN2 * bw.y + rN3 * bw.z), rockW);
    gloss = mix(mix(0.08, 0.30, beach), 0.62, wet);
    nstr = mix(0.90, 0.45, wet);
    matID = rockW > 0.5 ? 2.0 : 3.0;
  }

  float fade = clamp(1.0 - dist / 210.0, 0.0, 1.0);
  mat3 tf = cotFrame(N, vW, tuv * 7.0);
  vec3 Nm = normalize(tf * vec3(nmp.xy * nstr * mix(0.20, 1.0, fade), max(nmp.z, 0.30)));
  if (!gl_FrontFacing) Nm = -Nm;

  float ndl = max(dot(Nm, L), 0.0);
  float sh = clamp(vSh, 0.0, 1.0);
  sh = mix(1.0, sh, uBakeK);
  if (uMode > 0.5) sh = max(sh, 0.90);
  sh *= sunShadow(vW, Nm);

  vec3 sunTint = uSunC * ndl * sh;
  vec3 skyTint = uSkyC * (0.45 + 0.55 * clamp(Nm.y, 0.0, 1.0)) * mix(0.55, 1.0, sh);
  // Ø¥Ø¶Ø§Ø¡Ø© Ø¨ÙØ¦ÙØ© ÙÙØµÙÙØ§Ø© ÙÙ Ø§ÙÙHDRI (ØªØªÙØ§Ø³Ø¨ ÙØ¹ ÙÙÙ/Ø³Ø·ÙØ¹ Ø§ÙØ³ÙØ§Ø¡ Ø§ÙØ­ÙÙÙÙ)
  skyTint += iblDiff(Nm) * 0.30 * mix(0.35, 1.0, sh);
  vec3 col = alb * (sunTint + skyTint);
  vec3 H = normalize(L + V);
  float sp = pow(max(dot(Nm, H), 0.0), mix(14.0, 320.0, gloss));
  col += uSunC * sp * (uMode > 0.5 ? 0.55 : 0.10) * ndl * sh;
  col += iblSpec(reflect(-V, Nm), max(1.0 - gloss, 0.42)) * (uMode > 0.5 ? 0.22 + wetK * 0.45 : 0.035 + wetK * 0.10);
  col = applyHaze(col, vW);
  og = vec4(Nm * 0.5 + 0.5, (matID + clamp(1.0 - gloss, 0.0, 0.999)) / 5.0);
  oc = vec4(col, 1.0);
}
