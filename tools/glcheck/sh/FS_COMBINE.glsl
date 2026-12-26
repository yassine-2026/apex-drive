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
uniform sampler2D uColor;
uniform sampler2D uAO;
uniform sampler2D uSSR;
uniform float uAOStrength;
uniform float uSSRStrength;
out vec4 oc;
void main() {
  vec3 c = texture(uColor, vUV).rgb;
  float ao = texture(uAO, vUV).r;
  ao = mix(1.0, ao, uAOStrength);
  vec4 s = texture(uSSR, vUV);
  // âSSR ÙØ¶Ø§Ù ÙÙÙ Ø§ÙØ§ÙØ¹ÙØ§Ø³ Ø§ÙØ¨ÙØ¦Ù Ø¨ÙØ³Ø¨Ø© Ø§ÙØ«ÙØ©
  c = c * ao + s.rgb * s.a * uSSRStrength;
  oc = vec4(c, 1.0);
}
