#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec2 aUV;
layout(location = 2) in float aTint;
uniform mat4 uProj, uView;
uniform vec3 uCam;   // ÙØ§Ù ÙØ³ØªØ®Ø¯ÙØ§Ù ÙÙ vN Ø¨Ø¯ÙÙ ØªØ¹Ø±ÙÙ â ÙØ´Ù ØªØ±Ø¬ÙØ© Ø¨Ø±ÙØ§ÙØ¬ Ø§ÙÙØ¨Ø§ØªØ§Øª Ø¨Ø§ÙÙØ§ÙÙ
out vec2 vUV; out float vTint; out vec3 vW; out vec3 vN;
void main() {
  vW = aPos; vUV = aUV; vTint = aTint;
  vN = normalize(vec3(aPos.x - uCam.x, 0.15, aPos.z - uCam.z));
  gl_Position = uProj * uView * vec4(aPos, 1.0);
}
