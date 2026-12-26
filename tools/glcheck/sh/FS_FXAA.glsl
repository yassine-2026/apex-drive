#version 300 es
/* Ø±Ø£Ø³ Ø¥ÙØ²Ø§ÙÙ ÙØ´ÙØ¯Ø±Ø§Øª ÙØ§ Ø¨Ø¹Ø¯ Ø§ÙÙØ¹Ø§ÙØ¬Ø©.
   GLSL ES 3.0 ÙÙØ¬Ø¨ ØªØ­Ø¯ÙØ¯ Ø¯ÙØ© Ø§ÙÙØ§ØµÙØ© Ø§ÙØ¹Ø§Ø¦ÙØ© ÙÙ Ø§ÙØ´ÙØ¯Ø± Ø§ÙÙØ¬Ø²ÙØ£Ø ØºÙØ§Ø¨Ù ÙØ§Ù
   ÙÙÙØ¹ ØªØ±Ø¬ÙØ© FS_COPY/FS_FXAA/FS_BLUR/FS_BRIGHT/FS_LUM/FS_COMBINE Ø¹ÙÙ Ø£Ù ØªØ¹Ø±ÙÙ ØµØ§Ø±Ù. */
precision highp float;
precision highp int;
precision highp sampler2D;
precision highp sampler3D;
precision highp samplerCube;
float hash21(vec2 p){ p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }
vec3 aces(vec3 x){ return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }
in vec2 vUV;
uniform sampler2D uTex;
uniform vec2 uTexel;
out vec4 oc;
float lum(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }
void main() {
  vec3 rgbNW = texture(uTex, vUV + vec2(-1.0, -1.0) * uTexel).rgb;
  vec3 rgbNE = texture(uTex, vUV + vec2(1.0, -1.0) * uTexel).rgb;
  vec3 rgbSW = texture(uTex, vUV + vec2(-1.0, 1.0) * uTexel).rgb;
  vec3 rgbSE = texture(uTex, vUV + vec2(1.0, 1.0) * uTexel).rgb;
  vec3 rgbM = texture(uTex, vUV).rgb;
  float lNW = lum(rgbNW), lNE = lum(rgbNE), lSW = lum(rgbSW), lSE = lum(rgbSE), lM = lum(rgbM);
  float lMin = min(lM, min(min(lNW, lNE), min(lSW, lSE)));
  float lMax = max(lM, max(max(lNW, lNE), max(lSW, lSE)));
  float range = lMax - lMin;
  if (range < 0.055) { oc = vec4(rgbM, 1.0); return; }
  vec2 dir = vec2(-((lNW + lNE) - (lSW + lSE)), ((lNW + lSW) - (lNE + lSE)));
  float reduce = max((lNW + lNE + lSW + lSE) * 0.25 * 0.125, 1.0 / 128.0);
  float rcpMin = 1.0 / (min(abs(dir.x), abs(dir.y)) + reduce);
  dir = clamp(dir * rcpMin, vec2(-8.0), vec2(8.0)) * uTexel;
  vec3 a = 0.5 * (texture(uTex, vUV + dir * (1.0 / 3.0 - 0.5)).rgb + texture(uTex, vUV + dir * (2.0 / 3.0 - 0.5)).rgb);
  vec3 b = a * 0.5 + 0.25 * (texture(uTex, vUV + dir * -0.5).rgb + texture(uTex, vUV + dir * 0.5).rgb);
  float lB = lum(b);
  oc = vec4((lB < lMin || lB > lMax) ? a : b, 1.0);
}
