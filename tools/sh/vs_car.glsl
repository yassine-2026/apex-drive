layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNrm;
layout(location = 2) in vec2 aUV;
uniform mat4 uProj, uView, uModel;
uniform mat3 uNrmM;
// انبعاجات ناتجة عن تصادم فعلي (مساحة الجسم): xyz المركز، w نصف القطر
uniform vec4 uDent[8];
uniform float uDentDepth[8];
uniform int uDentN;
out vec3 vN; out vec3 vW; out vec2 vUV;
out float vDent;
void main() {
  vec3 p = aPos;
  vec3 n = aNrm;
  float dentK = 0.0;
  for (int i = 0; i < 8; i++) {
    if (i >= uDentN) break;
    vec3 c = uDent[i].xyz;
    float r = uDent[i].w;
    float d = distance(p, c);
    if (d < r) {
      float f = 1.0 - d / r;
      f = f * f * (3.0 - 2.0 * f);          // منحنى ناعم
      p -= n * (uDentDepth[i] * f);
      dentK = max(dentK, f * clamp(uDentDepth[i] * 6.0, 0.0, 1.0));
    }
  }
  vDent = dentK;
  vec4 w = uModel * vec4(p, 1.0);
  vW = w.xyz; vN = uNrmM * aNrm; vUV = aUV;
  gl_Position = uProj * uView * w;
}
